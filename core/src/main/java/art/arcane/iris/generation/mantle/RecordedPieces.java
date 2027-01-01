/*
 * Iris is a World Generator for Minecraft Servers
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

package art.arcane.iris.generation.mantle;

import art.arcane.iris.generation.block.B;
import art.arcane.iris.generation.cache.HeapBytes;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import art.arcane.volmlib.util.cache.CacheKey;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongSet;
import it.unimi.dsi.fastutil.longs.LongSets;

import java.util.BitSet;

/**
 * Everything the pieces of a structure write, by the chunk it lies in and in the order it was placed. What depends on the
 * block that stands there is decided when a chunk is written.
 */
final class RecordedPieces {
    /** The block only goes where nothing stands. */
    static final int FREE = 1 << 8;
    /** With {@link #FREE}, water is nothing. */
    static final int ENTERS = 1 << 9;
    /** The block goes everywhere but into a solid one. */
    static final int YIELDS = 1 << 10;
    /** The position is emptied and keeps the water that stands there. */
    static final int EMPTIED = 1 << 11;
    private static final int Y_SHIFT = 12;
    private static final int MAXIMUM_Y = (1 << 31 - Y_SHIFT) - 1;
    private static final int COLUMN_AND_FLAGS = (1 << Y_SHIFT) - 1;

    private final Long2ObjectOpenHashMap<Part> parts = new Long2ObjectOpenHashMap<>();
    private final ObjectSourcePlan.ValueTable values = new ObjectSourcePlan.ValueTable();

    /** @param value a block, or anything else that belongs to the block recorded last at the position */
    void add(int x, int y, int z, Object value, int flags) {
        if (y < 0 || y > MAXIMUM_Y) {
            return;
        }
        Part part = parts.computeIfAbsent(CacheKey.key(x >> 4, z >> 4), ignored -> new Part());
        part.add(y, flags | (z & 15) << 4 | x & 15, values.indexOf(value));
    }

    RecordedPieces trimmed() {
        for (Part part : parts.values()) {
            part.trim(values.size());
        }
        parts.trim();
        return this;
    }

    /** The chunks the pieces have a block in, by {@link CacheKey}. */
    LongSet chunks() {
        return LongSets.unmodifiable(parts.keySet());
    }

    /** Writes what lies in the chunk and tells {@code placed} of each block. */
    void write(MantleWriter writer, int chunkX, int chunkZ, PlacedBlock placed) {
        Part part = parts.get(CacheKey.key(chunkX, chunkZ));
        if (part == null) {
            return;
        }
        boolean stands = false;
        for (int index = 0; index < part.cells.size(); index++) {
            int cell = part.cells.getInt(index);
            int x = chunkX << 4 | cell & 15;
            int y = part.y(cell);
            int z = chunkZ << 4 | cell >> 4 & 15;
            Object value = values.get(part.value(index));
            if (!(value instanceof NativeBlockState state)) {
                if (stands) {
                    writer.setData(x, y, z, value);
                }
                continue;
            }
            stands = ((cell & FREE) == 0 || writer.isFree(x, y, z, (cell & ENTERS) != 0)) && ((cell & YIELDS) == 0 || !writer.isSolid(x, y, z));
            if (stands) {
                NativeBlockState block = (cell & EMPTIED) != 0 ? writer.emptied(x, y, z) : state;
                writer.set(x, y, z, block);
                placed.at(x, y, z, block);
            }
        }
    }

    /** Whether a piece has a block here that is not air. */
    boolean meets(int x, int y, int z) {
        Part part = parts.get(CacheKey.key(x >> 4, z >> 4));
        return part != null && y >= part.lowest && y <= part.highest && part.solid(values).get(y - part.lowest << 8 | (z & 15) << 4 | x & 15);
    }

    /** About how much memory it takes. */
    long heapBytes() {
        long bytes = values.payloadBytes() + HeapBytes.list(values.size());
        for (Part part : parts.values()) {
            bytes += (part.values == null ? 1L : 2L) * (HeapBytes.object(HeapBytes.REFERENCE + Integer.BYTES) + HeapBytes.ints(part.cells.size()))
                    + 32L * (part.highest - part.lowest + 1);
        }
        return bytes;
    }

    @FunctionalInterface
    interface PlacedBlock {
        /** @param y counted from the bottom of the world */
        void at(int x, int y, int z, NativeBlockState state);
    }

    private static final class Part {
        /** From the lowest bit: column, flags, height. Without {@link #values}, the height counts from {@link #lowest} and the value follows it. */
        private final IntArrayList cells = new IntArrayList();
        /** Null while the cells hold the values. */
        private IntArrayList values = new IntArrayList();
        private int lowest = Integer.MAX_VALUE;
        private int highest = Integer.MIN_VALUE;
        private volatile BitSet solid;

        private void add(int y, int columnAndFlags, int value) {
            if (values == null) {
                unpack();
            }
            lowest = Math.min(lowest, y);
            highest = Math.max(highest, y);
            cells.add(y << Y_SHIFT | columnAndFlags);
            values.add(value);
        }

        private int y(int cell) {
            return values == null ? lowest + (cell >>> Y_SHIFT & (1 << heightBits()) - 1) : cell >>> Y_SHIFT;
        }

        private int value(int index) {
            return values == null ? cells.getInt(index) >>> Y_SHIFT + heightBits() : values.getInt(index);
        }

        private int heightBits() {
            return Integer.SIZE - Integer.numberOfLeadingZeros(highest - lowest);
        }

        /** @param valueCount how many values the table has */
        private void trim(int valueCount) {
            if (values != null) {
                if (valueCount - 1 <= -1 >>> Y_SHIFT + heightBits()) {
                    pack();
                } else {
                    values.trim();
                }
            }
            cells.trim();
        }

        private void pack() {
            int valueShift = Y_SHIFT + heightBits();
            for (int index = 0; index < cells.size(); index++) {
                int cell = cells.getInt(index);
                cells.set(index, values.getInt(index) << valueShift | (cell >>> Y_SHIFT) - lowest << Y_SHIFT | cell & COLUMN_AND_FLAGS);
            }
            values = null;
        }

        private void unpack() {
            IntArrayList unpacked = new IntArrayList(cells.size() + 1);
            for (int index = 0; index < cells.size(); index++) {
                int cell = cells.getInt(index);
                unpacked.add(value(index));
                cells.set(index, y(cell) << Y_SHIFT | cell & COLUMN_AND_FLAGS);
            }
            values = unpacked;
        }

        private BitSet solid(ObjectSourcePlan.ValueTable table) {
            BitSet known = solid;
            if (known == null) {
                known = new BitSet();
                for (int index = 0; index < cells.size(); index++) {
                    int cell = cells.getInt(index);
                    if (table.get(value(index)) instanceof NativeBlockState state && !B.isAir(state)) {
                        known.set(y(cell) - lowest << 8 | cell & 255);
                    }
                }
                solid = known;
            }
            return known;
        }
    }
}
