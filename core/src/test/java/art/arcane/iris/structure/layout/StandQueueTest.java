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
import art.arcane.iris.structure.layout.CompoundYard.Stand;
import art.arcane.iris.structure.layout.CompoundYard.Taste;
import art.arcane.volmlib.util.math.RNG;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class StandQueueTest {
    private static final int SIDE = 12;

    @Test
    public void placesComeInTheOrderThatSortingAllTheirCostsGives() {
        for (long seed = 0; seed < 200; seed++) {
            RNG rng = new RNG(seed);
            // Few different costs, so that many places are as good as each other.
            double[] costs = new double[4 * SIDE * SIDE];
            double[] least = new double[costs.length];
            for (int index = 0; index < costs.length; index++) {
                costs[index] = rng.nextInt(9) == 0 ? Double.MAX_VALUE : rng.nextInt(12);
                least[index] = costs[index] == Double.MAX_VALUE ? rng.nextInt(12) : costs[index] - rng.nextInt(3);
            }
            int[] worked = {0};
            StandQueue queue = new StandQueue(new Taste() {
                @Override
                public double cost(Stand stand) {
                    worked[0]++;
                    return costs[index(stand.front(), stand.x(), stand.z())];
                }

                @Override
                public Least least(Stand stand) {
                    return (x, z) -> least[index(stand.front(), x, z)];
                }
            });
            List<Integer> added = new ArrayList<>();
            for (int turn = 0; turn < 4; turn++) {
                BlockFace front = BlockFace.SOUTH.turned(turn);
                queue.turn(new Stand(null, new LayoutBounds(0, 0, 0, 0), 0, 0, front, 0));
                for (int place = 0; place < SIDE * SIDE; place++) {
                    if (rng.nextInt(4) != 0) {
                        queue.add(place / SIDE, place % SIDE);
                        added.add(index(front, place / SIDE, place % SIDE));
                    }
                }
            }
            List<Integer> sorted = added.stream().filter(index -> costs[index] < Double.MAX_VALUE).sorted(Comparator.comparingDouble(index -> costs[index])).toList();

            Stand first = queue.next();
            assertEquals((int) sorted.getFirst(), index(first.front(), first.x(), first.z()));
            assertTrue("worked out " + worked[0], worked[0] < added.size() / 2);
            for (int index : sorted.subList(1, sorted.size())) {
                Stand stand = queue.next();
                assertEquals("seed " + seed, index, index(stand.front(), stand.x(), stand.z()));
            }
            assertNull(queue.next());
        }
    }

    private static int index(BlockFace front, int x, int z) {
        int turn = 0;
        while (BlockFace.SOUTH.turned(turn) != front) {
            turn++;
        }
        return (turn * SIDE + x) * SIDE + z;
    }
}
