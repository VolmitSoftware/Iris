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

import it.unimi.dsi.fastutil.ints.IntArrayFIFOQueue;
import it.unimi.dsi.fastutil.ints.IntArrayList;

import java.util.Arrays;

/**
 * Finds the columns beside a wall that have to be blocked so that nobody walks around its ends: the cheapest cut between
 * the paths inside and the land outside, where water and drops already do their part. A maximum flow gives it.
 */
final class WallGaps {
    /** Stands for a column that can not be built on. */
    static final int NEVER = 1 << 20;
    private static final int[][] SIDES = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
    private static final int NONE = -1;

    private final Land land;
    private final LayoutBounds area;
    private final int[] heights;
    private final int[] costs;
    private final int[] through;
    /** What flows out of a column over each of its sides. */
    private final int[][] across;

    /** The land the way out leads over. */
    interface Land {
        /** The height somebody stands at in a column, or {@link LayoutTerrain#DRY} where nobody can. */
        int height(int x, int z);

        /** What it costs to block the column. */
        int cost(int x, int z);

        /** Whether the way out starts on the column. */
        boolean isStart(int x, int z);
    }

    WallGaps(Land land, LayoutBounds area) {
        this.land = land;
        this.area = area;
        heights = new int[area.width() * area.depth()];
        costs = new int[heights.length];
        through = new int[heights.length];
        across = new int[SIDES.length][heights.length];
        for (int index = 0; index < heights.length; index++) {
            heights[index] = land.height(x(index), z(index));
        }
    }

    private int x(int index) {
        return area.minX() + index / area.depth();
    }

    private int z(int index) {
        return area.minZ() + index % area.depth();
    }

    /** The columns to block; empty when nobody gets out anyway, null when nothing keeps them from it. */
    IntArrayList cut() {
        IntArrayList starts = new IntArrayList();
        for (int index = 0; index < heights.length; index++) {
            costs[index] = heights[index] == LayoutTerrain.DRY ? 0 : land.cost(x(index), z(index));
            if (heights[index] != LayoutTerrain.DRY && land.isStart(x(index), z(index))) {
                starts.add(index);
            }
        }
        int[] from = new int[2 * heights.length];
        for (int end = search(starts, from); end != NONE; end = search(starts, from)) {
            int least = NEVER;
            for (int state = end; from[state] != state; state = from[state]) {
                least = Math.min(least, room(from[state], state));
            }
            if (least == NEVER) {
                return null;
            }
            for (int state = end; from[state] != state; state = from[state]) {
                push(from[state], state, least);
            }
        }
        IntArrayList cut = new IntArrayList();
        for (int index = 0; index < heights.length; index++) {
            if (from[2 * index] != NONE && from[2 * index + 1] == NONE) {
                cut.add(index);
            }
        }
        return cut;
    }

    int columnX(int cut) {
        return x(cut);
    }

    int columnZ(int cut) {
        return z(cut);
    }

    /** Looks for a way from the starts over the edge of the area. A column has two states, entered at twice its index and left from the one after. */
    private int search(IntArrayList starts, int[] from) {
        Arrays.fill(from, NONE);
        IntArrayFIFOQueue open = new IntArrayFIFOQueue();
        for (int start : starts) {
            from[2 * start] = 2 * start;
            open.enqueue(2 * start);
        }
        while (!open.isEmpty()) {
            int state = open.dequeueInt();
            int index = state / 2;
            if (state % 2 == 1 && isEdge(index)) {
                return state;
            }
            int other = state ^ 1;
            if (from[other] == NONE && room(state, other) > 0) {
                from[other] = state;
                open.enqueue(other);
            }
            for (int side = 0; side < SIDES.length; side++) {
                int beside = beside(index, side);
                int next = 2 * beside + 1 - state % 2;
                if (beside != NONE && from[next] == NONE && room(state, next) > 0) {
                    from[next] = state;
                    open.enqueue(next);
                }
            }
        }
        return NONE;
    }

    private boolean isEdge(int index) {
        int row = index % area.depth();
        return index < area.depth() || index >= heights.length - area.depth() || row == 0 || row == area.depth() - 1;
    }

    /** The column on a side that one can step to, or {@link #NONE}. */
    private int beside(int index, int side) {
        int column = index / area.depth() + SIDES[side][0];
        int row = index % area.depth() + SIDES[side][1];
        if (column < 0 || row < 0 || column >= area.width() || row >= area.depth()) {
            return NONE;
        }
        int beside = column * area.depth() + row;
        return heights[beside] != LayoutTerrain.DRY && Math.abs(heights[beside] - heights[index]) <= 1 ? beside : NONE;
    }

    /** How much more can flow from one state to one next to it. */
    private int room(int from, int to) {
        int index = from / 2;
        if (index == to / 2) {
            return from % 2 == 0 ? costs[index] == NEVER ? NEVER : costs[index] - through[index] : through[index];
        }
        return from % 2 == 1 ? NEVER : across[side(to / 2, index)][to / 2];
    }

    private void push(int from, int to, int amount) {
        int index = from / 2;
        if (index == to / 2) {
            through[index] += from % 2 == 0 ? amount : -amount;
        } else if (from % 2 == 1) {
            across[side(index, to / 2)][index] += amount;
        } else {
            across[side(to / 2, index)][to / 2] -= amount;
        }
    }

    private int side(int index, int beside) {
        int away = beside - index;
        return away == area.depth() ? 0 : away == -area.depth() ? 1 : away == 1 ? 2 : 3;
    }
}
