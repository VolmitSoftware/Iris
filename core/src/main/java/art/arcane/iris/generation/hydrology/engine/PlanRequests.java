package art.arcane.iris.generation.hydrology.engine;

import art.arcane.iris.generation.hydrology.plan.HydrologyPlanCache;
import art.arcane.iris.generation.hydrology.plan.IndexedWindow;
import art.arcane.iris.generation.hydrology.plan.RegionKey;
import art.arcane.iris.generation.hydrology.plan.RegionPlan;
import art.arcane.iris.generation.hydrology.plan.WindowKey;
import art.arcane.iris.generation.hydrology.raster.ChunkRasterizer;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;

/** Asks the plan cache for the windows around a chunk, and the regions whose lakes reach it, at a given urgency. */
final class PlanRequests {
    private final HydrologyPlanCache cache;

    PlanRequests(HydrologyPlanCache cache) {
        this.cache = cache;
    }

    /** The nine windows around the chunk and the lake regions that reach it. */
    PlanSet around(int chunkX, int chunkZ, PlanMode mode) {
        return plans(neighbourhood(chunkX, chunkZ), ChunkRasterizer.lakeRegions(chunkX, chunkZ), mode);
    }

    /** The nine windows around the chunk, without lakes. */
    PlanSet windowsAround(int chunkX, int chunkZ, PlanMode mode) {
        return plans(neighbourhood(chunkX, chunkZ), List.of(), mode);
    }

    private PlanSet plans(List<WindowKey> windowKeys, List<RegionKey> lakeKeys, PlanMode mode) {
        List<CompletableFuture<IndexedWindow>> windows = new ArrayList<>(windowKeys.size());
        for (WindowKey key : windowKeys) {
            windows.add(switch (mode) {
                case DEMAND -> cache.demandWindow(key);
                case PREFETCH -> cache.prefetchWindow(key);
                case PREVIEW -> cache.previewWindow(key);
            });
        }
        List<CompletableFuture<RegionPlan>> lakes = new ArrayList<>(lakeKeys.size());
        for (RegionKey key : lakeKeys) {
            lakes.add(switch (mode) {
                case DEMAND -> cache.demandRegion(key);
                case PREFETCH -> cache.prefetchRegion(key);
                case PREVIEW -> cache.previewRegion(key);
            });
        }
        return new PlanSet(windows, lakes);
    }

    private static List<WindowKey> neighbourhood(int chunkX, int chunkZ) {
        WindowKey own = WindowKey.containing(chunkX << 4, chunkZ << 4);
        List<WindowKey> keys = new ArrayList<>(9);
        for (int dz = -1; dz <= 1; dz++) {
            for (int dx = -1; dx <= 1; dx++) {
                keys.add(new WindowKey(own.wx() + dx, own.wz() + dz));
            }
        }
        return keys;
    }

    enum PlanMode {
        DEMAND,
        PREFETCH,
        PREVIEW
    }

    record PlanSet(List<CompletableFuture<IndexedWindow>> windowFutures, List<CompletableFuture<RegionPlan>> lakeFutures) {
        CompletableFuture<Void> all() {
            List<CompletableFuture<?>> futures = new ArrayList<>(windowFutures.size() + lakeFutures.size());
            futures.addAll(windowFutures);
            futures.addAll(lakeFutures);
            return CompletableFuture.allOf(futures.toArray(new CompletableFuture<?>[0]));
        }

        List<IndexedWindow> windows() {
            List<IndexedWindow> windows = new ArrayList<>(windowFutures.size());
            for (CompletableFuture<IndexedWindow> future : windowFutures) {
                windows.add(future.join());
            }
            return windows;
        }

        List<RegionPlan> lakes() {
            List<RegionPlan> lakes = new ArrayList<>(lakeFutures.size());
            for (CompletableFuture<RegionPlan> future : lakeFutures) {
                lakes.add(future.join());
            }
            return lakes;
        }
    }
}
