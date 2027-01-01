package art.arcane.iris.generation.stage;

import art.arcane.iris.generation.block.B;
import art.arcane.iris.generation.chunk.ColumnExtentListeningHunk;
import art.arcane.iris.generation.chunk.SectionBuffer;
import art.arcane.iris.generation.runtime.ScratchPool;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import art.arcane.volmlib.util.hunk.Hunk;

import java.util.Arrays;

/**
 * Solid rows for the whole decoration pass. The first scan runs on the chunk palette,
 * before any decorator writes. Keep the bits live through floor and ceiling placement,
 * including writes into columns we have yet to visit.
 */
final class CaveSolids implements ColumnExtentListeningHunk.Listener<NativeBlockState> {
    private static final ScratchPool<int[]> ROWS = new ScratchPool<>(() -> new int[0]);

    /** Null once they are released, so that no late read sees the rows of another chunk. */
    private int[] rows;

    CaveSolids(int[] rows) {
        this.rows = rows;
    }

    static CaveSolids capture(Hunk<NativeBlockState> output) {
        SectionBuffer buffer = SectionBuffer.ColumnFlags.sections(output);
        if (buffer == null) return null;
        NativeBlockState[] palette = buffer.palette();
        short[] codes = new short[palette.length];
        for (int id = 1; id < codes.length; id++) {
            codes[id] = B.isSolid(palette[id]) ? (short) 1 : 0;
        }
        short[][] sections = new short[buffer.sectionCount()][];
        for (int i = 0; i < sections.length; i++) {
            sections[i] = buffer.section(i);
        }
        int[] rows = ROWS.borrow();
        // Keep the exact length of the chunk. A write above its sections has to fail here, before it reaches the blocks.
        if (rows.length != sections.length * 256) {
            rows = new int[sections.length * 256];
        }
        scan(codes, sections, rows);
        return new CaveSolids(rows);
    }

    /** @param rows 256 for each section; what they held before is overwritten */
    static void scan(short[] codes, short[][] sections, int[] rows) {
        Arrays.fill(rows, 0);
        for (int s = 0; s < sections.length; s++) {
            short[] blocks = sections[s];
            if (blocks == null) continue;
            int base = s << 8;
            for (int y = 0; y < 16; y++) {
                int layer = y << 8;
                for (int col = 0; col < 256; col++) {
                    rows[base + col] |= codes[blocks[layer + col] & 0xffff] << y;
                }
            }
        }
    }

    /** Lends the rows to the next chunk. A chunk that fails keeps them, and the collector takes both. */
    void release() {
        int[] released = rows;
        if (released == null) {
            return;
        }
        rows = null;
        ROWS.release(released);
    }

    @Override
    public void onWrite(int x, int y, int z, NativeBlockState block) {
        if (block == null) return;
        int index = ((y >> 4) << 8) | (z << 4) | x;
        int bit = 1 << (y & 15);
        if (B.isSolid(block)) rows[index] |= bit;
        else rows[index] &= ~bit;
    }

    /** One to 64 consecutive rows. Bits above the requested range are ignored by SolidColumn. */
    long read(int x, int z, int from, int to) {
        int i = ((from >> 4) << 8) | (z << 4) | x;
        long bits = rows[i] >>> (from & 15);
        int shift = 16 - (from & 15);
        for (; shift <= to - from; shift += 16) {
            i += 256;
            bits |= (long) rows[i] << shift;
        }
        return bits;
    }
}
