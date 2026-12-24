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

import art.arcane.iris.generation.procedural.ProceduralInputs;
import art.arcane.volmlib.util.math.RNG;
import org.junit.Test;

import java.util.Arrays;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class TownRoadsTest {
    private static final int SEEDS = 24;
    private static final double RADIUS = 60;

    @Test
    public void mainRoadsEndOnDryGentleGround() {
        for (long seed = 0; seed < SEEDS; seed++) {
            for (SampleLand land : List.of(SampleLand.hills(seed), SampleLand.river(130, 138), SampleLand.slope(0.3), new SampleLand((x, z) -> x > 125 ? 40 : 70, 66))) {
                List<TownRoad> roads = roads(land, seed).roads();

                assertTrue(land + " " + seed, roads.stream().anyMatch(TownRoad::leaves));
                for (TownRoad road : roads.stream().filter(TownRoad::leaves).toList()) {
                    int last = road.length() - 1;
                    int x = (int) Math.round(road.x(last));
                    int z = (int) Math.round(road.z(last));
                    assertFalse("ends in water at " + x + "," + z, land.isWater(x, z));
                    assertTrue("ends at a cliff at " + x + "," + z, land.slope(x, z, 3) < 1.2);
                }
            }
        }
    }

    @Test
    public void roadsClimbOneBlockAtATimeAndStayNearTheLand() {
        for (long seed = 0; seed < SEEDS; seed++) {
            for (SampleLand land : List.of(SampleLand.hills(seed), SampleLand.slope(0.4), SampleLand.river(130, 138))) {
                for (TownRoad road : roads(land, seed).roads()) {
                    for (int sample = 1; sample < road.length(); sample++) {
                        assertTrue(Math.abs(road.height(sample) - road.height(sample - 1)) <= 1);
                    }
                }
            }
        }
    }

    @Test
    public void roadsBendWithTheLand() {
        SampleLand ridge = new SampleLand((x, z) -> 70 + (int) Math.max(0, 24 - 1.2 * Math.abs(x - 130)) * (Math.abs(z + 60) < 30 ? 1 : 0), SampleLand.DRY_LEVEL);
        int over = 0;
        for (long seed = 0; seed < SEEDS; seed++) {
            for (TownRoad road : roads(ridge, seed).roads()) {
                for (int sample = 0; sample < road.length(); sample++) {
                    over += ridge.ground((int) Math.round(road.x(sample)), (int) Math.round(road.z(sample))) > 85 ? 1 : 0;
                }
            }
        }
        assertEquals("samples on top of the ridge", 0, over);
    }

    /** So that the houses, which all stand square to the blocks, stand square to the road as well. */
    @Test
    public void roadsRunAlongTheBlocksAndBendInBetween() {
        for (SampleLand land : List.of(SampleLand.flat(), SampleLand.slope(0.2), SampleLand.hills(3), SampleLand.river(130, 138))) {
            int along = 0;
            int bent = 0;
            int leaving = 0;
            int samples = 0;
            for (long seed = 0; seed < SEEDS; seed++) {
                for (TownRoad road : roads(land, seed).roads()) {
                    for (int sample = 0; sample < road.length(); sample++) {
                        samples++;
                        along += road.runsAlong(sample) ? 1 : 0;
                    }
                    leaving += road.leaves() ? 1 : 0;
                    bent += road.leaves() && strays(road) >= 4 ? 1 : 0;
                }
            }
            assertTrue("along the blocks " + along + " of " + samples, along > samples * 0.7);
            assertTrue("bent " + bent + " of " + leaving, bent > leaving / 3);
        }
    }

    /** How far a road gets from the straight line between its ends. */
    private static double strays(TownRoad road) {
        int last = road.length() - 1;
        double alongX = road.x(last) - road.x(0);
        double alongZ = road.z(last) - road.z(0);
        double furthest = 0;
        for (int sample = 0; sample <= last; sample++) {
            double across = (road.x(sample) - road.x(0)) * alongZ - (road.z(sample) - road.z(0)) * alongX;
            furthest = Math.max(furthest, Math.abs(across) / Math.hypot(alongX, alongZ));
        }
        return furthest;
    }

    @Test
    public void lanesJoinTheRoadTheyBranchOff() {
        int lanes = 0;
        for (long seed = 0; seed < SEEDS; seed++) {
            List<TownRoad> roads = roads(SampleLand.hills(seed), seed).roads();
            for (TownRoad lane : roads) {
                if (lane.leaves()) {
                    continue;
                }
                lanes++;
                assertTrue(roads.stream().filter(road -> road != lane).anyMatch(road -> {
                    for (int sample = 0; sample < road.length(); sample++) {
                        if (Math.hypot(road.x(sample) - lane.x(0), road.z(sample) - lane.z(0)) < 1 && road.height(sample) == lane.height(0)) {
                            return true;
                        }
                    }
                    return false;
                }));
            }
        }
        assertTrue("lanes " + lanes, lanes > SEEDS);
    }

    @Test
    public void aRoadOutOfTheTownGetsNarrowerUntilItIsGone() {
        double[] paved = new double[4];
        int lasts = 45;
        for (long seed = 0; seed < SEEDS; seed++) {
            LayoutContext context = TownPlannerTest.context(SampleLand.flat(), seed, ProceduralInputs.NONE);
            IrisTownLayout town = TownPlannerTest.town();
            town.getRoad().setWidth(3);
            TownRoads roads = roads(town, context, SampleLand.flat(), seed);
            roads.roads().stream().filter(TownRoad::leaves).forEach(road -> road.lead(lasts));
            roads.trim();
            LayoutDraft draft = new LayoutDraft(context);
            roads.pave(draft);
            for (TownRoad road : roads.roads()) {
                int faded = road.end() - lasts;
                for (int sample = lasts + 1; road.leaves() && faded > 8 && sample <= road.end(); sample++) {
                    int columns = 0;
                    int x = (int) Math.round(road.x(sample));
                    int z = (int) Math.round(road.z(sample));
                    boolean eastward = Math.abs(road.x(sample) - road.x(sample - 1)) > Math.abs(road.z(sample) - road.z(sample - 1));
                    for (int beside = -4; beside <= 4; beside++) {
                        GroundColumn column = draft.column(eastward ? x : x + beside, eastward ? z + beside : z);
                        columns += column != null && column.surface().top() != null ? 1 : 0;
                    }
                    paved[(sample - lasts - 1) * paved.length / faded] += columns * (double) paved.length / faded;
                }
            }
        }
        String quarters = Arrays.toString(paved);
        assertTrue(quarters, paved[1] < paved[0] && paved[2] < 0.55 * paved[0] && paved[3] < 0.25 * paved[0] && paved[3] > 0);
    }

    /** A few planks along the edge of a pool are no bridge, and there is a stream east of the square. */
    @Test
    public void onlyARoadThatCrossesWaterIsABridge() {
        SampleLand land = new SampleLand((x, z) -> x > 150 && x < 156 || Math.hypot(Math.floorMod(x, 34) - 17, Math.floorMod(z, 34) - 17) < 5 ? 66 : 70, 69);
        int banks = 0;
        int decks = 0;
        for (long seed = 0; seed < SEEDS; seed++) {
            LayoutContext context = TownPlannerTest.context(land, seed, ProceduralInputs.NONE);
            TownRoads roads = roads(TownPlannerTest.town(), context, land, seed);
            roads.roads().forEach(road -> road.lead(road.length() - 1));
            roads.trim();
            LayoutDraft draft = new LayoutDraft(context);
            roads.pave(draft);
            for (int x = context.reach().minX(); x <= context.reach().maxX(); x++) {
                for (int z = context.reach().minZ(); z <= context.reach().maxZ(); z++) {
                    if (draft.column(x, z) == null || !land.isWater(x, z)) {
                        continue;
                    }
                    if (!draft.isDeck(x, z)) {
                        banks++;
                        continue;
                    }
                    decks++;
                    TownRoad over = null;
                    int nearest = 0;
                    double away = Double.MAX_VALUE;
                    for (TownRoad road : roads.roads()) {
                        for (int sample = 0; sample <= road.end(); sample++) {
                            double distance = Math.hypot(road.x(sample) - x, road.z(sample) - z);
                            if (distance < away) {
                                over = road;
                                nearest = sample;
                                away = distance;
                            }
                        }
                    }
                    GroundColumn middle = draft.column((int) Math.round(over.x(nearest)), (int) Math.round(over.z(nearest)));
                    assertTrue("planks only beside the road at " + x + "," + z, middle.surface().top() == over.settings().getBridge());
                }
            }
        }
        assertTrue(banks + " columns filled, " + decks + " bridged", banks > 0 && decks > 0);
    }

    private static TownRoads roads(SampleLand land, long seed) {
        return roads(TownPlannerTest.town(), TownPlannerTest.context(land, seed, ProceduralInputs.NONE), land, seed);
    }

    private static TownRoads roads(IrisTownLayout town, LayoutContext context, SampleLand land, long seed) {
        TownSquare square = new TownSquare(100, -60, 9, land.ground(100, -60), 0);
        TownRoads roads = new TownRoads(town, context, new TownLand(context, 4), new TownMap(context.reach()), square);
        roads.leave(4, RADIUS, 0, new RNG(seed));
        roads.branch(RADIUS, 900, 26, new RNG(seed + 1));
        return roads;
    }
}
