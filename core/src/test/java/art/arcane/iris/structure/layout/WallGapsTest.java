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
import org.junit.Test;

import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

/** Maps have one letter per column: S for the inside, a dot for land, a tilde for water, X for land nothing can be built on, H for land two blocks higher. */
public class WallGapsTest {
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
