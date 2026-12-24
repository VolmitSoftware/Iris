/*
 * Iris is a World Generator for Minecraft Servers
 * Copyright (c) 2026 Arcane Arts (Volmit Software)
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */
package art.arcane.iris.probe;

import javax.imageio.ImageIO;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Base64;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

/**
 * Serves all views of Iris Studio from one process, which stays warm while packs and seeds change. Its argument is a
 * {@link StudioFolder}, and every line on stdin after {@code STUDIO_STARTED} is one command:
 * <pre>
 * open WORLD DIMENSION SEED    reads the pack in WORLD/input and replaces the world before it
 * run VIEW REQUEST             answers with files in VIEW
 * stop VIEW                    ends the request of a view
 * close                        ends the world and gives its memory back
 * maps REQUEST                 asks {@link StudioMaps}, which needs no world, and gets {@code STUDIO_MAPS ANSWER}
 * </pre>
 * Every run gets one answer on stdout. The end of stdin ends the process, so none outlives Studio.
 */
public final class StudioServer {
    private static final Set<String> GENERATES = Set.of("chunk", "region", "map", "cave");

    private final StudioFolder folder;
    private final Worlds worlds;
    private final Consumer<String> out;
    private final StudioMaps maps;
    private final ExecutorService lifecycle = Executors.newSingleThreadExecutor(
            Thread.ofPlatform().name("Iris Studio world").daemon().factory());
    private final Map<String, StudioJob.View> views = new HashMap<>();
    private final Map<String, StudioJob> jobs = new HashMap<>();
    private World world;
    private String worldName;

    StudioServer(StudioFolder folder, Worlds worlds, Consumer<String> out) {
        this.folder = folder;
        this.worlds = worlds;
        this.out = out;
        maps = StudioMaps.lines(out);
    }

    public static void main(String[] args) throws IOException {
        ImageIO.setUseCache(false);
        // Studio reads one stream, so the reason of a failure comes before its answer.
        System.setErr(System.out);
        StudioFolder folder = new StudioFolder(Path.of(args.length == 1 ? args[0] : ""));
        System.out.println("STUDIO_STARTED");
        CompletableFuture<String> build = CompletableFuture.supplyAsync(StudioBuild::fingerprint);
        StudioCache cache = new StudioCache(Path.of(System.getProperty("iris.studio.cache", folder.home().resolve("cache").toString())));
        StudioSources sources = new StudioSources();
        StudioServer server = new StudioServer(folder,
                (world, dimension, seed) -> new StudioWorld(world, dimension, seed, sources, cache, build), System.out::println);
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(System.in, StandardCharsets.UTF_8))) {
            for (String line = reader.readLine(); line != null; line = reader.readLine()) {
                server.accept(line);
            }
            server.stopAll();
            folder.delete();
            Runtime.getRuntime().halt(0);
        } catch (Throwable failure) {
            failure.printStackTrace();
            Runtime.getRuntime().halt(1);
        }
    }

    void accept(String line) throws IOException {
        String[] words = line.split(" ");
        switch (words[0]) {
            case "open" -> open(words[1], new String(Base64.getUrlDecoder().decode(words[2]), StandardCharsets.UTF_8), Long.parseLong(words[3]));
            case "run" -> run(words[1], Arrays.copyOfRange(words, 2, words.length));
            case "stop" -> stop(words[1]);
            case "close" -> retire();
            case "maps" -> maps.accept(Base64.getDecoder().decode(words[1]));
            default -> throw new IllegalArgumentException("Unknown command " + words[0]);
        }
    }

    private void open(String name, String dimension, long seed) {
        retire();
        World next = worlds.create(folder.own(name), dimension, seed);
        world = next;
        worldName = name;
        lifecycle.execute(() -> {
            try {
                next.open(() -> out.accept("STUDIO_LOADED " + name), message -> out.accept("STUDIO_PROGRESS " + name + " " + message));
            } catch (CancellationException closed) {
                // The next world is on its way.
            } catch (Throwable failure) {
                fail(name, failure);
            }
        });
    }

    private void retire() {
        stopAll();
        World previous = world;
        world = null;
        if (previous == null) {
            return;
        }
        previous.closing();
        lifecycle.execute(() -> {
            try {
                previous.close();
            } catch (Throwable failure) {
                out.accept("Iris could not close a world cleanly: " + trace(failure));
            }
            // Its memory goes back to the system instead of growing with every edit.
            System.gc();
        });
    }

    private void run(String name, String[] request) throws IOException {
        StudioJob.View view = views.get(name);
        if (view == null) {
            view = new StudioJob.View(Files.createDirectory(folder.own(name)));
            views.put(name, view);
        }
        StudioJob job = new StudioJob(view, message -> out.accept("STUDIO_PROGRESS " + name + " " + message));
        synchronized (jobs) {
            jobs.put(name, job);
        }
        World target = world;
        String targetName = worldName;
        Thread.ofPlatform().name("Iris Studio " + name).daemon().start(() -> {
            try {
                if (target == null) {
                    throw new IllegalStateException("No world is open");
                }
                answer(name, job, target.serve(request, job) ? "STUDIO_READY " + name : "STUDIO_UNCHANGED " + name);
            } catch (CancellationException stopped) {
                answer(name, job, "STUDIO_STOPPED " + name);
            } catch (Throwable failure) {
                if (!job.stopped()) {
                    answer(name, job, failure(name, failure));
                    // A chunk that failed halfway leaves its world in an unknown state.
                    if (GENERATES.contains(request[0])) {
                        fail(targetName, failure);
                    }
                }
            }
        });
    }

    private void answer(String name, StudioJob job, String line) {
        synchronized (jobs) {
            if (jobs.remove(name, job)) {
                out.accept(line);
            }
        }
    }

    private void stop(String name) {
        synchronized (jobs) {
            StudioJob job = jobs.remove(name);
            if (job != null) {
                job.stop();
                out.accept("STUDIO_STOPPED " + name);
            }
        }
    }

    private void stopAll() {
        synchronized (jobs) {
            for (String name : Set.copyOf(jobs.keySet())) {
                stop(name);
            }
        }
    }

    private void fail(String target, Throwable failure) {
        out.accept(failure(target, failure));
    }

    static void endWithoutMemory(Throwable failure) {
        for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
            if (cause instanceof OutOfMemoryError) {
                System.out.println(trace(failure));
                Runtime.getRuntime().halt(1);
            }
        }
    }

    private static String failure(String target, Throwable failure) {
        endWithoutMemory(failure);
        return "STUDIO_FAILED " + target + " " + Base64.getEncoder().encodeToString(trace(failure).getBytes(StandardCharsets.UTF_8));
    }

    private static String trace(Throwable failure) {
        StringWriter text = new StringWriter();
        failure.printStackTrace(new PrintWriter(text, true));
        return text.toString();
    }

    interface Worlds {
        World create(Path folder, String dimension, long seed);
    }

    interface World {
        /** Runs {@code loaded} as soon as the input is copied. Requests may come in before the world is open. */
        void open(Runnable loaded, Consumer<String> progress) throws Exception;

        /** Returns false when the view already has the answer. */
        boolean serve(String[] request, StudioJob job) throws Exception;

        /** The world ends soon, so {@link #open} can stop early. */
        void closing();

        void close() throws Exception;
    }
}
