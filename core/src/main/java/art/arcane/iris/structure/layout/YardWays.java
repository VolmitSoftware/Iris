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

import it.unimi.dsi.fastutil.ints.IntArrayList;

/**
 * How one walks through a yard from its entrance, two columns abreast, so no alley ends up too narrow. A place counts from
 * its corner with the lowest x and z.
 */
final class YardWays {
    private final LayoutBounds area;
    private final int depth;
    private final boolean[] passage;
    private final int entrance;
    private final boolean[] wide;
    private boolean[] reached;
    private final int[] queue;

    /**
     * @param open     the columns one can walk on, in the order of the area
     * @param passage  the ones that are wide enough alone, like those in a gate
     * @param entrance the column everything is reached from
     */
    YardWays(LayoutBounds area, boolean[] open, boolean[] passage, int entrance) {
        this.area = area;
        this.depth = area.depth();
        this.passage = passage;
        this.entrance = entrance;
        this.wide = new boolean[open.length];
        this.queue = new int[open.length];
        for (int index = 0; index < open.length; index++) {
            wide[index] = open[index] && (passage[index] || index + depth < open.length && index % depth < depth - 1
                    && open[index + depth] && open[index + 1] && open[index + depth + 1]);
        }
        this.reached = walked();
    }

    /** Whether one gets to every one of the doors as the yard is. */
    boolean reachesAll(IntArrayList doors) {
        return areReached(reached, doors);
    }

    /** Whether one gets to all doors, and to that of the building itself, with a building on the plot. */
    boolean leavesAll(LayoutBounds plot, int door, IntArrayList doors) {
        if (!isReached(reached, door)) {
            return false;
        }
        LayoutBounds blocked = blocked(plot);
        IntArrayList closed = close(blocked, plot);
        boolean[] left = isGoneAround(blocked) ? reached : walked();
        boolean leaves = isReached(left, door) && areReached(left, doors);
        for (int index : closed) {
            wide[index] = true;
        }
        return leaves;
    }

    /** Puts a building on the plot for good. */
    void build(LayoutBounds plot) {
        LayoutBounds blocked = blocked(plot);
        IntArrayList closed = close(blocked, plot);
        if (!isGoneAround(blocked)) {
            reached = walked();
            return;
        }
        for (int index : closed) {
            reached[index] = false;
        }
    }

    /** The places that take in a column of a plot, which start one column before it. */
    private static LayoutBounds blocked(LayoutBounds plot) {
        return new LayoutBounds(plot.minX() - 1, plot.minZ() - 1, plot.maxX(), plot.maxZ());
    }

    /** Takes the places a building stands in the way of out of the wide ones, and returns them. */
    private IntArrayList close(LayoutBounds blocked, LayoutBounds plot) {
        IntArrayList closed = new IntArrayList();
        for (int x = Math.max(area.minX(), blocked.minX()); x <= Math.min(area.maxX(), blocked.maxX()); x++) {
            for (int z = Math.max(area.minZ(), blocked.minZ()); z <= Math.min(area.maxZ(), blocked.maxZ()); z++) {
                if (wide[index(x, z)] && (plot.contains(x, z) || !passage[index(x, z)])) {
                    wide[index(x, z)] = false;
                    closed.add(index(x, z));
                }
            }
        }
        return closed;
    }

    /** Whether the reached places next to the blocked ones hang together, so that every way through them has a way around. */
    private boolean isGoneAround(LayoutBounds blocked) {
        for (int x = Math.max(area.minX(), blocked.minX()); x <= Math.min(area.maxX(), blocked.maxX()); x++) {
            for (int z = Math.max(area.minZ(), blocked.minZ()); z <= Math.min(area.maxZ(), blocked.maxZ()); z++) {
                if (wide[index(x, z)] || index(x, z) == entrance) {
                    return false;
                }
            }
        }
        LayoutBounds ring = blocked.grown(1);
        int across = ring.width() - 1;
        int along = ring.depth() - 1;
        boolean before = isReached(ring.minX(), ring.minZ() + 1);
        int parts = 0;
        for (int step = 0; step < 2 * (across + along); step++) {
            boolean here = step < across ? isReached(ring.minX() + step, ring.minZ())
                    : step < across + along ? isReached(ring.maxX(), ring.minZ() + step - across)
                    : step < 2 * across + along ? isReached(ring.maxX() - (step - across - along), ring.maxZ())
                    : isReached(ring.minX(), ring.maxZ() - (step - 2 * across - along));
            parts += here && !before ? 1 : 0;
            before = here;
        }
        return parts <= 1;
    }

    private boolean isReached(int x, int z) {
        return area.contains(x, z) && reached[index(x, z)];
    }

    private int index(int x, int z) {
        return (x - area.minX()) * depth + z - area.minZ();
    }

    /** Every place one gets to over the wide ones. */
    private boolean[] walked() {
        boolean[] walked = new boolean[wide.length];
        walked[entrance] = true;
        queue[0] = entrance;
        int count = 1;
        for (int next = 0; next < count; next++) {
            int at = queue[next];
            int row = at % depth;
            count = walk(walked, at - depth >= 0 ? at - depth : at, count);
            count = walk(walked, at + depth < wide.length ? at + depth : at, count);
            count = walk(walked, row > 0 ? at - 1 : at, count);
            count = walk(walked, row < depth - 1 ? at + 1 : at, count);
        }
        return walked;
    }

    private int walk(boolean[] walked, int index, int count) {
        if (walked[index] || !wide[index]) {
            return count;
        }
        walked[index] = true;
        queue[count] = index;
        return count + 1;
    }

    private boolean areReached(boolean[] places, IntArrayList doors) {
        for (int door : doors) {
            if (!isReached(places, door)) {
                return false;
            }
        }
        return true;
    }

    /** Whether one of the four places that take in the column of a door is reached and still wide. */
    private boolean isReached(boolean[] places, int door) {
        for (int beside = 0; beside < 4; beside++) {
            int back = beside & 1;
            int aside = beside >> 1;
            int index = door - back * depth - aside;
            if (index >= 0 && door % depth >= aside && places[index] && (wide[index] || index == entrance)) {
                return true;
            }
        }
        return false;
    }
}
