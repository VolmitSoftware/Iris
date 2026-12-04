package art.arcane.iris.generation.hydrology.raster;

import art.arcane.iris.generation.hydrology.config.IrisBankStyle;
import art.arcane.iris.generation.hydrology.plan.WindowKey;
import art.arcane.iris.generation.hydrology.raster.ChunkWaterRasterFixtures.BrinkRule;
import art.arcane.iris.generation.hydrology.raster.ChunkWaterRasterFixtures.Scene;
import art.arcane.iris.generation.hydrology.water.HydrologyTier;
import art.arcane.iris.generation.hydrology.water.Reach;
import org.junit.Test;

import static art.arcane.iris.generation.hydrology.raster.ChunkWaterRasterFixtures.assertHeadsFollowThePlan;
import static art.arcane.iris.generation.hydrology.raster.ChunkWaterRasterFixtures.assertWindowOrderFree;
import static art.arcane.iris.generation.hydrology.raster.ChunkWaterRasterFixtures.line;
import static art.arcane.iris.generation.hydrology.raster.ChunkWaterRasterFixtures.seededSettings;
import static art.arcane.iris.generation.hydrology.raster.ChunkWaterRasterFixtures.tier;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class ChunkWaterRasterBrinkSeamTest {
    @Test
    public void closeFallsKeepTheirOrderAcrossTheChannel() {
        HydrologyTier tier = tier("river", 10f, 0.5f, 8, IrisBankStyle.SMOOTH);
        for (int gap : new int[]{2, 4, 6, 10}) {
            Reach reach = line(197L, tier, 0L, -20f, 8f, 60f, 8f, (x, z) -> x < 20f ? 100 : x < 20f + gap ? 92 : 84);
            for (long seed = 1L; seed <= 24L; seed++) {
                BrinkRule rule = new BrinkRule(seed, reach);
                for (double z = -1.5D; z <= 17.5D; z += 0.5D) {
                    int last = Integer.MAX_VALUE;
                    for (double x = -20D; x <= 60D; x += 0.1D) {
                        int head = rule.head(x, z);
                        assertTrue("seed " + seed + " gap " + gap + " head rises to " + head + " from " + last + " at " + x + "," + z, head <= last);
                        last = head;
                    }
                    assertEquals("seed " + seed + " gap " + gap + " ends on the last level at z " + z, 84, last);
                }
                double firstLine = 19D;
                double meeting = firstLine + gap / 2D;
                assertTrue("seed " + seed + " gap " + gap + " the first fall stops short of the second", rule.head(meeting + 0.2D, 8D) <= 92);
                assertTrue("seed " + seed + " gap " + gap + " the second fall stops short of the first", rule.head(meeting - 0.2D, 8D) >= 92);
            }
        }
    }

    @Test
    public void brinkHeadsAgreeAcrossChunkWindowAndTileLines() {
        HydrologyTier tier = tier("river", 8f, 0.5f, 8, IrisBankStyle.SMOOTH);
        int curved = 0;
        int windowSize = WindowKey.SIZE;
        for (int line : new int[]{16, 256, windowSize, -windowSize}) {
            Reach reach = line(198L, tier, 0L, line - 40f, 7f, line + 40f, 9f, (x, z) -> x < line ? 90 : 70);
            for (long seed = 1L; seed <= 24L; seed++) {
                String label = "seed " + seed + " line " + line + ": ";
                Scene scene = new Scene(seededSettings(seed), (x, z) -> 92).reach(reach);
                BrinkRule rule = new BrinkRule(seed, reach);
                for (int x = line - 20; x <= line + 20; x++) {
                    for (int z = -4; z <= 20; z++) {
                        if (scene.water(x, z)) {
                            assertEquals(label + "head at " + x + "," + z, rule.head(x, z), scene.head(x, z));
                            curved += scene.head(x, z) != rule.straightHead(x, z) ? 1 : 0;
                        }
                    }
                }
                assertWindowOrderFree(scene, Math.floorDiv(line - 16, 16), Math.floorDiv(line + 16, 16), 0);
            }
        }
        assertTrue("curved cells " + curved, curved > 100);
    }

    @Test
    public void aFeedersFallsCurveTheSameInEveryChunkAcrossAWindowLine() {
        assertEquals(new WindowKey(0, 0), WindowKey.containing(508, 200));
        assertEquals(new WindowKey(1, 0), WindowKey.containing(700, 200));
        assertEquals(new WindowKey(2, 0), WindowKey.containing(1100, 200));
        int cells = 0;
        for (float width : new float[]{4f, 8f, 12f, 20f}) {
            HydrologyTier tier = tier("river", width, 0.5f, 8, IrisBankStyle.SMOOTH);
            for (int fall : new int[]{498, 502, 506, 508, 512, 516}) {
                Reach downstream = line(702L, tier, 0L, 700f, 200f, 1100f, 200f, (x, z) -> 94);
                Reach feeder = line(701L, tier, downstream.id(), 440f, 200f, 700f, 200f, (x, z) -> x < fall ? 110 : 98);
                for (long seed = 1L; seed <= 24L; seed++) {
                    cells += assertHeadsFollowThePlan("width " + width + " fall " + fall + " seed " + seed + ": ", feeder, downstream, seed, 480, 540);
                }
            }
        }
        assertTrue("cells compared " + cells, cells > 10000);
    }

    @Test
    public void anUpperFallOfAFeederKeepsItsCurveInEveryChunkAcrossAWindowLine() {
        HydrologyTier tier = tier("river", 12f, 0.5f, 8, IrisBankStyle.SMOOTH);
        Reach downstream = line(712L, tier, 0L, 700f, 200f, 1100f, 200f, (x, z) -> 94);
        Reach feeder = line(711L, tier, downstream.id(), 440f, 200f, 700f, 200f, (x, z) -> x < 508f ? 122 : x < 600f ? 110 : 98);
        int curved = 0;
        for (long seed = 1L; seed <= 24L; seed++) {
            assertHeadsFollowThePlan("seed " + seed + ": ", feeder, downstream, seed, 480, 540);
            BrinkRule rule = new BrinkRule(seed, feeder);
            for (int x = 480; x <= 540; x++) {
                curved += rule.head(x, 200) != rule.straightHead(x, 200) ? 1 : 0;
            }
        }
        assertTrue("the fall above the last one curves: " + curved, curved > 0);
    }
}
