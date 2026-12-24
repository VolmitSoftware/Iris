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
package art.arcane.iris.generation.procedural.built;

import art.arcane.iris.generation.procedural.BlockFace;
import art.arcane.iris.generation.procedural.part.ProceduralCondition;
import org.junit.Test;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/** Draws the roofs that run around the walls of a house between two floors. */
public class RoofSkirtTest {
    private static final int EAVES = 6;
    private static final int[][] SIDES = {{1, 0, 0}, {-1, 0, 0}, {0, 0, 1}, {0, 0, -1}, {0, 1, 0}, {0, -1, 0}};

    @Test
    public void itClosesTheRingAroundEveryPlanAndHoldsOnToTheWalls() {
        for (Plan plan : Plan.values()) {
            for (int reach = 1; reach <= 3; reach++) {
                for (int sweep = 0; sweep <= 4; sweep++) {
                    for (int quarters = 0; quarters < 4; quarters++) {
                        String name = plan + " reach " + reach + " sweep " + sweep + " turned " + quarters;
                        BuildBox plot = plan.box.turned(quarters).grown(reach);
                        Memory site = new Memory();
                        int top = RoofSkirt.draw(new Mason(site.turned(quarters)), plan.box.grown(reach), plan::covers, plan.box, EAVES, reach, look(sweep, false), (x, y, z) -> false);

                        assertTrue(name + " leaves its box", site.blocks.keySet().stream().allMatch(spot -> plot.contains(spot.x, plot.minY(), spot.z)
                                && spot.y >= EAVES && spot.y <= top));
                        assertTrue(name + " rises to " + top, top <= EAVES + reach + sweep);
                        assertEquals(name + " has gaps", plan.ring(reach), site.columns(-quarters));
                        assertTrue(name + " is loose", site.isHeldBy(plan, quarters));
                    }
                }
            }
        }
    }

    @Test
    public void itsCornersCurlUp() {
        for (int sweep = 1; sweep <= 3; sweep++) {
            Memory site = new Memory();
            BuildBox box = Plan.SQUARE.box;
            RoofSkirt.draw(new Mason(site), box.grown(3), Plan.SQUARE::covers, box, EAVES, 3, look(sweep, false), (x, y, z) -> false);

            assertEquals(EAVES, site.top(0, box.minZ() - 3));
            assertEquals(sweep, site.top(box.minX() - 3, box.minZ() - 3) - EAVES, 1);
            for (int x = box.minX() - 3; x < 0; x++) {
                assertTrue("sweep " + sweep + " jumps at " + x, Math.abs(site.top(x, box.minZ() - 3) - site.top(x + 1, box.minZ() - 3)) <= 1);
            }
        }
    }

    @Test
    public void aLanternHangsUnderEveryCorner() {
        for (int reach = 1; reach <= 3; reach++) {
            for (int sweep = 0; sweep <= 4; sweep++) {
                Memory site = new Memory();
                RoofSkirt.draw(new Mason(site), Plan.SQUARE.box.grown(reach), Plan.SQUARE::covers, Plan.SQUARE.box, EAVES, reach, look(sweep, true), (x, y, z) -> false);

                List<Spot> lights = site.blocks.entrySet().stream().filter(block -> block.getValue().role().equals("light")).map(Map.Entry::getKey).toList();
                assertEquals(4, lights.size());
                for (Spot light : lights) {
                    assertEquals(BlockForm.FULL, site.blocks.get(new Spot(light.x, light.y + 1, light.z)).shape().form());
                }
            }
        }
    }

    @Test
    public void whatStandsInItsWayStays() {
        Memory site = new Memory();
        RoofSkirt.draw(new Mason(site), Plan.SQUARE.box.grown(2), Plan.SQUARE::covers, Plan.SQUARE.box, EAVES, 2, look(2, true), (x, y, z) -> z > 0);

        assertTrue(site.blocks.keySet().stream().allMatch(spot -> spot.z <= 0));
    }

    private static RoofStyle look(int sweep, boolean lanterns) {
        return new RoofStyle(RoofShape.HIP, RoofRidge.LONG, 1, 2, 0, 0, false, new RoofCurves(0, 0, 0, false, 0, sweep, 0, 0, 0),
                new RoofOrnaments(RoofOrnaments.UNSET, false, lanterns, 0, 0, 0, 0), false);
    }

    private enum Plan {
        SQUARE(BuildBox.standing(11, 12, 11)), LONG(BuildBox.standing(9, 12, 17)), CORNERED(BuildBox.standing(15, 12, 13)), ROUND(BuildBox.standing(13, 12, 13));

        private final BuildBox box;

        Plan(BuildBox box) {
            this.box = box;
        }

        private boolean covers(int x, int z) {
            boolean within = box.contains(x, 0, z);
            return switch (this) {
                case SQUARE, LONG -> within;
                case CORNERED -> within && (x < 1 || z < 1);
                case ROUND -> within && x * x + z * z <= 42;
            };
        }

        private Set<List<Integer>> ring(int reach) {
            Set<List<Integer>> ring = new HashSet<>();
            BuildBox around = box.grown(reach);
            for (int x = around.minX(); x <= around.maxX(); x++) {
                for (int z = around.minZ(); z <= around.maxZ(); z++) {
                    if (!covers(x, z) && isBeside(x, z, reach)) {
                        ring.add(List.of(x, z));
                    }
                }
            }
            return ring;
        }

        private boolean isBeside(int x, int z, int reach) {
            for (int wallX = x - reach; wallX <= x + reach; wallX++) {
                for (int wallZ = z - reach; wallZ <= z + reach; wallZ++) {
                    if (covers(wallX, wallZ)) {
                        return true;
                    }
                }
            }
            return false;
        }
    }

    private record Spot(int x, int y, int z) {
    }

    /** Keeps what is drawn on it. */
    private static final class Memory implements BuildSite {
        private final Map<Spot, BuildBlock> blocks = new HashMap<>();

        private Set<List<Integer>> columns(int quarters) {
            Set<List<Integer>> columns = new HashSet<>();
            for (Spot spot : blocks.keySet()) {
                BuildBox turned = new BuildBox(spot.x, 0, spot.z, spot.x, 0, spot.z).turned(quarters);
                columns.add(List.of(turned.minX(), turned.minZ()));
            }
            return columns;
        }

        private int top(int x, int z) {
            return blocks.keySet().stream().filter(spot -> spot.x == x && spot.z == z).mapToInt(Spot::y).max().orElseThrow();
        }

        /** Whether every block is reached from the walls over the sides of blocks. */
        private boolean isHeldBy(Plan plan, int quarters) {
            Deque<Spot> open = new ArrayDeque<>();
            Set<Spot> held = new HashSet<>();
            for (Spot spot : blocks.keySet()) {
                BuildBox at = new BuildBox(spot.x, 0, spot.z, spot.x, 0, spot.z).turned(-quarters);
                if (plan.covers(at.minX() - 1, at.minZ()) || plan.covers(at.minX() + 1, at.minZ()) || plan.covers(at.minX(), at.minZ() - 1) || plan.covers(at.minX(), at.minZ() + 1)) {
                    open.add(spot);
                    held.add(spot);
                }
            }
            while (!open.isEmpty()) {
                Spot spot = open.remove();
                for (int[] side : SIDES) {
                    Spot next = new Spot(spot.x + side[0], spot.y + side[1], spot.z + side[2]);
                    if (blocks.containsKey(next) && held.add(next)) {
                        open.add(next);
                    }
                }
            }
            return held.size() == blocks.size();
        }

        @Override
        public boolean has(int x, int y, int z) {
            return blocks.containsKey(new Spot(x, y, z));
        }

        @Override
        public boolean isUncut(int x, int y, int z) {
            BuildBlock block = blocks.get(new Spot(x, y, z));
            return block != null && block.shape().form() == BlockForm.FULL;
        }

        @Override
        public boolean put(int x, int y, int z, BuildBlock block) {
            blocks.put(new Spot(x, y, z), block);
            return true;
        }

        @Override
        public void remove(int x, int y, int z) {
            clear(x, y, z);
        }

        @Override
        public void clear(int x, int y, int z) {
            blocks.remove(new Spot(x, y, z));
        }

        @Override
        public void spare(int x, int y, int z) {
        }

        @Override
        public void corners(List<int[]> tops) {
        }

        @Override
        public void anchor(String name, int x, int y, int z, BlockFace facing) {
        }

        @Override
        public boolean holds(ProceduralCondition condition) {
            return false;
        }

        @Override
        public BuildBox parent() {
            return null;
        }
    }
}
