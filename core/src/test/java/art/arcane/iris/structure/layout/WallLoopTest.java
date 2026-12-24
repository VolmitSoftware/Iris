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

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class WallLoopTest {
    private static final WallLoop.Ground OPEN = (x, z) -> false;

    @Test
    public void everySideRunsAlongAnAxisOrEvenlyAcross() {
        for (long seed = 0; seed < 200; seed++) {
            for (List<WallCorner> loop : List.of(uneven(seed), uneven(seed).reversed())) {
                List<WallCorner> straightened = WallLoop.straightened(loop, OPEN);

                assertStraight(seed + " " + loop, straightened);
                assertEquals(straightened, WallLoop.straightened(straightened, OPEN));
            }
        }
    }

    @Test
    public void aRoundLoopBecomesAnOctagon() {
        for (int corners = 8; corners <= 16; corners += 4) {
            for (int radius = 2 * corners; radius < 60; radius += 5) {
                List<WallCorner> loop = around(corners, radius);

                List<WallCorner> straightened = WallLoop.straightened(loop, OPEN);

                assertTrue(corners + " corners at " + radius + ": " + straightened, straightened.size() == 8);
            }
        }
    }

    @Test
    public void aBentSideKeepsWhatItHeldInside() {
        for (long seed = 0; seed < 100; seed++) {
            List<WallCorner> loop = uneven(seed);
            WallLine before = new WallLine(loop);
            WallLine after = new WallLine(WallLoop.straightened(loop, OPEN));
            int lost = 0;
            int held = 0;
            for (int x = -80; x <= 80; x += 2) {
                for (int z = -80; z <= 80; z += 2) {
                    held += before.contains(x, z) ? 1 : 0;
                    lost += before.contains(x, z) && !after.contains(x, z) ? 1 : 0;
                }
            }
            assertTrue(seed + " lost " + lost + " of " + held, lost <= held / 50);
        }
    }

    @Test
    public void aSideBendsAwayFromBarredGround() {
        List<WallCorner> loop = List.of(new WallCorner(0, 0), new WallCorner(40, 0), new WallCorner(40, 40), new WallCorner(-16, 40));
        assertTrue(WallLoop.straightened(loop, OPEN).contains(new WallCorner(-16, 16)));

        List<WallCorner> dry = WallLoop.straightened(loop, (x, z) -> x < -12 && z < 30);

        assertStraight("dry", dry);
        assertTrue(dry.toString(), dry.contains(new WallCorner(0, 24)));
    }

    private static void assertStraight(String name, List<WallCorner> loop) {
        for (int index = 0; index < loop.size(); index++) {
            WallCorner from = loop.get(index);
            WallCorner to = loop.get((index + 1) % loop.size());
            int alongX = Math.abs(to.x() - from.x());
            int alongZ = Math.abs(to.z() - from.z());
            assertTrue(name + " from " + from + " to " + to, alongX == 0 || alongZ == 0 || alongX == alongZ);
        }
    }

    private static List<WallCorner> around(int corners, int radius) {
        List<WallCorner> loop = new ArrayList<>();
        for (int corner = 0; corner < corners; corner++) {
            double angle = 2 * Math.PI * (corner + 0.5D) / corners;
            loop.add(new WallCorner((int) Math.round(Math.sin(angle) * radius), -(int) Math.round(Math.cos(angle) * radius)));
        }
        return loop;
    }

    private static List<WallCorner> uneven(long seed) {
        Random random = new Random(seed);
        int corners = 5 + random.nextInt(8);
        List<WallCorner> loop = new ArrayList<>();
        for (int corner = 0; corner < corners; corner++) {
            double angle = 2 * Math.PI * (corner + 0.6D * random.nextDouble()) / corners;
            double away = 30 + 25 * random.nextDouble();
            loop.add(new WallCorner((int) Math.round(Math.sin(angle) * away), -(int) Math.round(Math.cos(angle) * away)));
        }
        return loop;
    }
}
