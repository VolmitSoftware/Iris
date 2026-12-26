package art.arcane.iris.generation.datapack.biome;

/**
 * Covers the plane with ragged patches of a few weighted choices, the same ones that TerraBlender draws from a seed: every
 * cell of a coarse grid gets a choice, and then the grid is refined again and again. A refined cell that lies on an old one
 * keeps its choice, one between old cells takes after one of them.
 */
final class Patches {
    private static final int CHOICE = 1;
    // Random numbers of each refinement, the coarsest first. More follow for larger patches.
    private static final int[] FIRST_SALTS = {2000, 2001, 2002, 2003};
    private static final int LATER_SALTS = 1001;
    private static final int LARGEST = 20;
    private static final int NONE = -1;

    private final long choiceSeed;
    private final long[] seeds;
    // The sum of the weights up to and with each choice.
    private final int[] bounds;

    /** @param size how many times the patches double in width beyond the smallest ones */
    Patches(long seed, int size, int... weights) {
        if (size < 0 || size > LARGEST) {
            throw new IllegalArgumentException("size " + size + " is outside [0, " + LARGEST + "]");
        }
        bounds = new int[weights.length];
        int sum = 0;
        for (int i = 0; i < weights.length; i++) {
            if (weights[i] < 0) {
                throw new IllegalArgumentException("weight " + weights[i] + " is negative");
            }
            sum = Math.addExact(sum, weights[i]);
            bounds[i] = sum;
        }
        if (sum == 0) {
            throw new IllegalArgumentException("all weights are 0");
        }
        choiceSeed = salted(seed, CHOICE);
        seeds = new long[FIRST_SALTS.length + size];
        for (int i = 0; i < seeds.length; i++) {
            seeds[i] = salted(seed, i < FIRST_SALTS.length ? FIRST_SALTS[i] : LATER_SALTS + i - FIRST_SALTS.length);
        }
    }

    private static long salted(long seed, long salt) {
        long mixed = salt;
        for (int i = 0; i < 3; i++) {
            mixed = BiomeCells.next(mixed, salt);
        }
        long result = seed;
        for (int i = 0; i < 3; i++) {
            result = BiomeCells.next(result, mixed);
        }
        return result;
    }

    private static long random(long seed, int x, int z) {
        long random = BiomeCells.next(BiomeCells.next(seed, x), z);
        return BiomeCells.next(BiomeCells.next(random, x), z);
    }

    private static int pick(long random, int count) {
        return Math.floorMod(random >> 24, count);
    }

    int at(int x, int z) {
        return grid(seeds.length, x, z, 1, 1)[0];
    }

    /** The choices of a square of cells, those of one X after another. */
    int[] fill(int fromX, int fromZ, int width) {
        return grid(seeds.length, fromX, fromZ, width, width);
    }

    private int[] grid(int refinements, int fromX, int fromZ, int sizeX, int sizeZ) {
        int[] cells = new int[sizeX * sizeZ];
        if (bounds.length == 1) {
            return cells;
        }
        if (refinements == 0) {
            for (int i = 0; i < cells.length; i++) {
                cells[i] = choose(random(choiceSeed, fromX + i / sizeZ, fromZ + i % sizeZ));
            }
            return cells;
        }
        int oldX = fromX >> 1;
        int oldZ = fromZ >> 1;
        int oldSizeZ = (fromZ + sizeZ >> 1) - oldZ + 1;
        int[] old = grid(refinements - 1, oldX, oldZ, (fromX + sizeX >> 1) - oldX + 1, oldSizeZ);
        long seed = seeds[refinements - 1];
        for (int i = 0; i < cells.length; i++) {
            int x = fromX + i / sizeZ;
            int z = fromZ + i % sizeZ;
            int here = ((x >> 1) - oldX) * oldSizeZ + (z >> 1) - oldZ;
            cells[i] = (x & 1) == 0 && (z & 1) == 0 ? old[here] : between(seed, old, here, oldSizeZ, x, z, refinements > 1);
        }
        return cells;
    }

    private int choose(long random) {
        int drawn = pick(random, bounds[bounds.length - 1]);
        int choice = 0;
        while (drawn >= bounds[choice]) {
            choice++;
        }
        return choice;
    }

    /** @param settles whether the middle of four old cells follows most of them */
    private static int between(long seed, int[] old, int here, int nextX, int x, int z, boolean settles) {
        long random = random(seed, x & ~1, z & ~1);
        if ((x & 1) == 0) {
            return old[pick(random, 2) == 0 ? here : here + 1];
        }
        random = BiomeCells.next(random, seed);
        if ((z & 1) == 0) {
            return old[pick(random, 2) == 0 ? here : here + nextX];
        }
        int common = settles ? mostCommon(old[here], old[here + nextX], old[here + 1], old[here + nextX + 1]) : NONE;
        if (common != NONE) {
            return common;
        }
        int corner = pick(BiomeCells.next(random, seed), 4);
        return old[here + (corner & 1) * nextX + (corner >> 1)];
    }

    /** The choice that more of the four have than any other, or {@link #NONE}. */
    private static int mostCommon(int a, int b, int c, int d) {
        if (a == b) {
            return c == d && c != a ? NONE : a;
        }
        if (c == d) {
            return c;
        }
        return a == c || a == d ? b == (a == c ? d : c) ? NONE : a : b == c || b == d ? b : NONE;
    }
}
