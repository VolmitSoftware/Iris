package art.arcane.iris.studio.map;

import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.iris.generation.hydrology.engine.HydrologyPlanPreview;
import art.arcane.iris.generation.hydrology.engine.HydrologyRuntime;
import art.arcane.iris.generation.hydrology.query.HydrologyFeatureType;
import art.arcane.iris.generation.hydrology.raster.ChunkWaterRaster;
import art.arcane.iris.generation.runtime.IrisComplex;
import art.arcane.iris.generation.runtime.IrisEngine;
import art.arcane.iris.generation.terrain.IrisRegion;
import art.arcane.iris.studio.map.components.MapLayer;
import art.arcane.iris.studio.map.components.MapStyle;
import art.arcane.iris.studio.map.components.MapTileRenderer;
import art.arcane.iris.studio.map.components.TileType;
import art.arcane.iris.studio.render.IrisRenderer;
import art.arcane.iris.world.history.ChunkGenerationSemantics;
import art.arcane.iris.world.history.GenerationHistory;
import art.arcane.iris.world.history.GenerationHistoryRuntimeRouter;
import art.arcane.volmlib.util.stream.ProceduralStream;
import art.arcane.volmlib.util.stream.interpolation.Interpolated;
import org.junit.Test;

import java.awt.image.BufferedImage;
import java.util.Optional;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.BooleanSupplier;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

public class MapCavePoolRefreshTest {
    private static final int TILE_PIXELS = 64;
    private static final int POOL_X = 20;
    private static final int POOL_Z = 24;
    private static final int POOL = IrisRenderer.hydrologyFeatureColor(HydrologyFeatureType.CAVE_POOL) & 0xFFFFFF;

    @Test
    public void aFinishedTilePicksUpRecordedCavePools() throws Exception {
        Scene scene = new Scene();
        MapTileRenderer.TileRender tile = settle(scene.tile(4D));
        assertNotEquals(POOL, pixel(tile, 4D));
        long sampled = scene.samples.get();

        scene.record();

        assertEquals(POOL, pixel(tile, 4D));
        assertTrue(tile.complete());
        assertEquals("a refresh redraws only the water", sampled, scene.samples.get());
    }

    @Test
    public void coarseTilesKeepNoWaterState() throws Exception {
        Scene scene = new Scene();
        MapTileRenderer.TileRender detailed = settle(scene.tile(4D));
        MapTileRenderer.TileRender coarse = settle(scene.tile(8D));
        assertTrue(detailed.retainsWater());
        assertTrue(detailed.bytes() > 0L);
        assertFalse(coarse.retainsWater());
        assertEquals(0L, coarse.bytes());

        scene.record();

        assertNotEquals(POOL, pixel(coarse, 8D));
    }

    @Test
    public void poolsRecordedAfterARasterLandsStillRefresh() throws Exception {
        Scene scene = new Scene();
        AtomicBoolean landed = new AtomicBoolean();
        when(scene.runtime.rasterPreview(anyInt(), anyInt()))
                .thenAnswer(invocation -> landed.get() ? ChunkWaterRaster.EMPTY : ChunkWaterRaster.PROVISIONAL);
        MapTileRenderer.TileRender tile = scene.tile(2D);
        tile.render(() -> false);
        assertFalse(tile.complete());

        landed.set(true);
        scene.preview.incrementAndGet();
        settle(tile);
        assertNotEquals("the chunk records its pool after its raster lands", POOL, pixel(tile, 2D));

        scene.record();

        assertEquals(POOL, pixel(tile, 2D));
    }

    private static MapTileRenderer.TileRender settle(MapTileRenderer.TileRender work) throws Exception {
        await(() -> {
            work.render(() -> false);
            return work.complete();
        });
        return work;
    }

    private static int pixel(MapTileRenderer.TileRender work, double blocksPerPixel) {
        BufferedImage picture = work.render(() -> false).image(MapStyle.PLAIN);
        return picture.getRGB((int) (POOL_X / blocksPerPixel), (int) (POOL_Z / blocksPerPixel)) & 0xFFFFFF;
    }

    private static void await(BooleanSupplier condition) throws Exception {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5L);
        while (!condition.getAsBoolean()) {
            assertTrue("condition never held", System.nanoTime() < deadline);
            Thread.sleep(5L);
        }
    }

    private static final class Scene {
        private final AtomicLong samples = new AtomicLong();
        private final AtomicLong preview = new AtomicLong();
        private final AtomicLong water = new AtomicLong();
        private final AtomicBoolean recorded = new AtomicBoolean();
        private final HydrologyRuntime runtime = mock(HydrologyRuntime.class);
        private final MapTileRenderer renderer;

        private Scene() {
            when(runtime.enabled()).thenReturn(true);
            when(runtime.planPreview(anyInt(), anyInt(), anyInt(), anyInt())).thenReturn(HydrologyPlanPreview.EMPTY);
            when(runtime.rasterPreview(anyInt(), anyInt())).thenReturn(ChunkWaterRaster.EMPTY);
            when(runtime.previewRevision()).thenAnswer(invocation -> preview.get());
            IrisEngine engine = mock(IrisEngine.class);
            IrisComplex complex = mock(IrisComplex.class);
            when(engine.getComplex()).thenReturn(complex);
            when(engine.getHeight()).thenReturn(256);
            when(complex.getHydrologyRuntime()).thenReturn(runtime);
            IrisBiome biome = new IrisBiome();
            biome.setColor("#738249");
            IrisRegion region = new IrisRegion();
            when(complex.getBaseBiomeStream()).thenReturn(ProceduralStream.of((x, z) -> biome, Interpolated.of(b -> 0D, d -> biome)));
            when(complex.getRegionStream()).thenReturn(ProceduralStream.of((x, z) -> {
                samples.incrementAndGet();
                return region;
            }, Interpolated.of(r -> 0D, d -> region)));
            GenerationHistory history = mock(GenerationHistory.class);
            GenerationHistoryRuntimeRouter router = mock(GenerationHistoryRuntimeRouter.class);
            when(engine.getGenerationHistoryRuntimeRouter()).thenReturn(Optional.of(router));
            when(router.history()).thenReturn(history);
            when(history.riverRevision()).thenAnswer(invocation -> water.get());
            ChunkGenerationSemantics pool = ChunkGenerationSemantics.builder(1, 1, 1L)
                    .addRiverFeature("water", HydrologyFeatureType.CAVE_POOL, 7L, POOL_X, 12, POOL_Z).build();
            when(history.semantics(anyInt(), anyInt())).thenReturn(Optional.empty());
            when(history.semantics(1, 1)).thenAnswer(invocation -> recorded.get() ? Optional.of(pool) : Optional.empty());
            renderer = new MapTileRenderer(engine);
        }

        private MapTileRenderer.TileRender tile(double blocksPerPixel) {
            return renderer.prepareTile(0D, 0D, blocksPerPixel, TILE_PIXELS, MapLayer.of(TileType.RIVER), false);
        }

        private void record() {
            recorded.set(true);
            water.incrementAndGet();
        }
    }
}
