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

import art.arcane.volmlib.util.math.RNG;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class YardWaysTest {
    private static final int[][] SIDES = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};

    /** Every plot is walked around as if the whole yard had been walked anew with it built. */
    @Test
    public void aPlotLeavesTheWaysThatAWalkThroughTheWholeYardFinds() {
        int left = 0;
        int cut = 0;
        for (int seed = 0; seed < 300; seed++) {
            RNG rng = new RNG(seed);
            LayoutBounds area = new LayoutBounds(-7, 4, 8 + rng.nextInt(20), 19 + rng.nextInt(20));
            int columns = area.width() * area.depth();
            boolean[] open = new boolean[columns];
            boolean[] passage = new boolean[columns];
            int blocked = 6 + rng.nextInt(30);
            for (int index = 0; index < columns; index++) {
                open[index] = rng.nextInt(blocked) != 0;
                passage[index] = rng.nextInt(20) == 0;
            }
            int entrance = rng.nextInt(columns);
            YardWays ways = new YardWays(area, open, passage, entrance);
            IntArrayList doors = new IntArrayList();
            boolean[] walked = walked(area, open, passage, entrance);
            for (int tries = 0; tries < 40 && doors.size() < 3; tries++) {
                int door = rng.nextInt(columns);
                if (isReached(area, walked, door)) {
                    doors.add(door);
                }
            }
            assertTrue(ways.reachesAll(doors));
            for (int plots = 0; plots < 60; plots++) {
                int x = area.minX() + rng.nextInt(area.width() - 5);
                int z = area.minZ() + rng.nextInt(area.depth() - 5);
                LayoutBounds plot = new LayoutBounds(x, z, x + rng.nextInt(6), z + rng.nextInt(6));
                int door = rng.nextInt(columns);
                boolean[] built = open.clone();
                for (int column = 0; column < columns; column++) {
                    built[column] &= !plot.contains(area.minX() + column / area.depth(), area.minZ() + column % area.depth());
                }
                boolean[] around = walked(area, built, passage, entrance);
                boolean leaves = isReached(area, around, door) && doors.intStream().allMatch(other -> isReached(area, around, other));
                assertEquals("seed " + seed + " plot " + plot, leaves, ways.leavesAll(plot, door, doors));
                left += leaves ? 1 : 0;
                cut += isReached(area, walked, door) && !leaves ? 1 : 0;
            }
        }
        assertTrue(left > 1_000);
        assertTrue(cut > 1_000);
    }

    private static boolean[] walked(LayoutBounds area, boolean[] open, boolean[] passage, int entrance) {
        boolean[] walked = new boolean[open.length];
        IntArrayList next = new IntArrayList();
        walked[entrance] = true;
        next.add(entrance);
        while (!next.isEmpty()) {
            int at = next.removeInt(next.size() - 1);
            for (int[] side : SIDES) {
                int column = at / area.depth() + side[0];
                int row = at % area.depth() + side[1];
                int index = column * area.depth() + row;
                if (isOpen(area, open, column, row) && !walked[index] && (passage[index]
                        || isOpen(area, open, column + 1, row) && isOpen(area, open, column, row + 1) && isOpen(area, open, column + 1, row + 1))) {
                    walked[index] = true;
                    next.add(index);
                }
            }
        }
        return walked;
    }

    private static boolean isOpen(LayoutBounds area, boolean[] open, int column, int row) {
        return column >= 0 && row >= 0 && column < area.width() && row < area.depth() && open[column * area.depth() + row];
    }

    private static boolean isReached(LayoutBounds area, boolean[] walked, int door) {
        for (int beside = 0; beside < 4; beside++) {
            int column = door / area.depth() - (beside & 1);
            int row = door % area.depth() - (beside >> 1);
            if (column >= 0 && row >= 0 && walked[column * area.depth() + row]) {
                return true;
            }
        }
        return false;
    }
}
