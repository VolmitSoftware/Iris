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

import java.util.Arrays;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

/** Maps have one letter per column: S for the inside, a dot for land, a tilde for water, X for land nothing can be built on, H for land two blocks higher. */
public class WallGapsTest {
    private static final int[][] SIDES = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};

    @Test
    public void aTownWithoutAWayOutNeedsNothing() {
        assertEquals(List.of(), cut(
                "........",
                ".~~~~~..",
                ".~SS.~..",
                ".~~~~~..",
                "........"));
    }

    @Test
    public void theNarrowestPlaceIsBlocked() {
        assertEquals(List.of("4,2"), cut(
                "~~~~~~~~~",
                "~SS..~...",
                "~SS......",
                "~SS..~...",
                "~~~~~~~~~"));
    }

    @Test
    public void aStepOfTwoBlocksKeepsPeopleInLikeWater() {
        assertEquals(List.of("3,1"), cut(
                "HHHHHHH",
                "HSS....",
                "HSSHHHH",
                "HHHHHHH"));
    }

    @Test
    public void landNothingCanBeBuiltOnIsBlockedBeyondIt() {
        assertEquals(List.of("5,1", "5,2", "5,3"), cut(
                "~~~~~~~",
                "~SSXX..",
                "~SSXX..",
                "~SSXX..",
                "~~~~~~~"));
    }

    @Test
    public void nothingClosesATownThatCanNotBeBuiltOn() {
        assertNull(gaps("~~~~~~", "~SSXXX", "~~~~~~").cut());
    }

    @Test
    public void randomLandIsCutWhereASearchForOneWayAtATimeCutsIt() {
        for (int seed = 0; seed < 400; seed++) {
            RNG rng = new RNG(seed);
            int width = 3 + rng.nextInt(12);
            int depth = 3 + rng.nextInt(12);
            int[] heights = new int[width * depth];
            int[] costs = new int[heights.length];
            boolean[] starts = new boolean[heights.length];
            for (int index = 0; index < heights.length; index++) {
                heights[index] = rng.nextInt(6) == 0 ? LayoutTerrain.DRY : 70 + rng.nextInt(5) / 2;
                costs[index] = rng.nextInt(8) == 0 ? WallGaps.NEVER : 1 + rng.nextInt(9);
                starts[index] = rng.nextInt(12) == 0;
            }
            WallGaps gaps = new WallGaps(new WallGaps.Land() {
                @Override
                public int height(int x, int z) {
                    return heights[x * depth + z];
                }

                @Override
                public int cost(int x, int z) {
                    return costs[x * depth + z];
                }

                @Override
                public boolean isStart(int x, int z) {
                    return starts[x * depth + z];
                }
            }, new LayoutBounds(0, 0, width - 1, depth - 1));
            assertEquals("seed " + seed, oneWayAtATime(heights, costs, starts, width, depth), gaps.cut());
        }
    }

    /** Every column is a pair of states, entered and left; the last state stands for the land outside. */
    private static IntArrayList oneWayAtATime(int[] heights, int[] costs, boolean[] starts, int width, int depth) {
        int outside = 2 * heights.length;
        int[][] room = new int[outside + 1][outside + 1];
        IntArrayList from = new IntArrayList();
        for (int index = 0; index < heights.length; index++) {
            if (heights[index] == LayoutTerrain.DRY) {
                continue;
            }
            if (starts[index]) {
                from.add(2 * index);
            }
            int x = index / depth;
            int z = index % depth;
            room[2 * index][2 * index + 1] = costs[index];
            room[2 * index + 1][outside] = x == 0 || z == 0 || x == width - 1 || z == depth - 1 ? WallGaps.NEVER : 0;
            for (int[] side : SIDES) {
                int beside = (x + side[0]) * depth + z + side[1];
                if (new LayoutBounds(0, 0, width - 1, depth - 1).contains(x + side[0], z + side[1]) && heights[beside] != LayoutTerrain.DRY
                        && Math.abs(heights[beside] - heights[index]) <= 1) {
                    room[2 * index + 1][2 * beside] = WallGaps.NEVER;
                }
            }
        }
        while (true) {
            int[] before = new int[outside + 1];
            Arrays.fill(before, -1);
            IntArrayList open = new IntArrayList(from);
            from.forEach((int state) -> before[state] = state);
            for (int next = 0; next < open.size(); next++) {
                for (int to = 0; to <= outside; to++) {
                    if (before[to] < 0 && room[open.getInt(next)][to] > 0) {
                        before[to] = open.getInt(next);
                        open.add(to);
                    }
                }
            }
            if (before[outside] < 0) {
                IntArrayList cut = new IntArrayList();
                for (int index = 0; index < heights.length; index++) {
                    if (before[2 * index] >= 0 && before[2 * index + 1] < 0) {
                        cut.add(index);
                    }
                }
                return cut;
            }
            int least = Integer.MAX_VALUE;
            for (int state = outside; before[state] != state; state = before[state]) {
                least = Math.min(least, room[before[state]][state]);
            }
            if (least >= WallGaps.NEVER / 2) {
                return null;
            }
            for (int state = outside; before[state] != state; state = before[state]) {
                room[before[state]][state] -= least;
                room[state][before[state]] += least;
            }
        }
    }

    private static List<String> cut(String... map) {
        WallGaps gaps = gaps(map);
        IntArrayList cut = gaps.cut();
        return cut.intStream().mapToObj(index -> gaps.columnX(index) + "," + gaps.columnZ(index)).sorted().toList();
    }

    private static WallGaps gaps(String... map) {
        return new WallGaps(new WallGaps.Land() {
            @Override
            public int height(int x, int z) {
                return map[z].charAt(x) == '~' ? LayoutTerrain.DRY : map[z].charAt(x) == 'H' ? 72 : 70;
            }

            @Override
            public int cost(int x, int z) {
                return map[z].charAt(x) == 'X' || map[z].charAt(x) == 'S' ? WallGaps.NEVER : 1;
            }

            @Override
            public boolean isStart(int x, int z) {
                return map[z].charAt(x) == 'S';
            }
        }, new LayoutBounds(0, 0, map[0].length() - 1, map.length - 1));
    }
}
