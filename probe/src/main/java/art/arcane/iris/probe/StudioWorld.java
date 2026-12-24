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

import art.arcane.iris.generation.concurrent.MultiBurst;
import art.arcane.iris.generation.hydrology.engine.HydrologyRuntime;
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.generation.runtime.PreparedHydrologyCacheIdentity;
import art.arcane.iris.pack.loading.IrisRegistrant;
import art.arcane.iris.world.history.GenerationPackFingerprint;

import java.io.File;
import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.Callable;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ForkJoinPool;
import java.util.concurrent.ForkJoinTask;
import java.util.concurrent.Phaser;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * One pack and seed that all views of Iris Studio share.
 */
final class StudioWorld implements StudioServer.World {
    private final Path folder;
    private final String dimension;
    private final long seed;
    private final StudioSources sources;
    private final StudioCache cache;
    private final CompletableFuture<String> build;
    private final CompletableFuture<Engine> engine = new CompletableFuture<>();
    private final CompletableFuture<Path> tiles = new CompletableFuture<>();
    private final StudioPools pools = new StudioPools();
    private final Map<StudioJob.View, StudioPreview> previews = new ConcurrentHashMap<>();
    private final AtomicInteger reports = new AtomicInteger();
    private final Phaser jobs = new Phaser(1);
    private RealPackProbeSupport.Workspace workspace;
    private RealPackProbeSupport.EngineSession session;
    private ForkJoinPool planners;
    private FileChannel plans;
    private volatile boolean closing;

    StudioWorld(Path folder, String dimension, long seed, StudioSources sources, StudioCache cache, CompletableFuture<String> build) {
        this.folder = folder;
        this.dimension = dimension;
        this.seed = seed;
        this.sources = sources;
        this.cache = cache;
        this.build = build;
    }

    @Override
    public void open(Runnable loaded, Consumer<String> progress) throws Exception {
        try {
            Path pack = folder.resolve("pack");
            if (!closing) {
                progress.accept("Validating the draft with Iris");
                sources.copy(folder.resolve("input"), pack);
            }
            loaded.run();
            requireOpen();
            CompletableFuture<Path> kept = CompletableFuture.supplyAsync(() -> entry("tiles",
                    () -> GenerationPackFingerprint.compute(pack, GenerationPackFingerprint.CURRENT_VERSION)));
            kept.whenComplete((entry, failure) -> tiles.complete(entry));
            CompletableFuture<byte[]> land = CompletableFuture.supplyAsync(() -> StudioWaterInputs.digest(pack));
            StudioBlocks.load(pack);
            progress.accept("Loading " + dimension + " and its generators");
            File runtime = Files.createDirectory(folder.resolve("runtime")).toFile();
            workspace = RealPackProbeSupport.adoptWorkspace(runtime, pack.toFile(), dimension, "[studio]");
            session = workspace.openEngine(seed, false, "studio");
            requireOpen();
            report();
            Path water = keepPlans(session.engine(), land);
            planners = MultiBurst.hydrology.submit((Callable<ForkJoinPool>) ForkJoinTask::getPool).get();
            engine.complete(session.engine());
            progress.accept("");
            kept.thenAcceptAsync(entry -> tidy(entry, water));
        } catch (Throwable failure) {
            engine.completeExceptionally(failure);
            tiles.complete(null);
            throw failure;
        }
    }

    private void requireOpen() {
        if (closing) {
            throw new CancellationException("World closed");
        }
    }

    /** A cache entry of this world, or null when nothing can be kept. */
    private Path entry(String kind, Callable<String> inputs) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            for (String part : List.of(kind, build.join(), dimension, Long.toString(seed), inputs.call())) {
                digest.update((part + "\n").getBytes(StandardCharsets.UTF_8));
            }
            return cache.open(HexFormat.of().formatHex(digest.digest()));
        } catch (Exception failure) {
            System.out.println("Iris keeps nothing for later: " + failure);
            return null;
        }
    }

    // The world folder of a preview is temporary, but its water plans hold for every world on the same land.
    private Path keepPlans(Engine engine, CompletableFuture<byte[]> land) throws IOException {
        HydrologyRuntime water = engine.getComplex().getHydrologyRuntime();
        if (!water.enabled()) {
            return null;
        }
        // Iris leaves a biome out when the game lacks its blocks, whatever setting names them.
        Stream<IrisRegistrant> present = Stream.concat(engine.getDimension().getAllRegions(engine).stream(),
                engine.getDimension().getReachableBiomes(engine).stream());
        Path entry = entry("water", () -> HexFormat.of().formatHex(land.join()) + present.map(IrisRegistrant::getLoadKey).sorted().toList());
        plans = entry == null ? null : StudioCache.claim(entry);
        if (plans == null) {
            return entry;
        }
        Path kept = StudioCache.water(entry);
        Path world = engine.getTarget().getWorld().worldFolder().toPath().resolve("iris").resolve("hydrology").resolve(dimension);
        water.closePlanStore();
        try {
            Files.createDirectories(world.getParent());
            if (Files.exists(world)) {
                Files.move(world, folder.resolve("unused"));
            }
            Files.createSymbolicLink(world, kept);
        } catch (IOException | UnsupportedOperationException unavailable) {
            // Windows needs a privilege for links, and there the plans end with the world.
            Files.createDirectories(world);
        }
        water.persistUnder(new PreparedHydrologyCacheIdentity(entry.getFileName().toString()));
        water.openPlanStore();
        return entry;
    }

    private void tidy(Path... used) {
        try {
            cache.prune(Stream.of(used).filter(Objects::nonNull).collect(Collectors.toSet()));
        } catch (IOException failure) {
            System.out.println("Iris could not tidy its cache: " + failure);
        }
    }

    @Override
    public boolean serve(String[] request, StudioJob job) throws Exception {
        if (jobs.register() < 0) {
            throw new CancellationException("World closed");
        }
        try {
            requireOpen();
            if (request[0].equals("region")) {
                region(Integer.parseInt(request[1]), Integer.parseInt(request[2]), Integer.parseInt(request[3]), job);
                return true;
            }
            Engine ready = engine();
            job.check();
            return previews.computeIfAbsent(job.view(), view -> new StudioPreview(ready, dimension, seed, pools, view))
                    .serve(request, job);
        } finally {
            report();
            jobs.arriveAndDeregister();
        }
    }

    private void region(int x, int z, int size, StudioJob job) throws Exception {
        int cx = StudioRegion.corner(x, size);
        int cz = StudioRegion.corner(z, size);
        Path entry = tiles.get();
        byte[] kept = entry == null ? null : StudioCache.readTile(entry, cx, cz, size, pools);
        if (kept != null) {
            job.publish(out -> out.write(kept));
            return;
        }
        Engine ready = engine();
        job.check();
        int before = reports.get();
        byte[] region = StudioRegion.generate(ready, cx, cz, size, pools, job::stopped, job::progress);
        job.publish(out -> out.write(region));
        report();
        if (entry != null && reports.get() == before) {
            CompletableFuture.runAsync(() -> keep(entry, cx, cz, size, region));
        }
    }

    private void keep(Path entry, int cx, int cz, int size, byte[] region) {
        try {
            StudioCache.writeTile(entry, cx, cz, size, region, pools);
        } catch (IOException failure) {
            System.out.println("Iris could not keep a tile: " + failure);
        }
    }

    private Engine engine() throws Exception {
        try {
            return engine.get();
        } catch (ExecutionException failure) {
            if (failure.getCause() instanceof Exception cause) {
                throw cause;
            }
            throw failure;
        }
    }

    // A tile that Iris had trouble with is shown, but not kept.
    private void report() {
        for (Throwable issue : RealPackProbeSupport.drainReported()) {
            reports.incrementAndGet();
            if (!closing) {
                System.out.println("Iris reported " + issue);
            }
        }
    }

    @Override
    public void closing() {
        closing = true;
    }

    @Override
    public void close() throws Exception {
        closing = true;
        engine.completeExceptionally(new CancellationException("World closed"));
        try {
            if (session != null) {
                // Chunks of stopped requests wait for water plans. Without the planner they end at once.
                session.engine().getComplex().getHydrologyRuntime().close();
                if (planners != null) {
                    planners.shutdownNow();
                }
            }
            jobs.awaitAdvance(jobs.arriveAndDeregister());
            RealPackProbeSupport.drainReported();
            if (session != null) {
                session.close();
            }
        } finally {
            if (plans != null) {
                plans.close();
            }
            if (workspace != null) {
                workspace.close();
            }
        }
    }
}
