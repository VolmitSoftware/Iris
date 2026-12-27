package art.arcane.iris.world.history;

import art.arcane.volmlib.util.hunk.bits.DataContainer;
import art.arcane.volmlib.util.hunk.storage.PaletteOrHunk;
import art.arcane.volmlib.util.mantle.runtime.MantleChunk;
import art.arcane.volmlib.util.matter.Matter;
import art.arcane.volmlib.util.matter.MatterSlice;

import java.util.Arrays;

/** Visits what a mantle chunk holds, one section at a time. */
final class ChunkCells {
    private static final int SECTION_VOLUME = 4096;

    private final MantleChunk<Matter> chunk;
    private final byte[] ids = new byte[SECTION_VOLUME];

    ChunkCells(MantleChunk<Matter> chunk) {
        this.chunk = chunk;
    }

    <T> void forEach(Class<T> type, Visitor<T> visitor) {
        for (int section = 0; section < chunk.sectionCount(); section++) {
            Matter matter = chunk.get(section);
            MatterSlice<T> slice = matter == null ? null : matter.getSlice(type);
            if (slice != null) {
                visit(slice, section << 4, visitor);
            }
        }
    }

    @SuppressWarnings("unchecked")
    private <T> void visit(MatterSlice<T> slice, int baseY, Visitor<T> visitor) {
        Object[] values = slice instanceof PaletteOrHunk<?> storage && storage.isPalette()
                ? ((DataContainer<T>) storage.palette()).copyPresentIds(ids) : null;
        if (values == null) {
            slice.iterateSync((Integer x, Integer y, Integer z, T value) -> visitor.visit(x, baseY + y, z, value));
            return;
        }
        for (int position = 0; position < SECTION_VOLUME; position++) {
            int id = ids[position] & 0xFF;
            if (id != 0) {
                visitor.visit(position & 15, baseY + (position >> 4 & 15), position >> 8, (T) values[id]);
            }
        }
        Arrays.fill(ids, (byte) 0);
    }

    @FunctionalInterface
    interface Visitor<T> {
        void visit(int localX, int y, int localZ, T value);
    }
}
