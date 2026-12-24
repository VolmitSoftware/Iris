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

import it.unimi.dsi.fastutil.longs.LongHeapPriorityQueue;

import java.util.Arrays;

/**
 * Finds the cheapest loop around a part of a grid, whose cells are numbered column by column.
 *
 * @param prices what a step through each cell costs
 * @param core   the cells the loop has to go around, which hang together
 */
record LoopSearch(int width, int depth, float[] prices, boolean[] core) {
    private static final int[][] MOVES = {{-1, 0}, {-1, -1}, {0, -1}, {1, -1}, {1, 0}, {1, 1}, {0, 1}, {-1, 1}};
    private static final float DIAGONAL = (float) Math.sqrt(2);
    /** How many cells the places are apart that the loop may start from. */
    private static final int STARTS_APART = 2;

    /**
     * @param middle a cell of the core
     * @return the cells of the loop in order, none when the core reaches the edge of the grid
     */
    int[] around(int middle) {
        int row = middle % depth;
        int first = 0;
        while (!core[first * depth + row] && !core[first * depth + row + 1]) {
            first++;
        }
        int[] best = {};
        float least = Float.MAX_VALUE;
        for (int column = first - 1; column >= 0; column -= STARTS_APART) {
            float[] costs = new float[core.length];
            int[] before = new int[core.length];
            int end = search(column * depth + row, middle, least, costs, before);
            if (end >= 0) {
                least = costs[end] + cost(end, column * depth + row);
                best = way(end, before);
            }
        }
        return best;
    }

    /** Goes around from a cell of the middle row until it is back beside it in the next row; -1 when every way costs at least {@code most}. */
    private int search(int start, int middle, float most, float[] costs, int[] before) {
        Arrays.fill(costs, Float.MAX_VALUE);
        costs[start] = 0;
        before[start] = -1;
        LongHeapPriorityQueue open = new LongHeapPriorityQueue();
        open.enqueue(start);
        int end = -1;
        while (!open.isEmpty()) {
            long step = open.dequeueLong();
            float passed = Float.intBitsToFloat((int) (step >> 32));
            int cell = (int) step;
            if (passed >= most) {
                break;
            }
            if (passed > costs[cell]) {
                continue;
            }
            if (cell % depth == start % depth + 1 && Math.abs(cell / depth - start / depth) <= 1 && passed + cost(cell, start) < most) {
                most = passed + cost(cell, start);
                end = cell;
            }
            for (int[] move : MOVES) {
                int column = cell / depth + move[0];
                int row = cell % depth + move[1];
                int next = column * depth + row;
                if (column < 0 || row < 0 || column >= width || row >= depth || core[next] || isCut(cell, next, middle)) {
                    continue;
                }
                float cost = passed + cost(cell, next);
                if (cost < costs[next] && cost < most) {
                    costs[next] = cost;
                    before[next] = cell;
                    open.enqueue((long) Float.floatToIntBits(cost) << 32 | next);
                }
            }
        }
        return end;
    }

    /** Whether a step leads across the line from the middle to the edge that a loop has to be closed over. */
    private boolean isCut(int from, int to, int middle) {
        int row = middle % depth;
        return from / depth < middle / depth && (from % depth == row && to % depth == row + 1 || from % depth == row + 1 && to % depth == row);
    }

    private float cost(int from, int to) {
        return (prices[from] + prices[to]) / 2 * (from / depth == to / depth || from % depth == to % depth ? 1 : DIAGONAL);
    }

    private static int[] way(int end, int[] before) {
        int length = 0;
        for (int cell = end; cell >= 0; cell = before[cell]) {
            length++;
        }
        int[] way = new int[length];
        for (int cell = end; cell >= 0; cell = before[cell]) {
            way[--length] = cell;
        }
        return way;
    }
}
