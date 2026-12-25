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

import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.iris.generation.concurrent.MultiBurst;
import art.arcane.iris.generation.hydrology.engine.HydrologyRuntime;
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.generation.runtime.PackRuntime;
import art.arcane.iris.generation.runtime.PreparedHydrologyCacheIdentity;
import art.arcane.iris.generation.terrain.IrisRegion;
import art.arcane.iris.pack.PackValidationResult;
import art.arcane.iris.pack.PackValidator;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.pack.loading.IrisRegistrant;
import art.arcane.iris.pack.loading.ResourceLoader;

import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ForkJoinPool;
import java.util.concurrent.ForkJoinTask;
import java.util.concurrent.Phaser;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * One dimension and seed that all views of Iris Studio share. It outlives every edit of the pack that leaves the blocks
 * as they are. The first request for land starts its engine and the check of the pack beside it.
 */
final class StudioWorld implements StudioServer.World {
    private static final String LOG = "[studio]";

    private final Path folder;
    private final Path copy;
    private final String dimension;
    private final long seed;
    private final StudioSources sources;
    private final StudioCache cache;
    private final CompletableFuture<String> build;
    private final CompletableFuture<Path> tiles = new CompletableFuture<>();
    private final StudioPools pools = new StudioPools();
    private final StudioTools tools;
    private final Map<StudioJob.View, StudioPreview> previews = new ConcurrentHashMap<>();
    private final Set<String> asked = ConcurrentHashMap.newKeySet();
    private final Set<StudioJob> generating = ConcurrentHashMap.newKeySet();
    private final AtomicInteger reports = new AtomicInteger();
    private final Phaser jobs = new Phaser(1);
    private final ExecutorService checks = Executors.newSingleThreadExecutor(
            Thread.ofPlatform().name("Iris pack check").daemon().factory());
    /** The check of this revision, or null as long as nobody asked for land. */
    private CompletableFuture<Void> checked;
    private volatile Consumer<String> progress;
    private volatile StudioPack pack;
    private volatile boolean closing;
    private CompletableFuture<Engine> engine;
    private Thread opening;
    private RealPackProbeSupport.Workspace workspace;
    private RealPackProbeSupport.EngineSession session;
    private ForkJoinPool planners;
    private FileChannel plans;

    StudioWorld(Path folder, String dimension, long seed, StudioSources sources, StudioCache cache, CompletableFuture<String> build) {
        this.folder = folder;
        this.dimension = dimension;
        this.seed = seed;
        this.sources = sources;
        this.cache = cache;
        this.build = build;
        copy = folder.resolve("pack");
        tools = new StudioTools(copy, seed);
    }

    @Override
    public void open(Runnable loaded, Consumer<String> progress) throws Exception {
        this.progress = progress;
        progress.accept("Reading the pack");
        pack = sources.read(folder.resolve("input"));
        sources.copy(copy);
        loaded.run();
        StudioBlocks.load(pack.modded());
        workspace = RealPackProbeSupport.adoptWorkspace(Files.createDirectory(folder.resolve("runtime")).toFile(), copy.toFile(), dimension, LOG);
        CompletableFuture.supplyAsync(() -> entry("tiles", () -> pack.blocks(dimension, Set.of())))
                .whenComplete((entry, failure) -> tiles.complete(entry));
        progress.accept("");
    }

    @Override
    public boolean reopen(Path folder, String dimension, long seed, Runnable loaded, Consumer<String> progress) throws Exception {
        if (seed != this.seed || !dimension.equals(this.dimension) || broken()) {
            return false;
        }
        progress.accept("Reading the pack");
        StudioPack next = sources.read(folder.resolve("input"));
        if (!next.blocks(dimension, asked).equals(pack.blocks(dimension, asked))) {
            return false;
        }
        // Until the files are in place, a request that ends late finds a check that is over.
        endCheck();
        List<String> changed = sources.copy(copy);
        loaded.run();
        synchronized (this) {
            pack = next;
            checked = null;
        }
        this.progress = progress;
        tools.forget();
        progress.accept(relabel(changed) ? "" : loading());
        return true;
    }

    private synchronized boolean broken() {
        return engine != null && engine.isCompletedExceptionally();
    }

    /** Returns whether nothing keeps the views waiting. */
    private synchronized boolean relabel(List<String> changed) {
        if (engine == null) {
            return true;
        }
        check();
        engine = engine.thenApply(ready -> {
            relabel(ready, changed);
            return ready;
        });
        return engine.isDone();
    }

    /** Gives land that exists the names and colors of the pack as it is now. */
    private void relabel(Engine engine, List<String> changed) {
        IrisData shown = engine.getData();
        // Iris also loads files that the dimension does not use, and they can have changed in any way.
        Set<String> used = pack.used(dimension, asked);
        for (ResourceLoader<? extends IrisRegistrant> loader : shown.getLoaders().values()) {
            loader.getLoadCache().asMap().values().removeIf(resource -> !used.contains(file(resource)));
        }
        shown.clearLists();
        Set<String> edits = changed.stream().map(name -> name.toLowerCase(Locale.ROOT)).collect(Collectors.toSet());
        IrisData edited = IrisData.openRuntime(copy.toFile());
        try {
            shown.getBiomeLoader().getLoadCache().asMap().forEach((key, biome) -> {
                if (edits.contains(file(biome)) && edited.getBiomeLoader().load(key, false) instanceof IrisBiome revision) {
                    biome.relabel(revision, PackRuntime.of(engine));
                }
            });
            shown.getRegionLoader().getLoadCache().asMap().forEach((key, region) -> {
                if (edits.contains(file(region)) && edited.getRegionLoader().load(key, false) instanceof IrisRegion revision) {
                    region.relabel(revision);
                }
            });
        } finally {
            edited.close();
        }
        previews.clear();
    }

    /** The file of a resource, the way {@link StudioPack#used} names it. */
    private String file(IrisRegistrant resource) {
        return copy.relativize(resource.getLoadFile().toPath()).toString().replace('\\', '/').toLowerCase(Locale.ROOT);
    }

    /** The next revision makes the check of this one pointless. */
    private synchronized void endCheck() {
        if (checked == null) {
            checked = new CompletableFuture<>();
        }
        checked.cancel(false);
    }

    /** Checks the whole pack once, beside the work on the land. */
    private synchronized CompletableFuture<Void> check() {
        if (checked != null) {
            return checked;
        }
        CompletableFuture<Void> check = new CompletableFuture<>();
        checked = check;
        StudioPack revision = pack;
        checks.execute(() -> {
            if (check.isDone()) {
                return;
            }
            try {
                String passed = key("passed", build.join(), revision.content());
                if (!cache.has(passed)) {
                    PackValidationResult result = PackValidator.validateForPreview(copy.toFile(), check::isDone);
                    RealPackProbeSupport.requireLoadable(result, LOG);
                }
                // A check that was ended has seen files of two revisions.
                if (check.complete(null)) {
                    keepPassed(passed);
                }
            } catch (Throwable failure) {
                if (check.completeExceptionally(failure)) {
                    generating.forEach(job -> job.refuse(failure));
                }
            }
        });
        return check;
    }

    private void keepPassed(String key) {
        try {
            cache.open(key);
        } catch (IOException failure) {
            System.out.println("Iris could not keep that a pack passed its check: " + failure);
        }
    }

    /** Waits for the check of the pack, so that a broken one never looks fine. */
    private void confirm(StudioJob job) throws InterruptedException {
        try {
            check().get();
        } catch (ExecutionException broken) {
            job.refuse(broken.getCause());
        } catch (CancellationException outdated) {
            // The next revision stopped this request.
        }
        job.check();
    }

    @Override
    public void warm() {
        opening();
    }

    private synchronized CompletableFuture<Engine> opening() {
        requireOpen();
        if (engine == null) {
            if (check().isCancelled()) {
                throw new CancellationException("The pack changed");
            }
            CompletableFuture<Engine> next = new CompletableFuture<>();
            engine = next;
            opening = Thread.ofPlatform().name("Iris Studio engine").daemon().start(() -> {
                try {
                    next.complete(openEngine());
                    progress.accept("");
                } catch (Throwable failure) {
                    next.completeExceptionally(failure);
                }
            });
        }
        return engine;
    }

    private Engine openEngine() throws Exception {
        progress.accept(loading());
        session = workspace.openPreview(seed);
        requireOpen();
        report();
        Path water = keepPlans(session.engine());
        planners = MultiBurst.hydrology.submit((Callable<ForkJoinPool>) ForkJoinTask::getPool).get();
        tiles.thenAcceptAsync(entry -> tidy(entry, water));
        return session.engine();
    }

    private String loading() {
        return "Loading " + dimension + " and its generators";
    }

    private void requireOpen() {
        if (closing) {
            throw new CancellationException("World closed");
        }
    }

    /** A cache entry of this world, or null when nothing can be kept. */
    private Path entry(String kind, Callable<String> inputs) {
        try {
            return cache.open(key(kind, build.join(), dimension, Long.toString(seed), inputs.call()));
        } catch (Exception failure) {
            System.out.println("Iris keeps nothing for later: " + failure);
            return null;
        }
    }

    private static String key(String... parts) throws NoSuchAlgorithmException {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        for (String part : parts) {
            digest.update((part + "\n").getBytes(StandardCharsets.UTF_8));
        }
        return HexFormat.of().formatHex(digest.digest());
    }

    // The world folder of a preview is temporary, but its water plans hold for every world on the same land.
    private Path keepPlans(Engine engine) throws IOException {
        HydrologyRuntime water = engine.getComplex().getHydrologyRuntime();
        if (!water.enabled()) {
            return null;
        }
        // Iris leaves a biome out when the game lacks its blocks, whatever setting names them.
        Stream<IrisRegistrant> present = Stream.concat(engine.getDimension().getAllRegions(engine).stream(),
                engine.getDimension().getReachableBiomes(engine).stream());
        Path entry = entry("water", () -> pack.water(dimension) + present.map(IrisRegistrant::getLoadKey).sorted().toList());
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
            if (StudioPreview.asked(request) instanceof String resource) {
                asked.add(resource);
            }
            job.check();
            return tools.serve(request, job) || land(request, job);
        } finally {
            report();
            jobs.arriveAndDeregister();
        }
    }

    private boolean land(String[] request, StudioJob job) throws Exception {
        generating.add(job);
        try {
            if (check().isDone()) {
                confirm(job);
            }
            if (request[0].equals("region")) {
                region(Integer.parseInt(request[1]), Integer.parseInt(request[2]), Integer.parseInt(request[3]), job);
                confirm(job);
                return true;
            }
            if (request[0].equals("terrain")) {
                terrain(Integer.parseInt(request[1]), Integer.parseInt(request[2]), job);
                confirm(job);
                return true;
            }
            Engine ready = engine();
            job.check();
            StudioPreview preview = previews.computeIfAbsent(job.view(), view -> new StudioPreview(ready, dimension, seed, pools, view));
            boolean changed = preview.serve(request, job);
            if (!preview.unfinished()) {
                confirm(job);
            }
            return changed;
        } catch (Throwable failure) {
            // A broken pack also breaks the engine in odd ways, so the message of its check counts.
            if (!(failure instanceof CancellationException)) {
                confirm(job);
            }
            throw failure;
        } finally {
            generating.remove(job);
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

    private void terrain(int x, int z, StudioJob job) throws Exception {
        int cx = StudioRegion.corner(x, StudioTerrain.SIZE);
        int cz = StudioRegion.corner(z, StudioTerrain.SIZE);
        Path entry = tiles.get();
        StudioTerrain terrain = new StudioTerrain(cx, cz, job);
        for (int i = 0; entry != null && i < StudioTerrain.SIZE * StudioTerrain.SIZE; i += StudioTerrain.GROUP * StudioTerrain.GROUP) {
            int group = i / (StudioTerrain.GROUP * StudioTerrain.GROUP);
            byte[] kept = StudioCache.readTile(entry, cx + group / 4 * StudioTerrain.GROUP, cz + group % 4 * StudioTerrain.GROUP,
                    StudioTerrain.GROUP, pools);
            if (kept != null) {
                terrain.put(StudioRegion.decode(kept));
            }
        }
        if (!terrain.missing()) {
            terrain.show();
            return;
        }
        if (terrain.started()) {
            terrain.preview();
        }
        Engine ready = engine();
        job.check();
        int before = reports.get();
        CompletableFuture<Void> check = check();
        terrain.generate(ready, pools, group -> check.thenRunAsync(() -> {
            report();
            if (entry != null && reports.get() == before) {
                keep(entry, group);
            }
        }));
    }

    private void keep(Path entry, StudioRegion.Square group) {
        try {
            keep(entry, group.cx(), group.cz(), group.size(),
                    StudioRegion.encode(group.cx(), group.cz(), group.minHeight(), group.height(), group.size(), group.tiles()));
        } catch (IOException failure) {
            System.out.println("Iris could not keep a tile: " + failure);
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
            return opening().get();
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
    public void close() throws Exception {
        synchronized (this) {
            closing = true;
            if (engine != null) {
                engine.completeExceptionally(new CancellationException("World closed"));
            }
        }
        endCheck();
        checks.shutdown();
        if (opening != null) {
            opening.join();
        }
        try {
            if (session != null) {
                // Chunks of stopped requests wait for water plans. Without the planner they end at once.
                session.engine().getComplex().getHydrologyRuntime().close();
                if (planners != null) {
                    planners.shutdownNow();
                }
            }
            jobs.awaitAdvance(jobs.arriveAndDeregister());
            checks.awaitTermination(Long.MAX_VALUE, TimeUnit.NANOSECONDS);
            tools.forget();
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
