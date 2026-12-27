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

package art.arcane.iris.generation.procedural.part;

import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.longs.LongList;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;

import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import static art.arcane.iris.generation.procedural.part.HandCells.DOWN;
import static art.arcane.iris.generation.procedural.part.HandCells.SIDES;
import static art.arcane.iris.generation.procedural.part.HandCells.UP;
import static art.arcane.iris.generation.procedural.part.HandCells.beside;

/** What lies in the hollow of a hand, and what runs over its edge. */
final class HandPool {
    private static final Comparator<Long> LOWEST_FIRST = Comparator.<Long>comparingInt(PartCanvas::y).thenComparingInt(PartCanvas::x).thenComparingInt(PartCanvas::z);
    /** How many of the lowest places it is tried at. */
    private static final int TRIES = 6;
    private static final int LEVEL_WAYS = 4;
    /** A shorter fall than this is none. */
    private static final int SHORTEST_FALL = 3;
    /** What stands over the pool's edge is cut away this far up, as a multiple of the size. */
    private static final double HIGHEST_CUT = 0.1;
    /** A fall is one block wider for every so many blocks of the hand. */
    private static final double SIZE_PER_WIDTH = 45;

    /** One block's width of a pool that runs over: the edge it cuts through, what stood over it, and the fall. */
    private record Spill(LongList edge, LongList cut, LongList fall) {
        /** A block in the way weighs as much as two of the fall. */
        int worth() {
            return fall.size() - 2 * (edge.size() + cut.size());
        }
    }

    private final HandCells hand;
    private final double size;
    private final ReachedBox box;

    HandPool(HandCells hand, double size) {
        this.hand = hand;
        this.size = size;
        box = hand.box();
    }

    /** The box around whatever hangs over the edge of the hand. */
    static void measure(HandCells hand, PartFill fill, int role, Integer fallRole) {
        ReachedBox box = hand.box();
        fill.withRole(role).reach(box.minX(), box.minY(), box.minZ(), box.maxX(), box.maxY(), box.maxZ());
        if (fallRole != null) {
            fill.withRole(fallRole).reach(box.minX() - 1, Math.min(0, box.minY()), box.minZ() - 1, box.maxX() + 1, box.maxY(), box.maxZ() + 1);
        }
    }

    /**
     * Fills the deepest hollow under the points as far up as nothing runs out of it.
     *
     * @param fallRole the role of what runs over the edge, null for nothing
     */
    void fill(List<double[]> points, int role, Integer fallRole) {
        LongOpenHashSet deepest = new LongOpenHashSet();
        for (long start : lowest(points)) {
            if (!deepest.contains(start)) {
                LongOpenHashSet filled = filledFrom(start);
                deepest = filled.size() > deepest.size() ? filled : deepest;
            }
        }
        deepest.forEach((long at) -> put(at, role));
        if (!deepest.isEmpty() && fallRole != null) {
            spill(deepest, role, fallRole);
        }
    }

    private void put(long key, int role) {
        double[] middle = {PartCanvas.x(key), PartCanvas.y(key), PartCanvas.z(key)};
        hand.put(PartCanvas.x(key), PartCanvas.y(key), PartCanvas.z(key), role, 0, 0, PartCanvas.Axis.NONE, middle);
    }

    /** Where what falls from the points comes to rest, the lowest places first. */
    private List<Long> lowest(List<double[]> points) {
        Set<Long> starts = new LinkedHashSet<>();
        for (double[] point : points) {
            long at = HandCells.keyOf(point);
            while (hand.isOpen(beside(at, DOWN)) && PartCanvas.y(at) > box.minY()) {
                at = beside(at, DOWN);
            }
            if (hand.isOpen(at) && PartCanvas.y(at) > box.minY()) {
                starts.add(at);
            }
        }
        return starts.stream().sorted(LOWEST_FIRST).limit(TRIES).toList();
    }

    private LongOpenHashSet filledFrom(long start) {
        LongOpenHashSet filled = new LongOpenHashSet();
        LongArrayList surface = LongArrayList.of(start);
        for (int level = PartCanvas.y(start); level <= box.maxY() && !surface.isEmpty(); level++) {
            LongArrayList added = flooded(surface, filled, level);
            if (added == null) {
                break;
            }
            surface.clear();
            for (long key : added) {
                if (PartCanvas.y(key) == level) {
                    surface.add(beside(key, UP));
                }
            }
        }
        return filled;
    }

    /** What more fills up when the pool rises to {@code level} at these points. Null, and nothing filled, when it runs out. */
    private LongArrayList flooded(LongArrayList from, LongOpenHashSet filled, int level) {
        LongArrayList added = new LongArrayList();
        for (long key : from) {
            if (hand.isOpen(key) && filled.add(key)) {
                added.add(key);
            }
        }
        for (int index = 0; index < added.size(); index++) {
            long key = added.getLong(index);
            int x = PartCanvas.x(key);
            int y = PartCanvas.y(key);
            int z = PartCanvas.z(key);
            if (x <= box.minX() || x >= box.maxX() || z <= box.minZ() || z >= box.maxZ() || y <= box.minY()) {
                added.forEach((long own) -> filled.remove(own));
                return null;
            }
            for (int[] side : SIDES) {
                long next = beside(key, side);
                if (y + side[1] <= level && hand.isOpen(next) && filled.add(next)) {
                    added.add(next);
                }
            }
        }
        return added;
    }

    /** Cuts through the edge where little is in the way and the way down is long, and lets the pool fall to the ground there. */
    private void spill(LongOpenHashSet pool, int role, int fallRole) {
        int level = pool.longStream().mapToInt(PartCanvas::y).max().orElseThrow();
        List<Long> surface = pool.longStream().filter(key -> PartCanvas.y(key) == level).boxed().sorted(LOWEST_FIRST).toList();
        Spill best = null;
        long from = 0;
        int[] way = DOWN;
        for (long at : surface) {
            for (int side = 0; side < LEVEL_WAYS; side++) {
                Spill over = over(pool, at, SIDES[side]);
                if (over != null && (best == null || over.worth() > best.worth())) {
                    best = over;
                    from = at;
                    way = SIDES[side];
                }
            }
        }
        if (best == null) {
            return;
        }
        int width = 1 + (int) (size / SIZE_PER_WIDTH);
        for (int beside = -(width / 2); beside < width - width / 2; beside++) {
            long start = beside(from, new int[]{way[2] * beside, 0, way[0] * beside});
            Spill over = pool.contains(start) ? over(pool, start, way) : null;
            if (over != null) {
                over.cut.forEach((long at) -> hand.remove(at));
                over.edge.forEach((long at) -> put(at, role));
                over.fall.forEach((long at) -> put(at, fallRole));
            }
        }
    }

    /** What is in the way on that side and where it goes down behind it. Null where nothing can run over. */
    private Spill over(LongOpenHashSet pool, long from, int[] way) {
        double highest = Math.max(2, size * HIGHEST_CUT);
        Spill over = new Spill(new LongArrayList(), new LongArrayList(), new LongArrayList());
        long at = beside(from, way);
        for (; !hand.isOpen(at); at = beside(at, way)) {
            if (pool.contains(at) || hand.isOpen(beside(at, DOWN))) {
                return null;
            }
            over.edge.add(at);
            for (long above = beside(at, UP); !hand.isOpen(above); above = beside(above, UP)) {
                if (PartCanvas.y(above) - PartCanvas.y(at) > highest) {
                    return null;
                }
                over.cut.add(above);
            }
        }
        for (; hand.isOpen(at) && PartCanvas.y(at) >= 0; at = beside(at, DOWN)) {
            over.fall.add(at);
        }
        return over.edge.isEmpty() || over.fall.size() < SHORTEST_FALL ? null : over;
    }
}
