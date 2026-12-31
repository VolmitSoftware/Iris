/*
 * Iris is a World Generator for Minecraft Bukkit Servers
 * Copyright (c) 2026 Arcane Arts (Volmit Software)
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */

package art.arcane.iris.generation.chunk;

import art.arcane.iris.generation.block.BoundBlockState;
import art.arcane.iris.generation.runtime.ScratchPool;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import art.arcane.volmlib.nativelib.terrain.NativeSectionVolume;
import art.arcane.volmlib.util.hunk.Hunk;

import java.lang.invoke.MethodHandles;
import java.lang.invoke.VarHandle;
import java.util.Arrays;
import java.util.function.ToIntFunction;

public final class SectionBuffer implements Hunk<NativeBlockState>, NativeSectionVolume, ColumnExtent, ColumnRunHunk<NativeBlockState>,
        ColumnReadHunk<NativeBlockState> {
    private static final BoundBlockState AIR = BoundBlockState.of("AIR");
    private static final ScratchPool<short[][]> SPARES = new ScratchPool<>(() -> new short[0][]);
    private static final VarHandle SECTIONS = MethodHandles.arrayElementVarHandle(short[][].class);
    private static final VarHandle COLUMN_TOPS = MethodHandles.arrayElementVarHandle(int[].class);
    private static final int SECTION_CELLS = 4096;
    private static final int MAX_PALETTE_ID = 0xFFFF;
    private static final int INITIAL_PALETTE_CAPACITY = 64;
    private static final int COLUMN_SLICE_SHIFT = 5;

    private final int height;
    private final short[][] sections;
    private final int[] columnTops;
    private final Object paletteLock = new Object();
    private PaletteEntry[] slots;
    private NativeBlockState[] states;
    private int paletteSize;
    private NativeBlockState air;
    private PaletteEntry lastEntry;
    // One array for each section, so racing writers of a new section all bring the same one.
    private short[][] spares;

    public SectionBuffer(int height) {
        if (height <= 0) {
            throw new IllegalArgumentException("Unsupported section buffer height " + height);
        }
        this.height = height;
        this.sections = new short[(height + 15) >> 4][];
        this.columnTops = new int[16 << COLUMN_SLICE_SHIFT];
        Arrays.fill(columnTops, -1);
        this.slots = new PaletteEntry[INITIAL_PALETTE_CAPACITY << 1];
        this.states = new NativeBlockState[INITIAL_PALETTE_CAPACITY];
        this.paletteSize = 1;
    }

    /** An empty buffer that writes into the section arrays of released ones. */
    public static SectionBuffer borrow(int height) {
        SectionBuffer buffer = new SectionBuffer(height);
        int count = buffer.sections.length;
        short[][] arrays = SPARES.borrow();
        if (arrays.length < count) {
            arrays = Arrays.copyOf(arrays, count);
        }
        for (int index = 0; index < count; index++) {
            if (arrays[index] != null) {
                Arrays.fill(arrays[index], (short) 0);
            }
        }
        buffer.spares = arrays;
        return buffer;
    }

    /**
     * Hands the section arrays of a borrowed buffer to the next one and leaves this one without blocks. Every task on
     * the buffer must have ended, so do not call it after a failure.
     */
    public void release() {
        short[][] arrays = spares;
        if (arrays == null) {
            return;
        }
        spares = null;
        for (int index = 0; index < sections.length; index++) {
            short[] section = sections[index];
            if (section != null) {
                arrays[index] = section;
                sections[index] = null;
            }
        }
        Arrays.fill(columnTops, -1);
        SPARES.release(arrays);
    }

    @Override
    public int getWidth() {
        return 16;
    }

    @Override
    public int getHeight() {
        return height;
    }

    @Override
    public int getDepth() {
        return 16;
    }

    public int paletteId(NativeBlockState state) {
        if (state == null) {
            return 0;
        }
        PaletteEntry last = lastEntry;
        if (last != null && last.state == state) {
            return last.id;
        }
        PaletteEntry[] table = slots;
        int mask = table.length - 1;
        int slot = System.identityHashCode(state) & mask;
        PaletteEntry entry;
        while ((entry = table[slot]) != null) {
            if (entry.state == state) {
                lastEntry = entry;
                return entry.id;
            }
            slot = (slot + 1) & mask;
        }
        return insert(state);
    }

    @Override
    public void setRaw(int x, int y, int z, NativeBlockState t) {
        if (t == null) {
            return;
        }
        writableSection(y >> 4)[((y & 15) << 8) | (z << 4) | x] = (short) paletteId(t);
        raiseTop((x << COLUMN_SLICE_SHIFT) | z, y);
    }

    @Override
    public NativeBlockState getRaw(int x, int y, int z) {
        if (y < 0 || y >= height) {
            return air();
        }
        short[] section = sections[y >> 4];
        if (section != null) {
            int id = section[((y & 15) << 8) | (z << 4) | x] & 0xFFFF;
            if (id != 0) {
                return state(id);
            }
        }
        return air();
    }

    @Override
    public NativeBlockState getStoredRaw(int x, int y, int z) {
        if (y < 0 || y >= height) {
            return null;
        }
        short[] section = sections[y >> 4];
        if (section == null) {
            return null;
        }
        int id = section[((y & 15) << 8) | (z << 4) | x] & 0xFFFF;
        return id == 0 ? null : state(id);
    }

    /**
     * A reader local to one generation task. A palette id never changes its meaning, even
     * when another worker adds more states. Classify each id once and read successive
     * columns as bytes without materializing arrays of block references.
     */
    public static final class ColumnFlags {
        public static SectionBuffer sections(Hunk<NativeBlockState> source) {
            var raw = source instanceof ColumnExtentListeningHunk<?> listening ? listening.readSource() : source;
            return raw instanceof SectionBuffer sections ? sections : null;
        }

        private final Hunk<NativeBlockState> source;
        private final SectionBuffer buffer;
        private final ToIntFunction<NativeBlockState> classify;
        private final NativeBlockState[] fallback;
        private int[] codes = new int[INITIAL_PALETTE_CAPACITY];
        private byte[] fallbackFlags;

        public ColumnFlags(Hunk<NativeBlockState> source, ToIntFunction<NativeBlockState> classify) {
            this.source = source;
            this.classify = classify;
            buffer = sections(source);
            fallback = buffer == null ? new NativeBlockState[Math.max(Long.SIZE, source.getHeight())] : null;
        }

        /** Reads an inclusive vertical range into the beginning of the array. */
        public void read(int x, int z, int from, int to, byte[] flags) {
            if (buffer == null) {
                ColumnReadHunk.readColumn(source, x, z, from, to, fallback, 0);
                NativeBlockState previous = null;
                byte code = 0;
                for (int row = 0; row <= to - from; row++) {
                    if (previous != fallback[row]) {
                        previous = fallback[row];
                        code = previous == null ? 0 : (byte) classify.applyAsInt(previous);
                    }
                    flags[row] = code;
                }
                return;
            }
            int column = (z << 4) | x;
            int y = from;
            while (y <= to) {
                int last = Math.min(to, y | 15);
                short[] section = y < 0 || y >= buffer.height ? null : buffer.sections[y >> 4];
                if (section == null) {
                    Arrays.fill(flags, y - from, last - from + 1, (byte) code(0));
                } else {
                    for (int i = y; i <= last; i++) {
                        int id = section[((i & 15) << 8) | column] & 0xffff;
                        flags[i - from] = (byte) code(id);
                    }
                }
                y = last + 1;
            }
        }

        /** Packs the low bit of each classification into a word, starting with the lowest row. */
        public long readMask(int x, int z, int from, int to) {
            if (to < from || (long) to - from >= Long.SIZE) {
                throw new IllegalArgumentException("Expected one to 64 column rows");
            }
            long mask = 0L;
            if (buffer == null) {
                if (fallbackFlags == null) {
                    fallbackFlags = new byte[Long.SIZE];
                }
                read(x, z, from, to, fallbackFlags);
                for (int row = 0; row <= to - from; row++) {
                    mask |= (fallbackFlags[row] & 1L) << row;
                }
                return mask;
            }
            int column = (z << 4) | x;
            int previous = -1;
            long bit = 0L;
            int count = to - from + 1;
            for (int row = 0; row < count; ) {
                int y = from + row;
                int end = Math.min(count, row + 16 - (y & 15));
                short[] section = y < 0 || y >= buffer.height ? null : buffer.sections[y >> 4];
                if (section == null) {
                    if ((code(0) & 1) != 0) {
                        mask |= ((1L << (end - row)) - 1) << row;
                    }
                    row = end;
                } else {
                    for (int index = ((y & 15) << 8) | column; row < end; row++, index += 256) {
                        int id = section[index] & 0xffff;
                        if (id != previous) {
                            previous = id;
                            bit = code(id) & 1;
                        }
                        mask |= bit << row;
                    }
                }
            }
            return mask;
        }

        private int code(int id) {
            if (id < codes.length && codes[id] != 0) {
                return codes[id];
            }
            if (id >= codes.length) {
                codes = Arrays.copyOf(codes, Math.max(id + 1, codes.length << 1));
            }
            NativeBlockState block = id == 0 ? buffer.air() : buffer.state(id);
            // The ninth bit marks a cached entry even when its low byte is zero.
            return codes[id] = 256 | (block == null ? 0 : classify.applyAsInt(block));
        }
    }

    @Override
    public void readColumn(int x, int z, int yFromInclusive, int yToInclusive, NativeBlockState[] target, int targetOffset) {
        int column = (z << 4) | x;
        int shift = targetOffset - yFromInclusive;
        int y = yFromInclusive;
        NativeBlockState empty = air();
        NativeBlockState[] known = states;
        while (y <= yToInclusive) {
            if (y < 0 || y >= height) {
                target[shift + y] = empty;
                y++;
                continue;
            }
            int sectionIndex = y >> 4;
            int last = Math.min(Math.min(yToInclusive, height - 1), (sectionIndex << 4) | 15);
            short[] section = sections[sectionIndex];
            if (section == null) {
                Arrays.fill(target, shift + y, shift + last + 1, empty);
            } else {
                for (int row = y; row <= last; row++) {
                    int id = section[((row & 15) << 8) | column] & 0xFFFF;
                    NativeBlockState state = id == 0 ? empty : id < known.length ? known[id] : null;
                    target[shift + row] = state == null ? state(id) : state;
                }
            }
            y = last + 1;
        }
    }

    @Override
    public void fillColumnRun(int x, int z, int yFromInclusive, int yToInclusive, NativeBlockState value) {
        if (value == null || yToInclusive < yFromInclusive) {
            return;
        }
        fillColumnRun(x, z, yFromInclusive, yToInclusive, paletteId(value));
    }

    public void fillColumnRun(int localX, int localZ, int yFromInclusive, int yToInclusive, int paletteId) {
        if (paletteId == 0 || yToInclusive < yFromInclusive) {
            return;
        }
        short value = (short) paletteId;
        int column = (localZ << 4) | localX;
        int y = yFromInclusive;
        while (y <= yToInclusive) {
            int sectionIndex = y >> 4;
            short[] section = writableSection(sectionIndex);
            int last = Math.min(yToInclusive, (sectionIndex << 4) | 15);
            int end = ((last & 15) << 8) | column;
            for (int index = ((y & 15) << 8) | column; index <= end; index += 256) {
                section[index] = value;
            }
            y = last + 1;
        }
        raiseTop((localX << COLUMN_SLICE_SHIFT) | localZ, yToInclusive);
    }

    @Override
    public int highestStoredY(int x, int z) {
        return (int) COLUMN_TOPS.getOpaque(columnTops, (x << COLUMN_SLICE_SHIFT) | z);
    }

    @Override
    public int sectionCount() {
        return sections.length;
    }

    /** The live array of a section, or null when nothing was written there. Valid only until {@link #release()}. */
    @Override
    public short[] section(int sectionIndex) {
        return sections[sectionIndex];
    }

    @Override
    public NativeBlockState[] palette() {
        synchronized (paletteLock) {
            return Arrays.copyOf(states, paletteSize);
        }
    }

    private NativeBlockState air() {
        NativeBlockState resolved = air;
        if (resolved == null) {
            resolved = AIR.get();
            air = resolved;
        }
        return resolved;
    }

    private short[] writableSection(int sectionIndex) {
        short[] section = sections[sectionIndex];
        return section != null ? section : openSection(sectionIndex);
    }

    private short[] openSection(int sectionIndex) {
        short[][] arrays = spares;
        short[] created = arrays == null ? null : arrays[sectionIndex];
        if (created == null) {
            created = new short[SECTION_CELLS];
        }
        short[] witness = (short[]) SECTIONS.compareAndExchange(sections, sectionIndex, (short[]) null, created);
        return witness == null ? created : witness;
    }

    private void raiseTop(int column, int y) {
        int top = (int) COLUMN_TOPS.getOpaque(columnTops, column);
        while (y > top) {
            int witness = (int) COLUMN_TOPS.compareAndExchange(columnTops, column, top, y);
            if (witness == top) {
                return;
            }
            top = witness;
        }
    }

    private NativeBlockState state(int id) {
        NativeBlockState[] current = states;
        if (id < current.length) {
            NativeBlockState state = current[id];
            if (state != null) {
                return state;
            }
        }
        synchronized (paletteLock) {
            return states[id];
        }
    }

    private int insert(NativeBlockState state) {
        synchronized (paletteLock) {
            PaletteEntry[] table = slots;
            int mask = table.length - 1;
            int slot = System.identityHashCode(state) & mask;
            PaletteEntry entry;
            while ((entry = table[slot]) != null) {
                if (entry.state == state) {
                    return entry.id;
                }
                slot = (slot + 1) & mask;
            }
            int id = paletteSize;
            if (id > MAX_PALETTE_ID) {
                throw new IllegalStateException("A chunk wrote more than " + MAX_PALETTE_ID + " distinct block state instances");
            }
            NativeBlockState[] current = states;
            if (id == current.length) {
                current = Arrays.copyOf(current, current.length << 1);
            }
            current[id] = state;
            states = current;
            paletteSize = id + 1;
            PaletteEntry created = new PaletteEntry(state, id);
            if (id << 1 >= table.length) {
                slots = rehash(table, created);
            } else {
                table[slot] = created;
            }
            return id;
        }
    }

    private static PaletteEntry[] rehash(PaletteEntry[] table, PaletteEntry created) {
        PaletteEntry[] grown = new PaletteEntry[table.length << 1];
        for (PaletteEntry entry : table) {
            if (entry != null) {
                place(grown, entry);
            }
        }
        place(grown, created);
        return grown;
    }

    private static void place(PaletteEntry[] table, PaletteEntry entry) {
        int mask = table.length - 1;
        int slot = System.identityHashCode(entry.state) & mask;
        while (table[slot] != null) {
            slot = (slot + 1) & mask;
        }
        table[slot] = entry;
    }

    private record PaletteEntry(NativeBlockState state, int id) {
    }
}
