package art.arcane.iris.probe;

import art.arcane.iris.generation.hydrology.config.IrisHydrology;
import art.arcane.iris.generation.hydrology.engine.IrisHydrologyTerrainSource;
import art.arcane.iris.generation.hydrology.plan.HydrologySettings;
import art.arcane.iris.generation.hydrology.raster.ChunkWaterRaster;
import art.arcane.iris.generation.hydrology.raster.WaterRole;
import art.arcane.iris.generation.hydrology.water.Reach;
import art.arcane.iris.generation.hydrology.water.ReachStyle;
import org.junit.Test;

import java.util.Arrays;

import static org.junit.Assert.assertEquals;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

public class TidalArmMeasuresTest {
    private static final long ARM = 77L;
    private static final int SEA = 62;
    private static final int POINTS = 41;
    private static final int AXIS_Z = 8;

    @Test
    public void armStatsOfASyntheticInletKeepTheirMeasuredValues() {
        HydrologySettings settings = HydrologySettings.compile(new IrisHydrology(), 1337L, SEA, -64, 320);
        HydrologyPlanHarness.Plans plans = mock(HydrologyPlanHarness.Plans.class);
        when(plans.settings()).thenReturn(settings);
        when(plans.ocean(anyInt(), anyInt())).thenAnswer(call -> ocean(call.getArgument(0), call.getArgument(1)));
        IrisHydrologyTerrainSource terrain = mock(IrisHydrologyTerrainSource.class);
        when(terrain.naturalSurface(anyInt(), anyInt())).thenAnswer(call -> (double) natural(call.getArgument(0), call.getArgument(1)));
        HydrologyPlanHarness.RasterCache rasters = new HydrologyPlanHarness.RasterCache(64, TidalArmMeasuresTest::raster);
        TidalReachProbe.Columns columns = new TidalReachProbe.Columns(rasters, terrain, plans, SEA);
        long[] edges = new long[TidalReachProbe.HISTOGRAM];
        long[] walls = new long[TidalReachProbe.HISTOGRAM];

        TidalArmMeasures.ArmStats stats = TidalArmMeasures.armStats(arm(settings), columns, edges, walls);

        assertEquals("mouthHalf=5.900000095367432 headHalf=2.549999952316284 besideShare=0.5365853658536586 wet=371 disconnected=1 overlap=87 lowerDry=2 cut=22 seamHead=0 seamTerrain=21 edgeP90=16.0 edge4=0.9487179487179487 wallP90=60.0 wall8=1.0 slotRun=20.0 headRise8=7 headSteep=9.0 headWall16=0 headWall24=1 headWallTall=1 maxBoundary=30 boundary8=52 edges=[2, 0, 0, 0, 0, 0, 0, 1, 2, 4, 6, 6, 3, 5, 5, 0, 3, 2, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0] walls=[0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 1, 0, 2, 2, 5, 3, 2, 0, 1, 1, 1, 0, 0, 0, 1, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 1, 0, 1, 0, 0, 0, 1, 0, 0, 1, 5, 5, 7, 0, 0, 0, 0]", describe(stats, edges, walls));
    }

    private static Reach arm(HydrologySettings settings) {
        float[] xs = new float[POINTS];
        float[] zs = new float[POINTS];
        float[] halfWidth = new float[POINTS];
        for (int point = 0; point < POINTS; point++) {
            xs[point] = point + 0.5F;
            zs[point] = AXIS_Z + 0.5F + (point % 7) * 0.25F;
            halfWidth[point] = 2F + point / 10F;
        }
        ReachStyle[] style = new ReachStyle[POINTS];
        Arrays.fill(style, ReachStyle.RUN);
        return new Reach(ARM, settings.majorTier(), -1L, xs, zs, new int[POINTS], halfWidth, new float[POINTS], style, 1F);
    }

    private static boolean ocean(int x, int z) {
        return x > POINTS + 2 || z > AXIS_Z + 14;
    }

    private static int natural(int x, int z) {
        return 64 + Math.abs(z - AXIS_Z) * 2 + Math.floorMod(x * 7 + z * 3, 5);
    }

    private static boolean inlet(int x, int z) {
        return x >= 0 && x <= POINTS + 2 && Math.abs(z - AXIS_Z) <= 2 + x / 10;
    }

    private static boolean bank(int x, int z) {
        return x >= 0 && x <= POINTS + 2 && !inlet(x, z) && Math.abs(z - AXIS_Z) <= 6 + x / 10;
    }

    private static ChunkWaterRaster raster(int chunkX, int chunkZ) {
        if (chunkZ > 1 || chunkZ < -1 || chunkX < -1 || chunkX > 3) {
            return ChunkWaterRaster.EMPTY;
        }
        ChunkWaterRaster raster = mock(ChunkWaterRaster.class);
        int baseX = chunkX << 4;
        int baseZ = chunkZ << 4;
        when(raster.empty()).thenReturn(false);
        when(raster.terrainHeight(anyInt(), anyInt())).thenAnswer(call -> height(baseX + (int) call.getArgument(0), baseZ + (int) call.getArgument(1)));
        when(raster.waterHead(anyInt(), anyInt())).thenAnswer(call -> head(baseX + (int) call.getArgument(0), baseZ + (int) call.getArgument(1)));
        when(raster.role(anyInt(), anyInt())).thenAnswer(call -> role(baseX + (int) call.getArgument(0), baseZ + (int) call.getArgument(1)));
        when(raster.featureId(anyInt(), anyInt())).thenAnswer(call -> feature(baseX + (int) call.getArgument(0), baseZ + (int) call.getArgument(1)));
        return raster;
    }

    private static int height(int x, int z) {
        if (inlet(x, z)) {
            return SEA - 4 - Math.floorMod(x, 3);
        }
        if (ocean(x, z)) {
            return SEA - 10;
        }
        if (x == 10) {
            return SEA - 3;
        }
        return bank(x, z) ? natural(x, z) - Math.floorMod(x + z, 4) : natural(x, z) + Math.floorMod(x, 11);
    }

    private static int head(int x, int z) {
        if (!inlet(x, z)) {
            return Integer.MIN_VALUE;
        }
        return x == 20 && z == AXIS_Z ? SEA - 1 : SEA;
    }

    private static WaterRole role(int x, int z) {
        if (inlet(x, z)) {
            return WaterRole.INLET;
        }
        return bank(x, z) ? (Math.floorMod(x, 2) == 0 ? WaterRole.BANK : WaterRole.SHORE) : WaterRole.NONE;
    }

    private static long feature(int x, int z) {
        if (inlet(x, z) || bank(x, z)) {
            return x == 30 && z == AXIS_Z + 1 ? ARM + 1 : ARM;
        }
        return 0L;
    }

    private static String describe(TidalArmMeasures.ArmStats stats, long[] edges, long[] walls) {
        return "mouthHalf=" + stats.mouthHalf + " headHalf=" + stats.headHalf + " besideShare=" + stats.besideShare
                + " wet=" + stats.wet + " disconnected=" + stats.disconnected + " overlap=" + stats.overlap
                + " lowerDry=" + stats.lowerDry + " cut=" + stats.cut + " seamHead=" + stats.seamHead
                + " seamTerrain=" + stats.seamTerrain + " edgeP90=" + stats.edgeP90 + " edge4=" + stats.edge4
                + " wallP90=" + stats.wallP90 + " wall8=" + stats.wall8 + " slotRun=" + stats.slotRun
                + " headRise8=" + stats.headRise8 + " headSteep=" + stats.headSteep + " headWall16=" + stats.headWall16
                + " headWall24=" + stats.headWall24 + " headWallTall=" + stats.headWallTall
                + " maxBoundary=" + stats.maxBoundary + " boundary8=" + stats.boundary8
                + " edges=" + Arrays.toString(edges) + " walls=" + Arrays.toString(walls);
    }
}
