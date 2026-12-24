package art.arcane.iris.generation.mantle;

import art.arcane.iris.world.storage.matter.PreObjectMatterCell;
import art.arcane.volmlib.util.hunk.bits.DataContainer;
import art.arcane.volmlib.util.hunk.storage.PaletteOrHunk;
import art.arcane.volmlib.util.mantle.runtime.MantleChunk;
import art.arcane.volmlib.util.matter.Matter;
import art.arcane.volmlib.util.matter.MatterCavern;
import art.arcane.volmlib.util.matter.MatterSlice;

/**
 * Which blocks of one mantle chunk are carved, one bit per block and column by column, copied once under the chunk monitor.
 * A cavern an object replaced counts as it was before the object.
 */
final class CarvedMask {
    private static final int COLUMNS = 256;
    private static final int SECTION_BLOCKS = 16;

    private final int height;
    private final int wordsPerColumn;
    private final long[] carved;

    private CarvedMask(int height) {
        this.height = height;
        this.wordsPerColumn = (height + Long.SIZE - 1) / Long.SIZE;
        this.carved = new long[COLUMNS * wordsPerColumn];
    }

    static CarvedMask of(MantleChunk<Matter> chunk, int height) {
        CarvedMask mask = new CarvedMask(height);
        int sections = Math.min(chunk.sectionCount(), (height + SECTION_BLOCKS - 1) / SECTION_BLOCKS);
        synchronized (chunk) {
            for (int section = 0; section < sections; section++) {
                Matter matter = chunk.exists(section) ? chunk.get(section) : null;
                if (matter != null) {
                    mask.read(matter, section * SECTION_BLOCKS);
                }
            }
        }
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

    @SuppressWarnings("unchecked")
    private void read(Matter matter, int baseY) {
        MatterSlice<MatterCavern> caverns = matter.getSlice(MatterCavern.class);
        if (caverns instanceof PaletteOrHunk<?> storage && storage.isPalette()) {
            ((DataContainer<MatterCavern>) storage.palette()).iteratePresent((int position, MatterCavern cavern) ->
                    set(position & 15, baseY + ((position >> 4) & 15), position >> 8, cavern));
        } else if (caverns != null) {
            caverns.iterateSync((Integer x, Integer y, Integer z, MatterCavern cavern) -> set(x, baseY + y, z, cavern));
        }
        MatterSlice<PreObjectMatterCell> journal = matter.getSlice(PreObjectMatterCell.class);
        if (journal != null) {
            journal.iterateSync((Integer x, Integer y, Integer z, PreObjectMatterCell cell) -> {
                if (cell != null && cell.cavernCaptured()) {
                    set(x, baseY + y, z, cell.cavern());
                }
            });
        }
    }

    private void set(int x, int y, int z, MatterCavern cavern) {
        if (y >= height) {
            return;
        }
        int word = (column(x, z) * wordsPerColumn) + (y / Long.SIZE);
        if (cavern != null && cavern.isCavern()) {
            carved[word] |= 1L << y;
        } else {
            carved[word] &= ~(1L << y);
        }
    }

    private static int column(int x, int z) {
        return ((x & 15) << 4) | (z & 15);
    }
}
