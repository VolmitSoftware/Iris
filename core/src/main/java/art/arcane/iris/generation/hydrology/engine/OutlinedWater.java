package art.arcane.iris.generation.hydrology.engine;

import art.arcane.iris.generation.hydrology.plan.IndexedWindow;
import art.arcane.iris.generation.hydrology.plan.RegionKey;
import art.arcane.iris.generation.hydrology.plan.RegionPlan;
import art.arcane.iris.generation.hydrology.plan.WindowComputation;
import art.arcane.iris.generation.hydrology.plan.WindowKey;
import art.arcane.iris.generation.hydrology.plan.WindowPlan;
import art.arcane.iris.generation.hydrology.raster.ChunkRasterizer;
import art.arcane.iris.generation.hydrology.raster.ChunkWaterRaster;
import art.arcane.iris.generation.hydrology.raster.NaturalHeights;
import art.arcane.iris.generation.hydrology.raster.ReachIndex;
import art.arcane.iris.generation.hydrology.water.Reach;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The water around one window as that window alone sees it. A window is planned together with the land around it, so it shows
 * the rivers of its neighbours too, if not always where those settle them. Not safe to share between threads.
 */
final class OutlinedWater {
    private final WindowComputation window;
    private final Map<RegionKey, RegionPlan> regions;
    private final ChunkRasterizer rasterizer;
    private final NaturalHeights naturalHeight;
    private final HydrologyBinding binding;
    private final Map<WindowKey, IndexedWindow> windows = new HashMap<>();
    private final Long2ObjectOpenHashMap<ChunkWaterRaster> rasters = new Long2ObjectOpenHashMap<>();

    /** @param regions the regions that were planned; the others are taken to hold no lakes */
    OutlinedWater(WindowComputation window, Map<RegionKey, RegionPlan> regions, ChunkRasterizer rasterizer, NaturalHeights naturalHeight, HydrologyBinding binding) {
        this.window = window;
        this.regions = regions;
        this.rasterizer = rasterizer;
        this.naturalHeight = naturalHeight;
        this.binding = binding;
    }

    ChunkWaterRaster raster(int chunkX, int chunkZ) {
        long key = (long) chunkX << 32 | chunkZ & 0xFFFFFFFFL;
        ChunkWaterRaster raster = rasters.get(key);
        if (raster == null) {
            List<RegionPlan> lakes = new ArrayList<>();
            for (RegionKey region : ChunkRasterizer.lakeRegions(chunkX, chunkZ)) {
                lakes.add(regions.getOrDefault(region, dry(region)));
            }
            IndexedWindow own = windows.computeIfAbsent(WindowKey.containing(chunkX << 4, chunkZ << 4), this::indexed);
            try (HydrologyBinding.Scope ignored = binding.open()) {
                raster = rasterizer.rasterize(chunkX, chunkZ, naturalHeight, List.of(own), lakes);
            }
            rasters.put(key, raster);
        }
        return raster;
    }

    static RegionPlan dry(RegionKey region) {
        return new RegionPlan(region, List.of(), List.of());
    }

    private IndexedWindow indexed(WindowKey key) {
        // Only the window's own rivers are cut where they sink into the ground.
        Map<Long, Reach> own = new HashMap<>();
        window.owned().reaches().forEach(reach -> own.put(reach.id(), reach));
        List<Reach> reaches = window.allReaches().stream().map(reach -> own.getOrDefault(reach.id(), reach)).toList();
        return new IndexedWindow(new WindowPlan(key, reaches, window.allPonds()), ReachIndex.build(key, reaches, window.allPonds()));
    }
}
