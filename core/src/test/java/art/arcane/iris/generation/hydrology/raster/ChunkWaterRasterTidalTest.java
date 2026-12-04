package art.arcane.iris.generation.hydrology.raster;

import art.arcane.iris.generation.hydrology.cave.HydrologyCaveCell;
import art.arcane.iris.generation.hydrology.config.IrisHydrology;
import art.arcane.iris.generation.hydrology.plan.HydrologySettings;
import art.arcane.iris.generation.hydrology.plan.IndexedWindow;
import art.arcane.iris.generation.hydrology.plan.WindowKey;
import art.arcane.iris.generation.hydrology.plan.WindowPlan;
import art.arcane.iris.generation.hydrology.water.HydrologyTier;
import art.arcane.iris.generation.hydrology.water.Reach;
import art.arcane.iris.generation.hydrology.water.ReachStyle;
import org.junit.Test;

import java.util.List;

import static art.arcane.iris.generation.hydrology.raster.ChunkWaterRasterFixtures.SEA_LEVEL;
import static art.arcane.iris.generation.hydrology.raster.ChunkWaterRasterFixtures.regions;
import static art.arcane.iris.generation.hydrology.raster.ChunkWaterRasterFixtures.settings;
import static art.arcane.iris.generation.hydrology.raster.ChunkWaterRasterFixtures.straight;
import static art.arcane.iris.generation.hydrology.raster.ChunkWaterRasterFixtures.tier;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class ChunkWaterRasterTidalTest {
    private static ChunkWaterRaster rasterOf(HydrologySettings settings, List<Reach> reaches, int ground) {
        WindowKey key = new WindowKey(0, 0);
        IndexedWindow own = new IndexedWindow(new WindowPlan(key, reaches, List.of()), ReachIndex.build(key, reaches, List.of()));
        return new ChunkRasterizer(settings, ChannelFluids.TIER).rasterize(0, 0, (x, z) -> ground, List.of(own), regions(0, 0, List.of()));
    }

    @Test
    public void tidalBanksMeetANeighbouringRiverBankWithoutACliff() {
        HydrologySettings settings = settings(new IrisHydrology());
        int ground = SEA_LEVEL + 32;
        Reach arm = straight(71L, settings.tidalTier(), -6f, SEA_LEVEL, ReachStyle.TIDAL);
        for (int riverHead : new int[]{SEA_LEVEL, SEA_LEVEL + 24}) {
            for (HydrologyTier tier : settings.tiers()) {
                Reach river = straight(72L, tier, 22f, riverHead, ReachStyle.RUN);
                ChunkWaterRaster raster = rasterOf(settings, List.of(arm, river), ground);
                ChunkWaterRaster alone = rasterOf(settings, List.of(river), ground);
                for (int lx = 0; lx < 16; lx++) {
                    for (int lz = 0; lz < 15; lz++) {
                        int step = Math.abs(raster.terrainHeight(lx, lz + 1) - raster.terrainHeight(lx, lz));
                        assertTrue(tier.name() + " head " + riverHead + " steps " + step + " at " + lx + "," + lz, step <= 8);
                    }
                    for (int lz = 9; lz < 16; lz++) {
                        assertEquals("the river side is the river's own bank at " + lx + "," + lz, alone.terrainHeight(lx, lz), raster.terrainHeight(lx, lz));
                    }
                }
            }
        }
    }

    @Test
    public void tidalBanksFollowTheBandInsteadOfCuttingRaysToSteepGround() {
        HydrologySettings settings = settings(new IrisHydrology());
        int points = 9;
        float[] xs = new float[points];
        float[] zs = new float[points];
        int[] grade = new int[points];
        float[] halfWidth = new float[points];
        float[] depth = new float[points];
        ReachStyle[] style = new ReachStyle[points];
        for (int point = 0; point < points; point++) {
            xs[point] = -16f + point * 8f;
            zs[point] = -8f;
            grade[point] = SEA_LEVEL;
            halfWidth[point] = 3f;
            depth[point] = 3f;
            style[point] = ReachStyle.TIDAL;
        }
        Reach reach = new Reach(71L, settings.tidalTier(), 0L, xs, zs, grade, halfWidth, depth, style, 0f);
        WindowKey key = new WindowKey(0, 0);
        IndexedWindow own = new IndexedWindow(new WindowPlan(key, List.of(reach), List.of()), ReachIndex.build(key, List.of(reach), List.of()));
        ChunkRasterizer rasterizer = new ChunkRasterizer(settings, ChannelFluids.TIER);
        ChunkWaterRaster ridged = rasterizer.rasterize(0, 0, (x, z) -> SEA_LEVEL + 20 + (Math.floorMod(x, 8) < 2 ? 8 : 0), List.of(own), regions(0, 0, List.of()));
        ChunkWaterRaster plain = rasterizer.rasterize(0, 0, (x, z) -> SEA_LEVEL + 28, List.of(own), regions(0, 0, List.of()));
        for (int lz = 0; lz < 16; lz++) {
            for (int lx = 0; lx < 16; lx++) {
                assertTrue("a ridge reaches no higher than the same band over plain ground at " + lx + "," + lz + ": "
                        + ridged.terrainHeight(lx, lz) + " over " + plain.terrainHeight(lx, lz), ridged.terrainHeight(lx, lz) <= plain.terrainHeight(lx, lz));
            }
        }
    }

    @Test
    public void tidalReachColumnsTakeTheInletRoleAtSeaLevelBetweenBanks() {
        HydrologySettings settings = settings(new IrisHydrology());
        int points = 9;
        float[] xs = new float[points];
        float[] zs = new float[points];
        int[] grade = new int[points];
        float[] halfWidth = new float[points];
        float[] depth = new float[points];
        ReachStyle[] style = new ReachStyle[points];
        for (int point = 0; point < points; point++) {
            xs[point] = -16f + point * 8f;
            zs[point] = 8f;
            grade[point] = SEA_LEVEL;
            halfWidth[point] = 3f;
            depth[point] = 3f;
            style[point] = ReachStyle.TIDAL;
        }
        Reach reach = new Reach(71L, settings.tidalTier(), 0L, xs, zs, grade, halfWidth, depth, style, 0f);
        WindowKey key = new WindowKey(0, 0);
        IndexedWindow own = new IndexedWindow(new WindowPlan(key, List.of(reach), List.of()), ReachIndex.build(key, List.of(reach), List.of()));
        ChunkRasterizer rasterizer = new ChunkRasterizer(settings, ChannelFluids.TIER);
        ChunkWaterRaster raster = rasterizer.rasterize(0, 0, (x, z) -> SEA_LEVEL + 12, List.of(own), regions(0, 0, List.of()));
        int wet = 0;
        int bank = 0;
        for (int lz = 0; lz < 16; lz++) {
            for (int lx = 0; lx < 16; lx++) {
                if (Math.abs(lz - 8) <= 2) {
                    wet++;
                    assertEquals(WaterRole.INLET, raster.role(lx, lz));
                    assertEquals(SEA_LEVEL, raster.waterHead(lx, lz));
                    assertTrue(raster.terrainHeight(lx, lz) < SEA_LEVEL);
                    assertEquals(71L, raster.featureId(lx, lz));
                    assertEquals(HydrologyCaveCell.SEA_FLUID, raster.fluid(lx, lz));
                } else if (raster.waterHead(lx, lz) == Integer.MIN_VALUE) {
                    bank++;
                    assertTrue("shaped ground stays above the water at " + lx + "," + lz, raster.terrainHeight(lx, lz) >= SEA_LEVEL);
                    assertTrue("the band cuts the bank below the natural ground at " + lx + "," + lz, raster.terrainHeight(lx, lz) < SEA_LEVEL + 12);
                }
            }
        }
        assertTrue("water columns " + wet, wet > 60);
        assertTrue("bank columns " + bank, bank > 60);
    }
}
