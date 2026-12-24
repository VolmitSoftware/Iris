package art.arcane.iris.generation.mantle;

import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.iris.generation.cave.CaveHost;
import art.arcane.iris.generation.cave.IrisCave;
import art.arcane.iris.generation.cave.TestSettings;
import art.arcane.iris.generation.context.ChunkContext;
import art.arcane.iris.generation.hydrology.config.IrisBankStyle;
import art.arcane.iris.generation.hydrology.config.IrisBedShape;
import art.arcane.iris.generation.hydrology.config.IrisHydrology;
import art.arcane.iris.generation.hydrology.config.IrisHydrologyMaterials;
import art.arcane.iris.generation.hydrology.engine.HydrologyRuntime;
import art.arcane.iris.generation.hydrology.plan.HydrologySettings;
import art.arcane.iris.generation.hydrology.plan.IndexedWindow;
import art.arcane.iris.generation.hydrology.plan.RegionKey;
import art.arcane.iris.generation.hydrology.plan.RegionPlan;
import art.arcane.iris.generation.hydrology.plan.WindowKey;
import art.arcane.iris.generation.hydrology.plan.WindowPlan;
import art.arcane.iris.generation.hydrology.raster.ChannelFluids;
import art.arcane.iris.generation.hydrology.raster.ChunkRasterizer;
import art.arcane.iris.generation.hydrology.raster.ChunkWaterRaster;
import art.arcane.iris.generation.hydrology.raster.ReachIndex;
import art.arcane.iris.generation.hydrology.underground.WaterCave;
import art.arcane.iris.generation.hydrology.underground.WaterCaveCorridor;
import art.arcane.iris.generation.hydrology.water.HydrologyTier;
import art.arcane.iris.generation.hydrology.water.Reach;
import art.arcane.iris.generation.hydrology.water.ReachStyle;
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.generation.runtime.EngineMetrics;
import art.arcane.iris.generation.runtime.IrisComplex;
import art.arcane.iris.generation.runtime.PackRuntime;
import art.arcane.iris.generation.terrain.IrisDimension;
import art.arcane.iris.generation.terrain.IrisRegion;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.pack.loading.ResourceLoader;
import art.arcane.iris.testsupport.TestWaterCaves;
import art.arcane.iris.testsupport.TierForms;
import art.arcane.iris.world.IrisWorld;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import art.arcane.volmlib.util.mantle.runtime.Mantle;
import art.arcane.volmlib.util.mantle.runtime.MantleChunk;
import art.arcane.volmlib.util.matter.Matter;
import art.arcane.volmlib.util.matter.MatterCavern;
import art.arcane.volmlib.util.matter.MatterSlice;
import art.arcane.volmlib.util.stream.ProceduralStream;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.function.BiPredicate;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.RETURNS_DEEP_STUBS;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

public class ValleyCaveRoofTest {
    private static final long SEED = 1337L;
    private static final int WATER_GRADE = 72;
    private static final int WORLD_HEIGHT = 128;
    private static final int ROOF_BLOCKS = 3;
    private static final int RIVER_Z = 256;
    private static final float HALF_WIDTH = 8f;

    @Test
    public void aCaveUnderAValleyFloorTheRiverLoweredKeepsASolidRoof() {
        assertSolidRoofs(84, (ground, z) -> 84 - ground >= ROOF_BLOCKS);
    }

    @Test
    public void aCaveUnderAValleyFloorThatWasAlreadyFlatKeepsASolidRoof() {
        assertSolidRoofs(WATER_GRADE + 2, (ground, z) -> Math.abs(z - RIVER_Z) >= 12 && Math.abs(z - RIVER_Z) <= 18);
    }

    @Test
    public void aPackCaveCrossingAWaterCaveClosesAroundItsWater() {
        int chunkX = 14;
        int chunkZ = (RIVER_Z >> 4) + 3;
        List<WaterCave> water = List.of(TestWaterCaves.cave(5L, 0.5f, TestWaterCaves.straight((chunkX << 4) - 40, (chunkZ << 4) + 2, 24, 60)));
        boolean[] dry = carve(rasterizer(), List.of(window()), 84, chunkX, chunkZ, List.of());
        boolean[] beside = carve(rasterizer(), List.of(window()), 84, chunkX, chunkZ, water);
        WaterCaveCorridor corridor = WaterCaveCorridor.of(water, chunkX, chunkZ);
        int closed = 0;
        int kept = 0;
        for (int cell = 0; cell < dry.length; cell++) {
            double openness = corridor.openness(cell >> 4 & 15, cell >> 8, cell & 15);
            if (openness <= 0D) {
                assertFalse("open next to the water", beside[cell]);
                closed += dry[cell] ? 1 : 0;
            } else if (openness >= 1D) {
                assertEquals("changed away from the water", dry[cell], beside[cell]);
                kept += dry[cell] ? 1 : 0;
            }
        }
        assertTrue("closed " + closed + ", kept " + kept, closed > 500 && kept > 500);
    }

    private static void assertSolidRoofs(int land, BiPredicate<Integer, Integer> onValleyFloor) {
        ChunkRasterizer rasterizer = rasterizer();
        List<IndexedWindow> windows = List.of(window());
        List<String> broken = new ArrayList<>();
        int floorColumns = 0;
        int cavedUnderRoof = 0;
        for (int chunkZ = (RIVER_Z >> 4) - 3; chunkZ <= (RIVER_Z >> 4) + 3; chunkZ++) {
            ChunkWaterRaster raster = raster(rasterizer, windows, land, 14, chunkZ);
            boolean[] carved = carve(rasterizer, windows, land, 14, chunkZ, List.of());
            for (int column = 0; column < 256; column++) {
                int lx = column >> 4;
                int lz = column & 15;
                int ground = raster.terrainHeight(lx, lz);
                if (raster.waterHead(lx, lz) != Integer.MIN_VALUE || !onValleyFloor.test(ground, chunkZ * 16 + lz)) {
                    continue;
                }
                floorColumns++;
                for (int y = ground; y > ground - ROOF_BLOCKS; y--) {
                    if (carved[y * 256 + column]) {
                        broken.add(lx + "," + y + "," + (chunkZ * 16 + lz));
                    }
                }
                if (carved[(ground - ROOF_BLOCKS) * 256 + column]) {
                    cavedUnderRoof++;
                }
            }
        }
        assertTrue("valley floor columns " + floorColumns, floorColumns > 100);
        assertTrue(broken.size() + " roof blocks carved " + broken.subList(0, Math.min(8, broken.size())), broken.isEmpty());
        assertTrue("the cave still runs under the valley", cavedUnderRoof > 0);
    }

    @SuppressWarnings("unchecked")
    private static boolean[] carve(ChunkRasterizer rasterizer, List<IndexedWindow> windows, int land, int chunkX, int chunkZ, List<WaterCave> water) {
        Engine engine = mock(Engine.class, RETURNS_DEEP_STUBS);
        when(engine.getDimension()).thenReturn(new IrisDimension());
        when(engine.getWorld()).thenReturn(IrisWorld.builder().minHeight(-64).maxHeight(64).build());
        when(engine.getMetrics()).thenReturn(new EngineMetrics(16));
        when(engine.getHeight()).thenReturn(WORLD_HEIGHT);
        when(engine.getPackRuntime()).thenReturn(null);
        when(engine.getUpperContext()).thenReturn(null);
        IrisData data = mock(IrisData.class);
        ResourceLoader<IrisCave> caves = mock(ResourceLoader.class);
        when(caves.getPossibleKeys()).thenReturn(new String[]{"open"});
        when(data.getCaveLoader()).thenReturn(caves);
        PackRuntime packRuntime = PackRuntime.forPack(null);
        when(data.standalonePackRuntime()).thenReturn(packRuntime);
        when(engine.getData()).thenReturn(data);

        HydrologyRuntime hydrology = mock(HydrologyRuntime.class);
        when(hydrology.raster(anyInt(), anyInt()))
                .thenAnswer(call -> raster(rasterizer, windows, land, call.getArgument(0), call.getArgument(1)));
        when(hydrology.waterCaves(chunkX, chunkZ, WaterCaveCorridor.REACH)).thenReturn(water);
        IrisComplex complex = mock(IrisComplex.class);
        when(complex.allowsMantleChunkWrite(anyInt(), anyInt())).thenReturn(true);
        when(complex.getHydrologyRuntime()).thenReturn(hydrology);
        ProceduralStream<Double> heights = mock(ProceduralStream.class);
        when(heights.getDouble(anyDouble(), anyDouble())).thenAnswer(call -> {
            int x = (int) Math.floor(call.<Double>getArgument(0));
            int z = (int) Math.floor(call.<Double>getArgument(1));
            return (double) raster(rasterizer, windows, land, x >> 4, z >> 4).terrainHeight(x & 15, z & 15);
        });
        when(complex.getNaturalHeightStream()).thenReturn(heights);
        ProceduralStream<IrisRegion> regions = mock(ProceduralStream.class);
        ProceduralStream<IrisBiome> biomes = mock(ProceduralStream.class);
        IrisRegion region = mock(IrisRegion.class);
        when(region.getCaveMode()).thenReturn(CaveHost.Mode.ADD);
        when(region.getCaveBindings()).thenReturn(new CaveHost.Bindings(null, List.of(openCave())));
        when(regions.get(anyDouble(), anyDouble())).thenReturn(region);
        when(biomes.get(anyDouble(), anyDouble())).thenReturn(new IrisBiome());
        when(complex.getRegionStream()).thenReturn(regions);
        when(complex.getNaturalTrueBiomeStream()).thenReturn(biomes);
        when(complex.getCaveBiomeStream()).thenReturn(biomes);
        ProceduralStream<NativeBlockState> fluids = mock(ProceduralStream.class);
        when(complex.getFluidStream()).thenReturn(fluids);
        ChunkContext context = mock(ChunkContext.class);
        when(context.getComplex()).thenReturn(complex);

        boolean[] carved = new boolean[WORLD_HEIGHT * 256];
        MantleWriter writer = mock(MantleWriter.class);
        Mantle<Matter> storage = mock(Mantle.class);
        when(storage.getWorldHeight()).thenReturn(WORLD_HEIGHT);
        when(writer.getMantle()).thenReturn(storage);
        MantleChunk<Matter> chunk = mock(MantleChunk.class);
        when(chunk.getOrCreate(anyInt())).thenAnswer(call -> section(carved, call.<Integer>getArgument(0) * 16));
        when(writer.acquireChunk(anyInt(), anyInt())).thenReturn(chunk);

        EngineMantle mantle = mock(EngineMantle.class);
        when(mantle.getEngine()).thenReturn(engine);
        new MantleCarvingComponent(mantle, false).generateLayer(writer, chunkX, chunkZ, context);
        return carved;
    }

    @SuppressWarnings("unchecked")
    private static Matter section(boolean[] carved, int bottom) {
        Matter section = mock(Matter.class);
        MatterSlice<MatterCavern> slice = mock(MatterSlice.class);
        doAnswer(call -> {
            int x = call.getArgument(0);
            int y = bottom + call.<Integer>getArgument(1);
            int z = call.getArgument(2);
            carved[y * 256 + x * 16 + z] = true;
            return null;
        }).when(slice).set(anyInt(), anyInt(), anyInt(), any());
        doAnswer(call -> slice).when(section).slice(MatterCavern.class);
        return section;
    }

    private static IrisCave openCave() {
        IrisCave cave = TestSettings.of(IrisCave.class, """
                {"seed":11,"cavern":{"coverage":0.6,"size":32,"height":24},"depth":{"min":-20,"max":60},
                 "fade":0,"opensToSurface":true}
                """);
        cave.setLoadKey("open");
        return cave;
    }

    private static ChunkRasterizer rasterizer() {
        return new ChunkRasterizer(HydrologySettings.compile(new IrisHydrology(), SEED, 60, -64, 320), ChannelFluids.TIER);
    }

    private static ChunkWaterRaster raster(ChunkRasterizer rasterizer, List<IndexedWindow> windows, int land, int chunkX, int chunkZ) {
        List<RegionPlan> regions = new ArrayList<>();
        for (RegionKey region : ChunkRasterizer.lakeRegions(chunkX, chunkZ)) {
            regions.add(new RegionPlan(region, List.of(), List.of()));
        }
        return rasterizer.rasterize(chunkX, chunkZ, (x, z) -> land, windows, regions);
    }

    private static IndexedWindow window() {
        WindowKey key = new WindowKey(0, 0);
        List<Reach> reaches = List.of(straightValleyRiver());
        return new IndexedWindow(new WindowPlan(key, reaches, List.of()), ReachIndex.build(key, reaches, List.of()));
    }

    private static Reach straightValleyRiver() {
        int count = 381;
        float[] xs = new float[count];
        float[] zs = new float[count];
        float[] widths = new float[count];
        float[] depths = new float[count];
        int[] grades = new int[count];
        ReachStyle[] styles = new ReachStyle[count];
        for (int point = 0; point < count; point++) {
            xs[point] = 60 + point;
        }
        Arrays.fill(zs, RIVER_Z);
        Arrays.fill(widths, HALF_WIDTH);
        Arrays.fill(depths, 2f);
        Arrays.fill(grades, WATER_GRADE);
        Arrays.fill(styles, ReachStyle.RUN);
        return new Reach(1L, valleyTier(), 0L, xs, zs, grades, widths, depths, styles, 30000f);
    }

    private static HydrologyTier valleyTier() {
        HydrologyTier.Valley valley = new HydrologyTier.Valley(true, 4f, 1.2f, 0.24f, 0f, 0.22f, 30f, 4f);
        HydrologyTier.Riverbed riverbed = new HydrologyTier.Riverbed(true, 0.3f, 0.65f, 0.3f, 0.45f, 0f, 0.2f, 0.5f, 0.4f);
        HydrologyTier.Form form = TierForms.contoured(HydrologyTier.Contour.DEFAULT, new HydrologyTier.Bed(IrisBedShape.SHALLOW, 0f), false,
                HydrologyTier.Bars.DEFAULT, HydrologyTier.Rocks.DEFAULT, riverbed, valley, false);
        return new HydrologyTier("river", 0f, HALF_WIDTH, HALF_WIDTH, 0f, 0.3f, 0, false, 6, 1, 0, IrisBankStyle.SMOOTH,
                new HydrologyTier.Estuary(0, 1f), new HydrologyTier.Delta(0, 0f, 0), new IrisHydrologyMaterials(), "water", List.of(), form);
    }
}
