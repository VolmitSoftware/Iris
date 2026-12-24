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

import art.arcane.iris.generation.procedural.BlockFace;
import art.arcane.iris.structure.layout.WallSteps.Stop;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class WallStepsTest {
    private static final int GATE = 8;
    private static final int LEAST = 3;
    private static final int DEEP = 6;
    private static final int CORNER = 20;
    /** How far beside a corner the wall may run where that spares it a step on either side. */
    private static final int NEARLY = 4;

    @Test
    public void everySideRunsAlongAnAxisAndNoneLeadsBack() {
        for (long seed = 0; seed < 400; seed++) {
            List<WallCorner> loop = loop(stops(seed));

            for (int index = 0; index < loop.size(); index++) {
                WallCorner from = loop.get(index);
                WallCorner to = loop.get((index + 1) % loop.size());
                WallCorner next = loop.get((index + 2) % loop.size());
                assertTrue(seed + " aslant from " + from + " to " + to, from.x() == to.x() != (from.z() == to.z()));
                assertTrue(seed + " straight on or back at " + to, from.x() == to.x() != (to.x() == next.x()));
            }
        }
    }

    @Test
    public void theWallLeadsPastEveryCornerAndStraightOutOfEveryGate() {
        for (long seed = 0; seed < 400; seed++) {
            List<Stop> stops = stops(seed);
            List<WallCorner> loop = loop(stops);

            for (Stop stop : stops) {
                assertTrue(seed + " misses " + stop, passesNear(loop, stop));
                for (int away = -GATE; stop.along() != null && away <= GATE; away++) {
                    assertTrue(seed + " turns in the gate " + stop, passes(loop, stop.x() + away * stop.along().stepX(), stop.z() + away * stop.along().stepZ()));
                }
            }
        }
    }

    @Test
    public void stepsAreDeepEnoughToShowAFaceOfMasonry() {
        int steps = 0;
        int shallow = 0;
        for (long seed = 0; seed < 400; seed++) {
            for (int blocks : lengths(loop(stops(seed)))) {
                steps++;
                shallow += blocks < LEAST ? 1 : 0;
            }
        }
        assertTrue(shallow + " of " + steps + " are shallow", steps > 4_000 && shallow == 0);
    }

    @Test
    public void aLongSlantHasSmallStepsOfOneSize() {
        for (int away = 30; away <= 60; away++) {
            List<Integer> lengths = lengths(loop(List.of(corner(0, 0), corner(away, away), corner(0, 2 * away), corner(-away, away))));
            int tips = 4;
            assertTrue(away + " has " + lengths, lengths.stream().allMatch(blocks -> blocks >= LEAST && blocks <= 2 * DEEP)
                    && lengths.stream().filter(blocks -> blocks > DEEP + 2).count() <= tips);
        }
    }

    @Test
    public void aShortSlantBecomesOneSquareCorner() {
        for (int cut = 2 * DEEP; cut <= 18; cut++) {
            List<Stop> stops = List.of(corner(cut, 0), corner(60, 0), corner(60, 60), corner(0, 60), corner(0, cut));

            assertEquals("cut by " + cut, 4, loop(stops).size());
        }
    }

    @Test
    public void theWallStepsAroundWhatItHadBetterKeepOff() {
        List<Stop> stops = List.of(corner(0, 0), corner(60, 24), corner(60, 90), corner(0, 90));
        LayoutBounds house = new LayoutBounds(26, 11, 34, 19);

        List<WallCorner> loop = WallSteps.through(stops, 1, DEEP, CORNER, (x, z) -> house.contains(x, z));

        for (int x = house.minX(); x <= house.maxX(); x++) {
            for (int z = house.minZ(); z <= house.maxZ(); z++) {
                assertFalse("the wall runs through " + x + "," + z, passes(loop, x, z));
            }
        }
    }

    @Test
    public void theSameStopsGiveTheSameWall() {
        assertEquals(loop(stops(5)), loop(stops(5)));
    }

    private static List<WallCorner> loop(List<Stop> stops) {
        return WallSteps.through(stops, 1, DEEP, CORNER, (x, z) -> false);
    }

    private static Stop corner(int x, int z) {
        return new Stop(x, z, 0, null);
    }

    private static List<Integer> lengths(List<WallCorner> loop) {
        List<Integer> lengths = new ArrayList<>();
        for (int index = 0; index < loop.size(); index++) {
            WallCorner from = loop.get(index);
            WallCorner to = loop.get((index + 1) % loop.size());
            lengths.add(Math.abs(to.x() - from.x()) + Math.abs(to.z() - from.z()));
        }
        return lengths;
    }

    private static boolean passes(List<WallCorner> loop, int x, int z) {
        for (int index = 0; index < loop.size(); index++) {
            WallCorner from = loop.get(index);
            WallCorner to = loop.get((index + 1) % loop.size());
            if (x >= Math.min(from.x(), to.x()) && x <= Math.max(from.x(), to.x()) && z >= Math.min(from.z(), to.z()) && z <= Math.max(from.z(), to.z())) {
                return true;
            }
        }
        return false;
    }

    private static boolean passesNear(List<WallCorner> loop, Stop stop) {
        for (int asideX = -NEARLY; asideX <= NEARLY; asideX++) {
            for (int asideZ = -NEARLY; asideZ <= NEARLY; asideZ++) {
                if (passes(loop, stop.x() + asideX, stop.z() + asideZ)) {
                    return true;
                }
            }
        }
        return false;
    }

    /** Corners around an uneven ring, with a gate in its north side. */
    private static List<Stop> stops(long seed) {
        Random random = new Random(seed);
        int corners = 5 + random.nextInt(6);
        List<Stop> stops = new ArrayList<>();
        stops.add(new Stop(0, -60, GATE, BlockFace.EAST));
        for (int corner = 1; corner < corners; corner++) {
            double angle = 2 * Math.PI * (corner + 0.3D * random.nextDouble()) / corners;
            double radius = 48 + random.nextInt(24);
            stops.add(corner((int) Math.round(Math.sin(angle) * radius), -(int) Math.round(Math.cos(angle) * radius)));
        }
        return stops;
    }
}
