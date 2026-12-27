package art.arcane.iris.generation.cave.field;

import org.junit.Test;

import java.util.SplittableRandom;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class TunnelCellTest {
    private static final double LEAST_STEEPNESS = 0.0004D;
    private static final double LEAST_CROSSING = 0.03D;

    @Test
    public void aBlockIsInsideWhereItsDistanceFromALineIsUnderTheTunnelsRadius() {
        SplittableRandom random = new SplittableRandom(4_409L);
        ChunkLattice lattice = ChunkLattice.covering(0, 0, 0, 3);
        LatticeCell[] sheets = {new LatticeCell(), new LatticeCell(), new LatticeCell()};
        TunnelCell tunnel = new TunnelCell();
        int inside = 0;
        int outside = 0;
        for (int time = 0; time < 4_000; time++) {
            for (LatticeCell sheet : sheets) {
                sheet.load(field(random, lattice), lattice, 1, 0, 2);
            }
            double widest = random.nextDouble(1D, 7D);
            double tallest = random.nextInt(3) == 0 ? widest : random.nextDouble(1D, 7D);
            long near = tunnel.load(sheets[0], sheets[1], sheets[2], widest, tallest, LEAST_STEEPNESS);
            for (int block = 0; block < LatticeCell.BLOCKS; block++) {
                double share = random.nextInt(3) == 0 ? 1D : random.nextDouble(0.2D, 1D);
                double radius = widest * share;
                double heightRadius = tallest * share;
                boolean expected = false;
                for (int first = 0; first < 2; first++) {
                    for (int second = first + 1; second < 3; second++) {
                        expected |= squaredBlocksFromLine(sheets[first], sheets[second], block, heightRadius / radius) < radius * radius;
                    }
                }
                if (expected) {
                    assertTrue("block " + block + " is left out", (near >>> block & 1L) != 0L);
                }
                if ((near >>> block & 1L) != 0L) {
                    assertEquals("block " + block, expected, tunnel.isInside(block, radius, heightRadius));
                    inside += expected ? 1 : 0;
                    outside += expected ? 0 : 1;
                }
            }
        }
        assertTrue(inside + " inside, " + outside + " outside", inside > 10_000 && outside > 10_000);
    }

    /** A field with one slope all over and a little unevenness, near zero in the cell. */
    private static double[] field(SplittableRandom random, ChunkLattice lattice) {
        double[] values = new double[lattice.pointCount()];
        double slopeX = random.nextDouble(-0.05D, 0.05D);
        double slopeY = random.nextDouble(-0.05D, 0.05D);
        double slopeZ = random.nextDouble(-0.05D, 0.05D);
        double middle = random.nextDouble(-0.3D, 0.3D);
        for (int x = 0; x < 5; x++) {
            for (int layer = 0; layer < 2; layer++) {
                for (int z = 0; z < 5; z++) {
                    values[lattice.pointIndex(x, layer, z)] = middle + ((x - 1.5D) * 4D * slopeX) + ((layer - 0.5D) * 4D * slopeY)
                            + ((z - 2.5D) * 4D * slopeZ) + random.nextDouble(-0.02D, 0.02D);
                }
            }
        }
        return values;
    }

    private static double squaredBlocksFromLine(LatticeCell first, LatticeCell second, int block, double verticalScale) {
        double firstX = first.slopeX();
        double firstY = first.slopeY() * verticalScale;
        double firstZ = first.slopeZ();
        double secondX = second.slopeX();
        double secondY = second.slopeY() * verticalScale;
        double secondZ = second.slopeZ();
        double firstSteepness = Math.max((firstX * firstX) + (firstY * firstY) + (firstZ * firstZ), LEAST_STEEPNESS);
        double secondSteepness = Math.max((secondX * secondX) + (secondY * secondY) + (secondZ * secondZ), LEAST_STEEPNESS);
        double together = (firstX * secondX) + (firstY * secondY) + (firstZ * secondZ);
        double product = firstSteepness * secondSteepness;
        double crossing = product - (together * together);
        if (crossing < product * LEAST_CROSSING) {
            together = Math.copySign(Math.sqrt(product * (1D - LEAST_CROSSING)), together);
            crossing = product * LEAST_CROSSING;
        }
        double firstValue = first.atBlocks()[block];
        double secondValue = second.atBlocks()[block];
        return ((secondSteepness * firstValue * firstValue) - (2D * together * firstValue * secondValue)
                + (firstSteepness * secondValue * secondValue)) / crossing;
    }
}
