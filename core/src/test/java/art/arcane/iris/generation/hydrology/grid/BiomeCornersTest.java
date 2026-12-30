package art.arcane.iris.generation.hydrology.grid;

import art.arcane.iris.generation.terrain.AppleMetal;
import org.junit.Assume;
import org.junit.Test;

import java.util.Arrays;
import java.util.SplittableRandom;

import static org.junit.Assert.*;

public class BiomeCornersTest {
    @Test
    public void simultaneousTransfersKeepTheirOwnSeedAndCells() throws Exception {
        try (GridCompute.Device device = OpenClGrid.open()) {
            Assume.assumeNotNull(device);
            Assume.assumeTrue(BiomeCorners.verify(device));
            // Calls that race a full queue fall back to Java. Every accepted result must
            // belong to the caller, including after a queue has been used by another thread.
            try (var pool = java.util.concurrent.Executors.newFixedThreadPool(12)) {
                var start = new java.util.concurrent.CountDownLatch(1);
                var calls = new java.util.ArrayList<java.util.concurrent.Future<Integer>>();
                for (int task = 0; task < 24; task++) {
                    long seed = 23L - 17L * task;
                    calls.add(pool.submit(() -> {
                        SplittableRandom random = new SplittableRandom(seed);
                        int[] cells = new int[3 * 512];
                        byte[] choices = new byte[64 * 512 + 1];
                        int accepted = 0;
                        start.await();
                        for (int round = 0; round < 8; round++) {
                            for (int j = 0; j < cells.length; j++) cells[j] = random.nextInt(-20000, 20000);
                            int count = 512 - round;
                            choices[count * 64] = -1;
                            if (!device.biomeCorners(seed, cells, count, choices)) continue;
                            assertEquals(-1, choices[count * 64]);
                            for (int j = 0; j < count * 64; j += 31) {
                                int at = j / 64 * 3;
                                assertEquals(BiomeCorners.corner(seed, cells[at], cells[at + 1], cells[at + 2], j & 63),
                                        choices[j]);
                            }
                            accepted++;
                        }
                        return accepted;
                    }));
                }
                start.countDown();
                int accepted = 0;
                for (var call : calls) accepted += call.get(60, java.util.concurrent.TimeUnit.SECONDS);
                assertTrue(accepted > 0);
            }
        }
    }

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
