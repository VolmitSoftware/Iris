package art.arcane.iris.generation.cave.field;

import art.arcane.iris.generation.hydrology.underground.TestWaterCaves;
import art.arcane.iris.generation.hydrology.underground.WaterCaveCorridor;
import org.junit.Test;

import java.util.Arrays;
import java.util.List;
import java.util.Random;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class CaveLimitsTest {
    private static final int ORIGIN_X = 320;
    private static final int ORIGIN_Z = -784;
    private static final int HEIGHTS = 120;

    @Test
    public void opennessFollowsTheFadesAtEveryHeightOfEveryColumn() {
        Random random = new Random(4_711L);
        for (int chunk = 0; chunk < 60; chunk++) {
            CaveLimits.Columns columns = columns(random, random.nextBoolean());
            CaveWallRelief relief = random.nextBoolean() ? new CaveWallRelief(chunk) : null;
            CaveLimits limits = new CaveLimits(columns, HeightBand.UNLIMITED, relief, WaterCaveCorridor.NONE, ORIGIN_X, ORIGIN_Z);
            for (int column = 0; column < CaveLimits.CHUNK_COLUMNS; column++) {
                for (int y = -2; y < HEIGHTS; y++) {
                    assertEquals("column " + column + " y " + y, openness(columns, relief, column, y), limits.openness(column, y), 0D);
                }
            }
        }
    }

    @Test
    public void aFreeCellIsFullyOpenInEveryBlock() {
        Random random = new Random(9_157L);
        int free = 0;
        int full = 0;
        for (int chunk = 0; chunk < 60; chunk++) {
            CaveLimits.Columns columns = columns(random, true);
            if (random.nextInt(3) > 0) {
                Arrays.fill(columns.weight(), 1D);
            }
            WaterCaveCorridor corridor = random.nextBoolean() ? WaterCaveCorridor.NONE : closing(20 + random.nextInt(20));
            CaveLimits limits = new CaveLimits(columns, HeightBand.UNLIMITED, null, corridor, ORIGIN_X, ORIGIN_Z);
            for (int cell = 0; cell < 16; cell++) {
                for (int bottomY = 0; bottomY < HEIGHTS; bottomY += ChunkLattice.CELL_BLOCKS) {
                    boolean open = true;
                    for (int block = 0; block < LatticeCell.BLOCKS; block++) {
                        int column = (((cell >> 2) * 4 + LatticeCell.stepXOf(block)) << 4) | ((cell & 3) * 4 + LatticeCell.stepZOf(block));
                        int y = bottomY + LatticeCell.layerOf(block);
                        open &= limits.openness(column, y) == 1D && limits.shareLeftByWater(column, y) == 1D;
                    }
                    full += open ? 1 : 0;
                    if (limits.cellIsFree(cell >> 2, cell & 3, bottomY)) {
                        free++;
                        assertTrue("cell " + cell + " y " + bottomY, open);
                    }
                }
            }
        }
        assertTrue(free + " of " + full, free > full * 0.8D);
    }

    /** The rock around the water of a cave that crosses the chunk at a height. */
    private static WaterCaveCorridor closing(int y) {
        return WaterCaveCorridor.of(List.of(TestWaterCaves.straight(5L, ORIGIN_X - 20F, ORIGIN_Z + 8.5F, y)), ORIGIN_X >> 4, ORIGIN_Z >> 4);
    }

    private static CaveLimits.Columns columns(Random random, boolean plain) {
        double[] weight = new double[CaveLimits.CHUNK_COLUMNS];
        CaveLimits.Columns columns = CaveLimits.Columns.of(weight);
        int depthMin = random.nextInt(20);
        int depthMax = 40 + random.nextInt(60);
        double fade = random.nextInt(30) / 2D;
        double ceilingFade = random.nextInt(30) / 2D;
        for (int column = 0; column < CaveLimits.CHUNK_COLUMNS; column++) {
            weight[column] = switch (random.nextInt(4)) {
                case 0 -> 0D;
                case 1 -> random.nextDouble();
                default -> 1D;
            };
            columns.depthMinY()[column] = plain ? depthMin : random.nextInt(20);
            columns.depthMaxY()[column] = plain ? depthMax : random.nextInt(100);
            columns.fadeBlocks()[column] = plain ? fade : random.nextDouble() * 20D;
            columns.ceilingFadeBlocks()[column] = plain ? ceilingFade : random.nextDouble() * 20D;
            columns.topY()[column] = 20 + random.nextInt(90);
            columns.opensToSurface()[column] = random.nextBoolean();
        }
        return columns;
    }

    private static double openness(CaveLimits.Columns columns, CaveWallRelief relief, int column, int y) {
        double weight = columns.weight()[column];
        int belowTop = columns.topY()[column] - y;
        int fromEnd = Math.min(y - columns.depthMinY()[column], columns.depthMaxY()[column] - y);
        if (weight <= 0D || fromEnd < 0 || belowTop < 0) {
            return 0D;
        }
        if (relief != null && weight < 1D) {
            weight += relief.sample(ORIGIN_X + (column >> 4), y, ORIGIN_Z + (column & 15)) * Math.min(weight, 1D - weight);
        }
        double openness = weight * CaveLimits.easeIn(fromEnd, columns.fadeBlocks()[column]);
        return columns.opensToSurface()[column] ? openness : openness * CaveLimits.easeIn(belowTop, columns.ceilingFadeBlocks()[column]);
    }
}
