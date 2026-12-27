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
    /** How far the column on each side is in the arrays. */
    private final int[] offsets;
    /** One bit for every side of a column one can step over. */
    private final byte[] open;
    /**
     * How many steps every state is from the starts, or {@link #NONE}. A column has two states, entered at twice its index
     * and left from the one after.
     */
    private final int[] ranks;
    private final int[] queue;
    /** The ways on from a state that are used up: first the one to its column's other state, then one for every side. */
    private final byte[] tried;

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
        offsets = new int[]{area.depth(), -area.depth(), 1, -1};
        open = new byte[heights.length];
        ranks = new int[2 * heights.length];
        queue = new int[ranks.length];
        tried = new byte[ranks.length];
        for (int index = 0; index < heights.length; index++) {
            heights[index] = land.height(x(index), z(index));
        }
        for (int index = 0; index < heights.length; index++) {
            for (int side = 0; side < SIDES.length && heights[index] != LayoutTerrain.DRY; side++) {
                open[index] |= (byte) (leads(index, side) ? 1 << side : 0);
            }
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
        if (getsOut(starts, NEVER)) {
            return null;
        }
        while (getsOut(starts, 1)) {
            fill(starts);
        }
        IntArrayList cut = new IntArrayList();
        for (int index = 0; index < heights.length; index++) {
            if (ranks[2 * index] != NONE && ranks[2 * index + 1] == NONE) {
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

    /** Ranks the states by their distance from the starts on ways with some room left, and tells whether one of them leads over the edge of the area. */
    private boolean getsOut(IntArrayList starts, int least) {
        Arrays.fill(ranks, NONE);
        int count = 0;
        for (int start : starts) {
            ranks[2 * start] = 0;
            queue[count++] = 2 * start;
        }
        boolean isOut = false;
        for (int next = 0; next < count; next++) {
            int state = queue[next];
            if (isOut(state)) {
                isOut = true;
                continue;
            }
            for (int way = 0; way <= SIDES.length; way++) {
                int to = to(state, way);
                if (to != NONE && ranks[to] == NONE && room(state, way) >= least) {
                    ranks[to] = ranks[state] + 1;
                    queue[count++] = to;
                }
            }
        }
        return isOut;
    }

    /** Lets as much flow out as fits on ways that go from rank to rank. */
    private void fill(IntArrayList starts) {
        Arrays.fill(tried, (byte) 0);
        for (int start : starts) {
            int length = 1;
            queue[0] = 2 * start;
            while (length > 0) {
                int state = queue[length - 1];
                if (isOut(state)) {
                    length = push(length);
                    continue;
                }
                int to = NONE;
                while (tried[state] <= SIDES.length && to == NONE) {
                    int beside = to(state, tried[state]);
                    if (beside != NONE && ranks[beside] == ranks[state] + 1 && room(state, tried[state]) > 0) {
                        to = beside;
                    } else {
                        tried[state]++;
                    }
                }
                if (to != NONE) {
                    queue[length++] = to;
                } else if (--length > 0) {
                    tried[queue[length - 1]]++;
                }
            }
        }
    }

    /**
     * Lets as much flow along the way in the queue as its narrowest place takes.
     *
     * @return how many of its states come before that place
     */
    private int push(int length) {
        int least = NEVER;
        int narrowest = 0;
        for (int at = 0; at < length - 1; at++) {
            int room = room(queue[at], tried[queue[at]]);
            if (room < least) {
                least = room;
                narrowest = at;
            }
        }
        for (int at = 0; at < length - 1; at++) {
            push(queue[at], tried[queue[at]], least);
        }
        return narrowest + 1;
    }

    private boolean isOut(int state) {
        int row = state / 2 % area.depth();
        return state % 2 == 1 && (state / 2 < area.depth() || state / 2 >= heights.length - area.depth() || row == 0 || row == area.depth() - 1);
    }

    /** Whether one can step to the column on a side. */
    private boolean leads(int index, int side) {
        int column = index / area.depth() + SIDES[side][0];
        int row = index % area.depth() + SIDES[side][1];
        if (column < 0 || row < 0 || column >= area.width() || row >= area.depth()) {
            return false;
        }
        int beside = index + offsets[side];
        return heights[beside] != LayoutTerrain.DRY && Math.abs(heights[beside] - heights[index]) <= 1;
    }

    /** The state one of the ways from a state leads to, or {@link #NONE}. */
    private int to(int state, int way) {
        if (way == 0) {
            return state ^ 1;
        }
        return (open[state / 2] >> way - 1 & 1) == 0 ? NONE : 2 * (state / 2 + offsets[way - 1]) + 1 - state % 2;
    }

    /** How much more can flow one of the ways from a state. */
    private int room(int state, int way) {
        int index = state / 2;
        if (way == 0) {
            return state % 2 == 1 ? through[index] : costs[index] == NEVER ? NEVER : costs[index] - through[index];
        }
        return state % 2 == 1 ? NEVER : across[opposite(way - 1)][index + offsets[way - 1]];
    }

    private void push(int state, int way, int amount) {
        int index = state / 2;
        if (way == 0) {
            through[index] += state % 2 == 0 ? amount : -amount;
        } else if (state % 2 == 1) {
            across[way - 1][index] += amount;
        } else {
            across[opposite(way - 1)][index + offsets[way - 1]] -= amount;
        }
    }

    private static int opposite(int side) {
        return side ^ 1;
    }
}
