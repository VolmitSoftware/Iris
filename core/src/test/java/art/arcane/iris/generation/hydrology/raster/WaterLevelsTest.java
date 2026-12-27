package art.arcane.iris.generation.hydrology.raster;

import art.arcane.iris.generation.hydrology.water.Reach;
import org.junit.Test;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.IntBinaryOperator;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class WaterLevelsTest {
    private static final int DRY = WaterLevels.DRY;
    private static final int UPPER = 101;
    private static final int LOWER = 100;
    private static final int CHANNEL = 7;

    @Test
    public void aSlantedStepLeavesNoCornerInsideTheUpperWater() {
        Surface surface = new Surface((x, z) -> Math.abs(x) > CHANNEL ? DRY : x + z < 0 ? UPPER : LOWER);
        surface.assertNoCorners(-32, 32);
        for (int x = -CHANNEL; x <= CHANNEL; x++) {
            for (int z = -32; z < 32; z++) {
                int expected = z <= CHANNEL - 1 ? UPPER : LOWER;
                assertEquals("level at " + x + "," + z, expected, surface.at(x, z));
            }
        }
    }

    @Test
    public void straightStepsAndStepsOfTwoBlocksStayWhereTheyAre() {
        IntBinaryOperator straight = (x, z) -> Math.abs(x) > CHANNEL ? DRY : z < 3 ? UPPER : LOWER;
        IntBinaryOperator tall = (x, z) -> Math.abs(x) > CHANNEL ? DRY : x + z < 0 ? UPPER + 1 : LOWER;
        for (IntBinaryOperator heads : List.of(straight, tall)) {
            Surface surface = new Surface(heads);
            for (int x = -20; x < 20; x++) {
                for (int z = -20; z < 20; z++) {
                    assertEquals("level at " + x + "," + z, heads.applyAsInt(x, z), surface.at(x, z));
                }
            }
        }
    }

    @Test
    public void closeStepsOfARapidStaySeparate() {
        Surface surface = new Surface((x, z) -> Math.abs(x) > 4 ? DRY : UPPER - Math.floorDiv(Math.clamp(x + z, -1, 40), 10));
        surface.assertNoCorners(-32, 64);
        for (int z = -30; z < 60; z++) {
            assertTrue("two steps in one at " + z, surface.at(0, z) - surface.at(0, z + 1) <= 1);
        }
    }

    @Test
    public void landOneBlockWideInTheWaterIsFlooded() {
        for (int gap : new int[]{0, 1}) {
            IntBinaryOperator heads = (x, z) -> Math.abs(x) > CHANNEL || x == 2 && z >= 4 && z < 9 ? DRY : x < 2 ? UPPER : UPPER - gap;
            Surface surface = new Surface(heads);
            for (int z = 4; z < 9; z++) {
                assertEquals("land at " + z, UPPER - gap, surface.at(2, z));
            }
        }
    }

    @Test
    public void onlyTipsAreFloodedWithoutCleanShores() {
        Surface surface = new Surface((x, z) -> x == 2 && z >= 0 ? DRY : UPPER, (x, z) -> false, false);
        assertEquals("tip", UPPER, surface.at(2, 0));
        assertEquals("strip", DRY, surface.at(2, 9));
    }

    @Test
    public void aTipBetweenDeepStepsIsFloodedAndAWallIsNot() {
        Surface surface = new Surface((x, z) -> Math.abs(x) > CHANNEL || x == 2 && z >= 0 ? DRY : x < 2 ? UPPER + 3 : LOWER);
        assertEquals("tip", LOWER, surface.at(2, 0));
        assertEquals("wall", DRY, surface.at(2, 9));
    }

    @Test
    public void rockOfAFallStaysUnlessItStandsAlone() {
        Rocks rocks = (x, z) -> x == 2 && z == 4 || z == 4 && (x == -2 || x == -3);
        Surface surface = new Surface((x, z) -> Math.abs(x) > CHANNEL || rocks.at(x, z) ? DRY : UPPER, rocks, true);
        assertEquals("single rock", UPPER, surface.at(2, 4));
        assertEquals("rock of two blocks", DRY, surface.at(-2, 4));
    }

    @Test
    public void neighbouringChunksSettleTheSameWater() {
        for (int slant = -3; slant <= 3; slant++) {
            int turned = slant;
            Surface surface = new Surface((x, z) -> Math.abs(z) > 12 + (x & 3) ? DRY : UPPER - Math.floorDiv(3 * x + turned * z, 37));
            for (int chunkX = -2; chunkX < 2; chunkX++) {
                for (int chunkZ = -2; chunkZ < 2; chunkZ++) {
                    WaterLevels here = surface.chunk(chunkX, chunkZ);
                    for (int edge = -1; edge <= 16; edge++) {
                        for (int across = 15; across <= 16; across++) {
                            int x = (chunkX << 4) + across;
                            int z = (chunkZ << 4) + edge;
                            assertEquals("column " + x + "," + z, here.level(x, z), surface.chunk(chunkX + 1, chunkZ).level(x, z));
                            x = (chunkX << 4) + edge;
                            z = (chunkZ << 4) + across;
                            assertEquals("column " + x + "," + z, here.level(x, z), surface.chunk(chunkX, chunkZ + 1).level(x, z));
                        }
                    }
                }
            }
        }
    }

    private static final class Surface {
        private final WaterLevels.Water water;
        private final Map<Long, WaterLevels> chunks = new HashMap<>();

        private Surface(IntBinaryOperator heads) {
            this(heads, (x, z) -> false, true);
        }

        private Surface(IntBinaryOperator heads, Rocks rocks, boolean cleanShores) {
            Reach river = StillReach.of(1L, cleanShores);
            this.water = (x, z, column) -> {
                int head = heads.applyAsInt(x, z);
                if (head == DRY) {
                    column.dry(rocks.at(x, z));
                } else {
                    column.flowing(head, WaterRole.CHANNEL, river);
                }
            };
        }

        private WaterLevels chunk(int chunkX, int chunkZ) {
            return chunks.computeIfAbsent((long) chunkX << 32 | chunkZ & 0xffffffffL, key -> new WaterLevels(chunkX, chunkZ, true, water));
        }

        private int at(int x, int z) {
            return chunk(x >> 4, z >> 4).level(x, z);
        }

        private void assertNoCorners(int from, int to) {
            for (int x = from; x < to; x++) {
                for (int z = from; z < to; z++) {
                    int level = at(x, z);
                    int upper = 0;
                    for (int side : new int[]{at(x + 1, z), at(x - 1, z), at(x, z + 1), at(x, z - 1)}) {
                        upper += level != DRY && side == level + 1 ? 1 : 0;
                    }
                    assertTrue("corner at " + x + "," + z, upper < 2);
                }
            }
        }
    }

    private interface Rocks {
        boolean at(int x, int z);
    }
}
