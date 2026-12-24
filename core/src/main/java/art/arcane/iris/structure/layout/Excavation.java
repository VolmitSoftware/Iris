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

import it.unimi.dsi.fastutil.longs.LongIterator;
import it.unimi.dsi.fastutil.longs.LongLinkedOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;

/** The space a dungeon hollows out, and the hull around it. Positions are relative to the middle of the site. */
final class Excavation {
    private static final int BITS = 21;
    private static final long MASK = (1L << BITS) - 1;
    /** The six blocks a block touches. */
    static final int[][] AROUND = {{1, 0, 0}, {-1, 0, 0}, {0, 0, 1}, {0, 0, -1}, {0, 1, 0}, {0, -1, 0}};

    /** A stone with this many open sides holds on to nothing. */
    private static final int LOOSE = 5;

    private final LongLinkedOpenHashSet lined = new LongLinkedOpenHashSet();
    private final LongLinkedOpenHashSet bare = new LongLinkedOpenHashSet();
    private final LongOpenHashSet kept = new LongOpenHashSet();
    private final LongOpenHashSet flooded = new LongOpenHashSet();

    /** @param walled whether the space gets walls of its own, instead of the rock around it */
    void open(int x, int y, int z, boolean walled) {
        long key = key(x, y, z);
        kept.remove(key);
        if (walled) {
            bare.remove(key);
            lined.add(key);
        } else if (!lined.contains(key)) {
            bare.add(key);
        }
    }

    /** Takes back that a block was opened. */
    void close(int x, int y, int z) {
        lined.remove(key(x, y, z));
        bare.remove(key(x, y, z));
    }

    /** Tells that a fluid goes into open space. */
    void flood(int x, int y, int z) {
        flooded.add(key(x, y, z));
    }

    /** Whether the block holds back a fluid beside or over it. */
    boolean isDam(int x, int y, int z) {
        return !flooded.isEmpty() && (flooded.contains(key(x + 1, y, z)) || flooded.contains(key(x - 1, y, z)) || flooded.contains(key(x, y, z + 1))
                || flooded.contains(key(x, y, z - 1)) || flooded.contains(key(x, y + 1, z)));
    }

    boolean isOpen(int x, int y, int z) {
        long key = key(x, y, z);
        return lined.contains(key) || bare.contains(key);
    }

    /** Whether the block is a stone that sticks out into the open and holds on to one other at most. */
    boolean isLoose(int x, int y, int z) {
        int open = 0;
        for (int[] step : AROUND) {
            open += isOpen(x + step[0], y + step[1], z + step[2]) ? 1 : 0;
        }
        return open >= LOOSE && !isOpen(x, y, z);
    }

    /** Whether there is open space next to the block at its own height. */
    boolean isBeside(int x, int y, int z) {
        return isOpen(x + 1, y, z) || isOpen(x - 1, y, z) || isOpen(x, y, z + 1) || isOpen(x, y, z - 1);
    }

    /** Leaves a block alone that something else put there. */
    void keep(int x, int y, int z) {
        kept.add(key(x, y, z));
    }

    boolean isKept(int x, int y, int z) {
        return kept.contains(key(x, y, z));
    }

    void forEachOpen(Cell visitor) {
        visit(lined, visitor);
        visit(bare, visitor);
    }

    private static void visit(LongLinkedOpenHashSet cells, Cell visitor) {
        for (LongIterator iterator = cells.iterator(); iterator.hasNext(); ) {
            long key = iterator.nextLong();
            visitor.at(x(key), y(key), z(key));
        }
    }

    /** The blocks around the space, each once: all of them around a walled one, those one could see around a bare one. */
    void hull(Hull visitor) {
        LongOpenHashSet seen = new LongOpenHashSet();
        visit(lined, (x, y, z) -> {
            for (int nearX = -1; nearX <= 1; nearX++) {
                for (int nearY = -1; nearY <= 1; nearY++) {
                    for (int nearZ = -1; nearZ <= 1; nearZ++) {
                        around(seen, x + nearX, y + nearY, z + nearZ, true, visitor);
                    }
                }
            }
        });
        visit(bare, (x, y, z) -> {
            for (int[] step : AROUND) {
                around(seen, x + step[0], y + step[1], z + step[2], false, visitor);
            }
        });
    }

    private void around(LongOpenHashSet seen, int x, int y, int z, boolean walled, Hull visitor) {
        if (!isOpen(x, y, z) && !isKept(x, y, z) && seen.add(key(x, y, z))) {
            visitor.at(x, y, z, isOpen(x, y + 1, z) ? Side.FLOOR : isOpen(x, y - 1, z) ? Side.CEILING : Side.WALL, walled);
        }
    }

    static long key(int x, int y, int z) {
        return x & MASK | (y & MASK) << BITS | (z & MASK) << 2 * BITS;
    }

    private static int x(long key) {
        return signed(key);
    }

    private static int y(long key) {
        return signed(key >>> BITS);
    }

    private static int z(long key) {
        return signed(key >>> 2 * BITS);
    }

    private static int signed(long value) {
        return (int) ((value & MASK) << Long.SIZE - BITS >> Long.SIZE - BITS);
    }

    enum Side {
        FLOOR, CEILING, WALL
    }

    interface Cell {
        void at(int x, int y, int z);
    }

    interface Hull {
        void at(int x, int y, int z, Side side, boolean walled);
    }
}
