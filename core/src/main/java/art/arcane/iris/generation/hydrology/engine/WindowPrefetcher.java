package art.arcane.iris.generation.hydrology.engine;

import art.arcane.iris.generation.hydrology.plan.HydrologyPlanCache;
import art.arcane.iris.generation.hydrology.plan.HydrologySettings;
import art.arcane.iris.generation.hydrology.plan.WindowKey;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

/**
 * Prepares the windows around chunks before they are asked for: the rings around each rasterized chunk, clipped to
 * any pregeneration area that covers it, and whole regions in a pregeneration's order.
 */
final class WindowPrefetcher {
    private static final int CHUNKS_PER_WINDOW = WindowKey.SIZE >> 4;
    private static final int PREFETCH_CAPACITY = 16;

    private final HydrologySettings settings;
    private final HydrologyPlanCache cache;
    private final LinkedHashMap<WindowKey, WindowPrefetch> prefetches = new LinkedHashMap<>(PREFETCH_CAPACITY * 2, 0.75f, true);
    private final Map<Object, PregenArea> pregenAreas = new HashMap<>();

    WindowPrefetcher(HydrologySettings settings, HydrologyPlanCache cache) {
        this.settings = settings;
        this.cache = cache;
    }

    /** Queues every region of a pregeneration, last first, so the first region's windows are planned first. */
    void prepareRegions(Object epoch, List<long[]> regionOrder) {
        int count = regionOrder.size();
        int[] chunkXs = new int[count];
        int[] chunkZs = new int[count];
        for (int index = 0; index < count; index++) {
            long[] region = regionOrder.get(index);
            if (region == null || region.length != 2) {
                throw new IllegalArgumentException("Pregeneration region " + index + " must be {regionX, regionZ}");
            }
            chunkXs[index] = Math.toIntExact(Math.multiplyExact(region[0], CHUNKS_PER_WINDOW));
            chunkZs[index] = Math.toIntExact(Math.multiplyExact(region[1], CHUNKS_PER_WINDOW));
        }
        for (int index = count - 1; index >= 0; index--) {
            cache.prepareWindowsAround(chunkXs[index], chunkZs[index], chunkXs[index] + CHUNKS_PER_WINDOW - 1,
                    chunkZs[index] + CHUNKS_PER_WINDOW - 1, 1, epoch);
        }
    }

    void bound(Object epoch, int minRegionX, int minRegionZ, int maxRegionX, int maxRegionZ) {
        synchronized (prefetches) {
            pregenAreas.put(epoch, new PregenArea(minRegionX - 1, minRegionZ - 1, maxRegionX + 1, maxRegionZ + 1));
            prefetches.clear();
        }
    }

    void cancel(Object epoch) {
        synchronized (prefetches) {
            if (pregenAreas.remove(epoch) != null) {
                prefetches.clear();
            }
        }
    }

    void clear() {
        synchronized (prefetches) {
            prefetches.clear();
        }
    }

    void prefetch(int chunkX, int chunkZ) {
        if (settings.prefetchRings() <= 0) {
            return;
        }
        WindowKey owner = WindowKey.containing(chunkX << 4, chunkZ << 4);
        synchronized (prefetches) {
            long evictions = cache.windowEvictions();
            WindowPrefetch known = prefetches.get(owner);
            if (known != null && !known.prepared().isCompletedExceptionally()
                    && (!known.prepared().isDone() || known.evictions() == evictions)) {
                return;
            }
            CompletableFuture<Void> prepared = prepareAround(chunkX, chunkZ, owner, 1 + settings.prefetchRings());
            prefetches.put(owner, new WindowPrefetch(prepared, evictions));
            if (prefetches.size() > PREFETCH_CAPACITY) {
                prefetches.pollFirstEntry();
            }
        }
    }

    private CompletableFuture<Void> prepareAround(int chunkX, int chunkZ, WindowKey owner, int rings) {
        PregenArea covering = null;
        for (PregenArea area : pregenAreas.values()) {
            if (area.contains(owner)) {
                covering = covering == null ? area : covering.union(area);
            }
        }
        if (covering == null) {
            return cache.prepareWindowsAround(chunkX, chunkZ, chunkX, chunkZ, rings);
        }
        int minX = Math.max(owner.wx() - rings, covering.minX());
        int minZ = Math.max(owner.wz() - rings, covering.minZ());
        int maxX = Math.min(owner.wx() + rings, covering.maxX());
        int maxZ = Math.min(owner.wz() + rings, covering.maxZ());
        return cache.prepareWindowsAround(minX * CHUNKS_PER_WINDOW, minZ * CHUNKS_PER_WINDOW, (maxX + 1) * CHUNKS_PER_WINDOW - 1,
                (maxZ + 1) * CHUNKS_PER_WINDOW - 1, 0);
    }

    private record WindowPrefetch(CompletableFuture<Void> prepared, long evictions) {
    }

    private record PregenArea(int minX, int minZ, int maxX, int maxZ) {
        private boolean contains(WindowKey key) {
            return key.wx() > minX && key.wx() < maxX && key.wz() > minZ && key.wz() < maxZ;
        }

        private PregenArea union(PregenArea other) {
            return new PregenArea(Math.min(minX, other.minX), Math.min(minZ, other.minZ), Math.max(maxX, other.maxX), Math.max(maxZ, other.maxZ));
        }
    }
}
