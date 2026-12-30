package art.arcane.iris.generation.hydrology.grid;

import java.util.SplittableRandom;

/** Compare the computed corner for every block in a sample of quart cells before publishing a device. */
final class BiomeCorners {
    private BiomeCorners() {}

    static boolean verify(GridCompute.TerrainDevice device) {
        try {
            long seed = 0xba1d060d5874123bL;
            SplittableRandom random = new SplittableRandom(17);
            int[] cells = new int[3 * 64];
            for (int i = 0; i < cells.length; i++) cells[i] = random.nextInt(-7_500_000, 7_500_000);
            byte[] result = new byte[64 * 64];
            if (!device.biomeCorners(seed, cells, 64, result)) return false;
            for (int i = 0; i < result.length; i++) {
                int at = i / 64 * 3;
                if (result[i] != corner(seed, cells[at], cells[at + 1], cells[at + 2], i & 63)) {
                    throw new IllegalStateException("unexpected biome corner at sample " + i);
                }
            }
            return true;
        } catch (RuntimeException | LinkageError failure) {
            System.getLogger(BiomeCorners.class.getName()).log(System.Logger.Level.WARNING,
                    "Iris using CPU biome selection (" + failure + ")");
            return false;
        }
    }

    // Distances in units of 1/10240 of a block offset within the quart cell.
    static int corner(long seed, int x, int y, int z, int offset) {
        int nearest = 8;
        int least = Integer.MAX_VALUE;
        for (int c = 0; c < 8; c++) {
            int a = c >> 2, b = c >> 1 & 1, d = c & 1;
            long s = seed;
            for (int i = 0; i < 2; i++) s = next(next(next(s, x + a), y + b), z + d);
            int dx = ((offset >> 4) - 4 * a) * 2560 + shift(s);
            int dy = ((offset & 3) - 4 * b) * 2560 + shift(s = next(s, seed));
            int dz = ((offset >> 2 & 3) - 4 * d) * 2560 + shift(next(s, seed));
            int distance = dx * dx + dy * dy + dz * dz;
            if (distance < least) {
                nearest = c;
                least = distance;
            } else if (distance == least) {
                nearest = 8;
            }
        }
        return nearest;
    }

    private static long next(long s, long add) {
        return s * (s * 6364136223846793005L + 1442695040888963407L) + add;
    }

    private static int shift(long s) {
        return (((int) (s >>> 24) & 1023) - 512) * 9;
    }
}
