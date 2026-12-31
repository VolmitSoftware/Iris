package art.arcane.iris.world.pregen;

import art.arcane.iris.generation.hydrology.engine.HydrologyPregeneration;
import art.arcane.iris.generation.hydrology.engine.HydrologyRuntime;
import art.arcane.iris.generation.hydrology.grid.GridCompute;
import art.arcane.iris.generation.mantle.ChunkArea;
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.generation.runtime.IrisComplex;
import art.arcane.volmlib.util.cache.CacheKey;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

/** What the regions a pregeneration comes to next are prepared with: their rivers first, then the structures that need those. */
public final class PregenHydrology implements AutoCloseable {
    private static final int REGION_CHUNKS = 32;
    private static final long END_TIMEOUT_SECONDS = 5L;

    private final Supplier<Engine> engine;
    private final Map<Long, CompletableFuture<Void>> preparing = new HashMap<>();
    private IrisComplex complex;
    private HydrologyRuntime owner;
    private HydrologyPregeneration epoch;
    private int[] bounds;
    private volatile boolean closed;
    private volatile Object revision = new Object();

    public PregenHydrology(Supplier<Engine> engine) {
        this.engine = Objects.requireNonNull(engine, "engine");
    }

    public synchronized void prepare(List<long[]> regions) {
        if (closed) {
            return;
        }
        Engine current = engine.get();
        IrisComplex active = current == null ? null : current.getComplex();
        HydrologyRuntime runtime = active == null ? null : active.getHydrologyRuntime();
        if (runtime != owner || complex != active) {
            withdraw();
            complex = active;
            owner = runtime;
            epoch = runtime == null ? null : runtime.openPregeneration();
            applyBounds();
        }
        preparing.values().removeIf(CompletableFuture::isDone);
        // The traversal repeats late regions. Their existing chain already owns the river and structure work.
        if (!preparing.isEmpty()) {
            List<long[]> missing = new ArrayList<>(regions.size());
            for (long[] region : regions) {
                long key = CacheKey.key(Math.toIntExact(region[0] * REGION_CHUNKS), Math.toIntExact(region[1] * REGION_CHUNKS));
                if (!preparing.containsKey(key)) {
                    missing.add(region);
                }
            }
            if (missing.isEmpty()) {
                return;
            }
            regions = missing;
        }
        // Give the device the traversal order while the CPU is still planning the rivers.
        if (complex != null && GridCompute.hasTunnels()) {
            for (long[] region : regions) {
                GridCompute.prepareRegion(complex, Math.toIntExact(region[0] * REGION_CHUNKS), Math.toIntExact(region[1] * REGION_CHUNKS));
            }
        }
        List<CompletableFuture<Void>> rivers = epoch == null ? List.of() : epoch.prepare(regions);
        if (current == null) {
            return;
        }
        Object requested = revision;
        for (int index = 0; index < regions.size(); index++) {
            int minX = Math.toIntExact(regions.get(index)[0] * REGION_CHUNKS);
            int minZ = Math.toIntExact(regions.get(index)[1] * REGION_CHUNKS);
            CompletableFuture<Void> known = index < rivers.size() ? rivers.get(index) : CompletableFuture.completedFuture(null);
            preparing.computeIfAbsent(CacheKey.key(minX, minZ), region -> known.thenCompose(ignored -> {
                if (closed || requested != revision) {
                    return CompletableFuture.completedFuture(null);
                }
                return current.prepareStructures(new ChunkArea(minX, minZ, minX + REGION_CHUNKS - 1, minZ + REGION_CHUNKS - 1),
                        () -> !closed && requested == revision);
            }));
        }
    }

    public synchronized boolean isPrepared(int regionX, int regionZ) {
        CompletableFuture<Void> region = preparing.get(CacheKey.key(regionX * REGION_CHUNKS, regionZ * REGION_CHUNKS));
        return region == null || region.isDone();
    }

    public synchronized void bound(int minRegionX, int minRegionZ, int maxRegionX, int maxRegionZ) {
        if (closed) {
            return;
        }
        bounds = new int[]{minRegionX, minRegionZ, maxRegionX, maxRegionZ};
        applyBounds();
    }

    /** Returns when nothing is prepared any more, because the world may close right after its pregeneration. */
    @Override
    public void close() {
        CompletableFuture<Void> ended;
        synchronized (this) {
            closed = true;
            ended = CompletableFuture.allOf(preparing.values().toArray(CompletableFuture[]::new));
            withdraw();
            owner = null;
        }
        ended.exceptionally(failure -> null).completeOnTimeout(null, END_TIMEOUT_SECONDS, TimeUnit.SECONDS).join();
    }

    private void applyBounds() {
        if (epoch != null && bounds != null) {
            epoch.bound(bounds[0], bounds[1], bounds[2], bounds[3]);
        }
    }

    private void withdraw() {
        revision = new Object();
        preparing.clear();
        GridCompute.forgetRegions(complex);
        complex = null;
        if (epoch != null) {
            epoch.close();
            epoch = null;
        }
    }

    public static HydrologyPregeneration open(Engine engine) {
        HydrologyRuntime runtime = runtime(engine);
        return runtime == null ? null : runtime.openPregeneration();
    }

    public static void prepareAll(HydrologyPregeneration epoch, List<long[]> regions) {
        Objects.requireNonNull(regions, "regions");
        if (epoch == null) {
            return;
        }
        int batch = HydrologyRuntime.MAX_PREGENERATION_REGIONS;
        for (int end = regions.size(); end > 0; end -= batch) {
            epoch.prepare(regions.subList(Math.max(0, end - batch), end));
        }
    }

    private static HydrologyRuntime runtime(Engine engine) {
        IrisComplex complex = engine == null ? null : engine.getComplex();
        return complex == null ? null : complex.getHydrologyRuntime();
    }
}
