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

package art.arcane.iris.structure.layout;

import art.arcane.iris.generation.procedural.built.BlockShape;
import art.arcane.iris.generation.procedural.built.MaterialForms;
import art.arcane.iris.generation.procedural.part.ProceduralMaterial;
import art.arcane.iris.generation.terrain.IrisMaterialPalette;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;

import java.util.Arrays;

/** Blocks of a wall while it is drawn, so later parts can cut into earlier ones. Heights are world y. */
final class Masonry {
    private static final int LOWEST = -2_048;
    private static final int[][] BESIDE = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};

    private final Long2ObjectOpenHashMap<Stone> stones = new Long2ObjectOpenHashMap<>();
    private final LongOpenHashSet loose = new LongOpenHashSet();

    /**
     * One kind of block: what it is made of and how it is cut.
     *
     * @param forms the cut blocks the material names itself; null when it names none
     */
    record Stone(IrisMaterialPalette blocks, MaterialForms forms, BlockShape shape) {
        static Stone of(IrisMaterialPalette blocks) {
            return new Stone(blocks, null, BlockShape.FULL);
        }

        static Stone of(ProceduralMaterial material) {
            return new Stone(material.blocks(), material.forms(), BlockShape.FULL);
        }

        Stone cut(BlockShape cut) {
            return new Stone(blocks, forms, cut);
        }

        private boolean isSame(Stone other) {
            return this == other || other != null && blocks == other.blocks && forms == other.forms && shape.equals(other.shape);
        }
    }

    void put(int x, int y, int z, Stone stone) {
        stones.put(key(x, y, z), stone);
    }

    /** Puts a block that is among the first to fall, like the raised pieces of battlements. */
    void putLoose(int x, int y, int z, Stone stone) {
        put(x, y, z, stone);
        loose.add(key(x, y, z));
    }

    boolean isLoose(int x, int y, int z) {
        return loose.contains(key(x, y, z)) && has(x, y, z);
    }

    void fill(int x, int z, int from, int to, Stone stone) {
        for (int y = from; y <= to; y++) {
            stones.put(key(x, y, z), stone);
        }
    }

    void open(int x, int z, int from, int to) {
        for (int y = from; y <= to; y++) {
            stones.remove(key(x, y, z));
        }
    }

    boolean has(int x, int y, int z) {
        return stones.containsKey(key(x, y, z));
    }

    Stone at(int x, int y, int z) {
        return stones.get(key(x, y, z));
    }

    /** Every column that has blocks, as the lowest and highest height of its run of blocks without a gap in between. */
    void forEachRun(RunVisitor visitor) {
        long[] keys = sorted();
        int start = 0;
        for (int index = 1; index <= keys.length; index++) {
            if (index == keys.length || keys[index] != keys[index - 1] + 1 || y(keys[index]) == LOWEST) {
                visitor.visit(x(keys[start]), z(keys[start]), y(keys[start]), y(keys[index - 1]));
                start = index;
            }
        }
    }

    interface RunVisitor {
        void visit(int x, int z, int from, int to);
    }

    private interface PieceVisitor {
        void visit(int x, int z, GroundRun piece);
    }

    /**
     * Hands every block to the draft, runs of the same kind together. Columns under objects are left out.
     *
     * @param aged how much of it is mossy and cracked, from 0 to 1
     */
    void raise(LayoutDraft draft, double aged) {
        forEachPiece(aged, (x, z, piece) -> {
            if (!draft.isOccupied(x, z)) {
                draft.raise(x, z, piece);
            }
        });
    }

    /** What stands in a plot, without the columns that stay {@code free}. */
    GroundWorks within(LayoutBounds plot, LayoutDraft.Columns free, double aged) {
        GroundWorks within = new GroundWorks();
        forEachPiece(aged, (x, z, piece) -> {
            if (plot.contains(x, z) && !free.contains(x, z)) {
                within.raise(x, z, piece);
            }
        });
        return within;
    }

    /** Every run of the same kind of block. */
    private void forEachPiece(double aged, PieceVisitor visitor) {
        forEachRun((x, z, from, to) -> {
            int start = from;
            for (int y = from + 1; y <= to + 1; y++) {
                Stone stone = at(x, start, z);
                if (y > to || !stone.isSame(at(x, y, z))) {
                    visitor.visit(x, z, new GroundRun(start, y - 1, stone.blocks(), stone.forms(), stone.shape(), aged));
                    start = y;
                }
            }
        });
    }

    /**
     * Drops every block that nothing holds: a block stands on the ground or on another, or hangs on up to
     * {@code overhang} blocks beside one that does.
     */
    void settle(LayoutDraft draft, int overhang) {
        LongOpenHashSet held = new LongOpenHashSet(stones.size());
        LongArrayList edge = new LongArrayList();
        for (long key : sorted()) {
            if (held.contains(key - 1) || y(key) <= draft.ground(x(key), z(key)) + 1) {
                held.add(key);
                edge.add(key);
            }
        }
        for (int away = 1; away <= overhang; away++) {
            LongArrayList next = new LongArrayList();
            for (int index = 0; index < edge.size(); index++) {
                long key = edge.getLong(index);
                for (int[] side : BESIDE) {
                    long beside = key(x(key) + side[0], y(key), z(key) + side[1]);
                    while (stones.containsKey(beside) && held.add(beside)) {
                        next.add(beside);
                        beside++;
                    }
                }
            }
            edge = next;
        }
        stones.keySet().removeIf(key -> !held.contains(key));
    }

    private long[] sorted() {
        long[] keys = stones.keySet().toLongArray();
        Arrays.sort(keys);
        return keys;
    }

    static long key(int x, int y, int z) {
        return (long) x << 38 | (z & 0x3FFFFFFL) << 12 | y - LOWEST;
    }

    static int x(long key) {
        return (int) (key >> 38);
    }

    static int y(long key) {
        return (int) (key & 0xFFF) + LOWEST;
    }

    static int z(long key) {
        return (int) (key << 26 >> 38);
    }
}
