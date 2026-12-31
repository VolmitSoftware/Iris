package art.arcane.iris.generation.mantle;

import art.arcane.volmlib.util.mantle.runtime.MantleChunk;
import art.arcane.volmlib.util.matter.Matter;
import art.arcane.volmlib.util.matter.MatterCavern;

import java.util.Arrays;

/**
 * Which blocks of one mantle chunk are carved, one bit per block and column by column, copied once under the chunk monitor.
 * A cavern an object replaced counts as it was before the object.
 */
final class CarvedMask {
    private static final int COLUMNS = 256;
    private static final int SECTION_BLOCKS = 16;
    private static final int SECTIONS_PER_WORD = Long.SIZE / SECTION_BLOCKS;
    private static final int SLICE_WORDS = SECTION_BLOCKS * SECTION_BLOCKS / Long.SIZE;
    private static final int SECTION_WORDS = SECTION_BLOCKS * SLICE_WORDS;

    private final int height;
    private final int wordsPerColumn;
    private final long[] carved;
    private final long[] marks = new long[SECTION_WORDS];

    private CarvedMask(int height) {
        this.height = height;
        this.wordsPerColumn = (height + Long.SIZE - 1) / Long.SIZE;
        this.carved = new long[COLUMNS * wordsPerColumn];
    }

    static CarvedMask of(MantleChunk<Matter> chunk, int height) {
        return snapshot(chunk, height, null);
    }

    /** Reuse only the storage. Neighbouring sweeps can change the rock between snapshots. */
    static CarvedMask snapshot(MantleChunk<Matter> chunk, int height, CarvedMask previous) {
        CarvedMask mask;
        if (previous == null || previous.height != height) {
            mask = new CarvedMask(height);
        } else {
            mask = previous;
            Arrays.fill(mask.carved, 0L);
        }
        int sections = Math.min(chunk.sectionCount(), (height + SECTION_BLOCKS - 1) / SECTION_BLOCKS);
        long[] marks = mask.marks;
        synchronized (chunk) {
            for (int section = 0; section < sections; section++) {
                Matter matter = chunk.exists(section) ? chunk.get(section) : null;
                if (matter != null) {
                    Arrays.fill(marks, 0L);
                    TerrainMatterView.markCaverns(matter, MatterCavern::isCavern, marks);
                    for (int z = 0; z < SECTION_BLOCKS; z++) {
                        mask.read(marks, z, section);
                    }
                }
            }
        }
        mask.cutOffAtTheTop();
        return mask;
    }

    /** The lowest carved block of a column at {@code y} or above it, or the height where there is none. */
    int carvedFrom(int x, int y, int z) {
        return next(x, y, z, 0L);
    }

    /** The lowest block of a column at {@code y} or above it that is not carved, or the height where there is none. */
    int rockFrom(int x, int y, int z) {
        return next(x, y, z, -1L);
    }

    private int next(int x, int y, int z, long inverted) {
        if (y >= height) {
            return height;
        }
        int first = column(x, z) * wordsPerColumn;
        int word = y / Long.SIZE;
        long left = (carved[first + word] ^ inverted) & (-1L << y);
        while (left == 0L) {
            if (++word == wordsPerColumn) {
                return height;
            }
            left = carved[first + word] ^ inverted;
        }
        return Math.min(height, (word * Long.SIZE) + Long.numberOfTrailingZeros(left));
    }

    /**
     * Takes over one slice of a section across Z. The marks hold four rows of 16 blocks along X to a word, the lowest row
     * first; turned over, they hold four columns of 16 blocks each.
     */
    private void read(long[] marks, int z, int section) {
        int first = z * SLICE_WORDS;
        if ((marks[first] | marks[first + 1] | marks[first + 2] | marks[first + 3]) == 0L) {
            return;
        }
        long columns0 = turnSquares(marks[first]);
        long columns1 = turnSquares(marks[first + 1]);
        long columns2 = turnSquares(marks[first + 2]);
        long columns3 = turnSquares(marks[first + 3]);
        long swapped = ((columns0 >>> 4) ^ columns1) & 0x0F0F0F0F0F0F0F0FL;
        columns0 ^= swapped << 4;
        columns1 ^= swapped;
        swapped = ((columns2 >>> 4) ^ columns3) & 0x0F0F0F0F0F0F0F0FL;
        columns2 ^= swapped << 4;
        columns3 ^= swapped;
        swapped = ((columns0 >>> 8) ^ columns2) & 0x00FF00FF00FF00FFL;
        columns0 ^= swapped << 8;
        columns2 ^= swapped;
        swapped = ((columns1 >>> 8) ^ columns3) & 0x00FF00FF00FF00FFL;
        columns1 ^= swapped << 8;
        columns3 ^= swapped;
        add(columns0, 0, z, section);
        add(columns1, 4, z, section);
        add(columns2, 8, z, section);
        add(columns3, 12, z, section);
    }

    /** Swaps rows and columns inside each square of four by four bits, which lie side by side in four rows of 16. */
    private static long turnSquares(long rows) {
        long swapped = (rows ^ (rows >>> 15)) & 0x0000AAAA0000AAAAL;
        long turned = rows ^ swapped ^ (swapped << 15);
        swapped = (turned ^ (turned >>> 30)) & 0x00000000CCCCCCCCL;
        return turned ^ swapped ^ (swapped << 30);
    }

    /** Adds what a section holds of four columns side by side along X. */
    private void add(long columns, int x, int z, int section) {
        int word = (column(x, z) * wordsPerColumn) + (section / SECTIONS_PER_WORD);
        int shift = (section % SECTIONS_PER_WORD) * SECTION_BLOCKS;
        int nextColumn = SECTION_BLOCKS * wordsPerColumn;
        carved[word] |= (columns & 0xFFFFL) << shift;
        carved[word + nextColumn] |= ((columns >>> 16) & 0xFFFFL) << shift;
        carved[word + (2 * nextColumn)] |= ((columns >>> 32) & 0xFFFFL) << shift;
        carved[word + (3 * nextColumn)] |= (columns >>> 48) << shift;
    }

    /** Drops what a section that reaches over the top holds there. */
    private void cutOffAtTheTop() {
        if (height % Long.SIZE == 0) {
            return;
        }
        long belowTop = (1L << height) - 1L;
        for (int word = wordsPerColumn - 1; word < carved.length; word += wordsPerColumn) {
            carved[word] &= belowTop;
        }
    }

    private static int column(int x, int z) {
        return ((x & 15) << 4) | (z & 15);
    }
}
