package art.arcane.iris.generation.cave.field;

import org.junit.Test;

import java.util.SplittableRandom;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class LatticeCellTest {
    private static final double ROUNDING = 1.0E-12D;

    @Test
    public void everyBlockIsInterpolatedBetweenTheCornersAndStaysInTheirRange() {
        SplittableRandom random = new SplittableRandom(91L);
        ChunkLattice lattice = ChunkLattice.covering(0, 0, 0, 15);
        double[] values = new double[lattice.pointCount()];
        LatticeCell cell = new LatticeCell();
        for (int time = 0; time < 200; time++) {
            for (int point = 0; point < values.length; point++) {
                values[point] = random.nextDouble(-1D, 1D);
            }
            int cellX = random.nextInt(4);
            int cellY = random.nextInt(4);
            int cellZ = random.nextInt(4);
            cell.load(values, lattice, cellX, cellY, cellZ);
            double[] blocks = cell.atBlocks();
            for (int block = 0; block < 64; block++) {
                double shareX = ((block >> 2) & 3) / 4D;
                double shareY = (block >> 4) / 4D;
                double shareZ = (block & 3) / 4D;
                double expected = 0D;
                for (int corner = 0; corner < 8; corner++) {
                    double share = ((corner & 1) == 0 ? 1D - shareX : shareX) * ((corner & 2) == 0 ? 1D - shareY : shareY) * ((corner & 4) == 0 ? 1D - shareZ : shareZ);
                    expected += share * values[lattice.pointIndex(cellX + (corner & 1), cellY + ((corner >> 1) & 1), cellZ + (corner >> 2))];
                }
                assertEquals(expected, blocks[block], ROUNDING);
                assertEquals(blocks[block], cell.at(block & 15, shareY), 0D);
                assertTrue(blocks[block] >= cell.lowest() - ROUNDING && blocks[block] <= cell.highest() + ROUNDING);
            }
        }
    }
}
