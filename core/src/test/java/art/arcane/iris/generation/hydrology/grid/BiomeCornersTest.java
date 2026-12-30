package art.arcane.iris.generation.hydrology.grid;

import art.arcane.iris.generation.terrain.AppleMetal;
import org.junit.Assume;
import org.junit.Test;

import java.util.Arrays;
import java.util.SplittableRandom;

import static org.junit.Assert.*;

public class BiomeCornersTest {
    @Test
    public void metalCoversMixedCellsAndPreservesUnusedSuffix() {
        Assume.assumeTrue(System.getProperty("os.name").startsWith("Mac") && "aarch64".equals(System.getProperty("os.arch")));
        try (var device = AppleMetal.openTerrain()) {
            assertNotNull(device);
            assertTrue(BiomeCorners.verify(device));
            compare(device);
        }
    }

    @Test
    public void integerOrderingMatchesDoubleDistances() {
        compare(null);
    }

    private static void compare(GridCompute.TerrainDevice device) {
        SplittableRandom random = new SplittableRandom(43094);
        int size = 4825; // every cell in a 768-block-tall chunk
        int[] cells = new int[size * 3 + 12];
        byte[] choices = new byte[size * 64 + 8];
        for (long seed : new long[]{0, -1, Long.MIN_VALUE, 0x71106ed4fa307feeL}) {
            for (int i = 0; i < size; i++) {
                cells[3*i] = random.nextInt(-7_500_001, 7_500_001);
                cells[3*i+1] = random.nextInt(-512, 512);
                cells[3*i+2] = random.nextInt(-7_500_001, 7_500_001);
            }
            cells[0] = cells[1] = cells[2] = -1;
            Arrays.fill(choices, (byte) -1);
            if (device != null) {
                assertTrue(device.biomeCorners(seed, cells, size, choices));
                assertEquals(-1, choices[size * 64]);
            }
            for (int cell = 0; cell < size; cell++) {
                int x = cells[cell*3], y = cells[cell*3+1], z = cells[cell*3+2];
                for (int i = 0; i < 64; i++) {
                    int expected = BiomeCorners.corner(seed, x, y, z, i);
                    if (device != null) assertEquals(expected, choices[cell * 64 + i]);
                    if (expected != 8) assertEquals(nearest(seed, x, y, z, i), expected);
                }
            }
        }
    }

    private static int nearest(long seed, int x, int y, int z, int i) {
        double least = Double.POSITIVE_INFINITY;
        int winner = -1;
        for (int c = 0; c < 8; c++) {
            int dx = c >> 2, dy = c >> 1 & 1, dz = c & 1;
            long s = next(next(next(seed, x + dx), y + dy), z + dz);
            s = next(next(next(s, x + dx), y + dy), z + dz);
            double a = (i >> 4) * .25 - dx + jitter(s);
            s = next(s, seed);
            double b = (i & 3) * .25 - dy + jitter(s);
            double d = (i >> 2 & 3) * .25 - dz + jitter(next(s, seed));
            double distance = a*a + b*b + d*d;
            if (distance < least) {
                least = distance;
                winner = c;
            }
        }
        return winner;
    }

    private static double jitter(long s) {
        return ((s >> 24 & 1023) - 512) * 8.7890625E-4;
    }

    private static long next(long s, long add) {
        return s * (s * 6364136223846793005L + 1442695040888963407L) + add;
    }
}
