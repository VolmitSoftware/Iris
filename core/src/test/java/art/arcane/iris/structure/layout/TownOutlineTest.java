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
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

public class TownOutlineTest {
    private static final int MARGIN = 6;
    private static final int DROP = 10;
    private static final int BAY = 3 * new IrisWallTowers().getSpacing();
    /** How far the line may run in on the way past uneven ground, which still looks like one wall. */
    private static final double DEEPEST_BAY = 14;
    private static final LayoutBounds REACH = new LayoutBounds(-100, -100, 100, 100);
    private static final IrisTownLayout WALLED = TownPlannerTest.town().setWall(new IrisLayoutWall());
    private static final LayoutBounds SQUARE = new LayoutBounds(-6, -6, 6, 6);

    @Test
    public void aFewStretchesHoldTheBuiltLand() {
        List<LayoutBounds> built = List.of(SQUARE, new LayoutBounds(12, -4, 20, 4), new LayoutBounds(-24, 10, -16, 18));

        TownOutline outline = TownOutline.around(built, MARGIN, DROP, BAY, SampleLand.flat(), REACH, List.of());

        assertTrue("corners " + outline.corners().size(), outline.corners().size() >= 4 && outline.corners().size() <= 16);
        for (LayoutBounds plot : built) {
            assertTrue(outline.contains(plot.minX(), plot.minZ()) && outline.contains(plot.maxX(), plot.maxZ()));
            line(outline, (x, z) -> assertFalse(plot.grown(1).contains(x, z)));
        }
        assertFalse(outline.contains(40, 0));
        assertFalse(outline.contains(0, -20));
    }

    @Test
    public void bothBanksOfARiverAreHeld() {
        SampleLand land = SampleLand.river(27, 37);
        List<LayoutBounds> built = List.of(SQUARE, new LayoutBounds(10, -4, 18, 4), new LayoutBounds(46, -14, 54, 4), new LayoutBounds(46, 8, 54, 14));

        TownOutline outline = TownOutline.around(built, MARGIN, DROP, BAY, land, REACH, List.of());

        built.forEach(plot -> assertTrue(outline.contains(plot.minX(), plot.minZ()) && outline.contains(plot.maxX(), plot.maxZ())));
        assertTrue(outline.contains(32, 0));
        int[] wet = {0};
        line(outline, (x, z) -> {
            wet[0] += land.isWater(x, z) ? 1 : 0;
            built.forEach(plot -> assertFalse(plot.grown(1).contains(x, z)));
        });
        assertTrue("crosses " + wet[0] + " columns of water", wet[0] >= 2 * 11 && wet[0] <= 2 * 11 + 8);
    }

    @Test
    public void whatLiesAcrossAWideRiverStaysOutside() {
        SampleLand land = SampleLand.river(27, 80);
        List<LayoutBounds> built = List.of(SQUARE, new LayoutBounds(10, -4, 18, 4), new LayoutBounds(88, -4, 92, 4));

        TownOutline outline = TownOutline.around(built, MARGIN, DROP, BAY, land, REACH, List.of());

        assertTrue(outline.contains(16, 0));
        assertFalse(outline.contains(90, 0));
        line(outline, (x, z) -> assertFalse("dry at " + x + "," + z, land.isWater(x, z)));
    }

    @Test
    public void aPondInTheTownIsWalledIn() {
        SampleLand land = new SampleLand((x, z) -> Math.hypot(x - 18, z) < 5 ? 60 : 70, 66);
        List<LayoutBounds> built = List.of(SQUARE, new LayoutBounds(12, -20, 24, -10), new LayoutBounds(12, 10, 24, 20), new LayoutBounds(30, -6, 38, 6));

        TownOutline outline = TownOutline.around(built, MARGIN, DROP, BAY, land, REACH, List.of());

        assertTrue(outline.contains(18, 0));
        assertTrue(outline.contains(34, 0));
        line(outline, (x, z) -> assertFalse(land.isWater(x, z)));
    }

    /** A wall finds no room between them, so the lake takes its place there. */
    @Test
    public void aRoadAlongAShoreStaysInside() {
        SampleLand land = new SampleLand((x, z) -> z > 8 + (Math.floorMod(x, 14) < 5 ? 0 : 2) ? 60 : 70, 66);
        TownRoad lane = TownRoad.along(new IrisTownRoad(), false, List.of(new double[]{0, 0}, new double[]{30, 4}, new double[]{70, 4}));
        lane.grade(new int[lane.length()]);
        lane.lead(lane.length() - 1);

        TownOutline outline = TownOutline.around(List.of(SQUARE, new LayoutBounds(64, -14, 74, -6)), MARGIN, DROP, BAY, land, REACH, List.of(lane));

        for (int sample = 0; sample < lane.length(); sample++) {
            assertTrue("left out at " + sample, outline.contains(lane.x(sample), lane.z(sample)));
        }
        int[] wet = {0};
        int[] banks = {0};
        line(outline, (x, z) -> {
            wet[0] += land.isWater(x, z) ? 1 : 0;
            banks[0] += land.isWater(x, z) != land.isWater(x, z + 2) ? 1 : 0;
        });
        assertTrue("in the lake " + wet[0] + ", on its edge " + banks[0], wet[0] > 60 && banks[0] < 12);
        assertEquals(0, outline.crossings().size());
    }

    /** Fields could make it go on to its old end later. */
    @Test
    public void aLaneThatOnceLedOutIsStillCounted() {
        TownRoad lane = TownRoad.along(new IrisTownRoad(), false, List.of(new double[]{0, 0}, new double[]{50, 0}));
        lane.grade(new int[lane.length()]);
        lane.lead(5);
        lane.end(0, 4, 16, sample -> 0);

        TownOutline outline = TownOutline.around(List.of(SQUARE), MARGIN, DROP, BAY, SampleLand.flat(), REACH, List.of(lane));

        assertTrue(lane.end() < SQUARE.maxX() + MARGIN);
        assertEquals(1, outline.crossings().size());
        assertFalse(outline.contains(lane.x(outline.crossings().getFirst().first()), 0));
    }

    @Test
    public void theRoadsOutOfATownCrossItsOutline() {
        for (long number = 0; number < 16; number++) {
            long seed = number;
            for (SampleLand land : List.of(SampleLand.flat(), SampleLand.hills(seed), SampleLand.river(140, 148))) {
                TownPlanner planner = new TownPlanner(WALLED, TownPlannerTest.context(land, seed, ProceduralInputs.NONE));
                assertTrue(planner.settle());
                TownOutline outline = planner.outline(MARGIN);
                LayoutPlan plan = new TownPlanner(WALLED, TownPlannerTest.context(land, seed, ProceduralInputs.NONE)).plan();

                assertNotNull(outline);
                assertTrue(outline.contains(plan.known().getX(), plan.known().getZ()));
                List<PlannedPiece> buildings = plan.pieces().stream().filter(piece -> TownPlannerTest.BUILDINGS.contains(piece.key())).toList();
                if (!land.isWater(144, 0) || !isByWater(plan, land)) {
                    line(outline, (x, z) -> assertFalse(seed + " water at " + x + "," + z, land.isWater(x, z)));
                }
                for (PlannedPiece building : buildings) {
                    line(outline, (x, z) -> assertFalse(seed + " through " + building, building.plot().contains(x, z)));
                }
                if (!land.isWater(144, 0)) {
                    buildings.forEach(building -> assertTrue(seed + " " + building, outline.contains(building.x(), building.z())));
                }
                assertFalse(seed + " has no way out", outline.crossings().isEmpty());
                for (TownOutline.Crossing crossing : outline.crossings()) {
                    TownRoad road = crossing.road();
                    assertTrue(seed + " " + land, outline.contains(road.x(crossing.first() - 1), road.z(crossing.first() - 1)));
                    assertFalse(seed + " " + land, outline.contains(road.x(crossing.first()), road.z(crossing.first())));
                    assertFalse(seed + " " + land, outline.contains(road.x(crossing.last()), road.z(crossing.last())));
                }
            }
        }
    }

    @Test
    public void noBayIsNarrowerThanThreeTowerSpacings() {
        int widest = 3 * WALLED.getWall().getTowers().getSpacing();
        for (long seed = 0; seed < 16; seed++) {
            for (SampleLand land : List.of(SampleLand.flat(), SampleLand.hills(seed), SampleLand.slope(0.2))) {
                TownPlanner planner = new TownPlanner(WALLED, TownPlannerTest.context(land, seed, ProceduralInputs.NONE));
                assertTrue(planner.settle());
                double deepest = deepestBay(planner.outline(MARGIN), widest);
                assertTrue(seed + " " + land + " folds in by " + deepest, deepest < DEEPEST_BAY);
            }
        }
    }

    @Test
    public void aTownBetweenPondsDoesNotFoldAroundItsRoads() {
        int widest = 3 * WALLED.getWall().getTowers().getSpacing();
        int settled = 0;
        for (long seed = 0; seed < 16; seed++) {
            TownPlanner planner = new TownPlanner(WALLED, TownPlannerTest.context(SampleLand.ponds(100, -60), seed, ProceduralInputs.NONE));
            if (planner.settle()) {
                double deepest = deepestBay(planner.outline(MARGIN), widest);
                assertTrue(seed + " folds in by " + deepest, deepest < DEEPEST_BAY);
                settled++;
            }
        }
        assertTrue("settled " + settled, settled >= 12);
    }

    private static double deepestBay(TownOutline outline, int widest) {
        List<WallCorner> line = new ArrayList<>();
        line(outline, (x, z) -> line.add(new WallCorner(x, z)));
        double deepest = 0;
        for (int from = 0; from < line.size(); from += 4) {
            for (int to = from + 8; to < line.size(); to += 4) {
                deepest = Math.max(deepest, bay(outline, line, from, to, widest));
            }
        }
        return deepest;
    }

    /** How far the line runs in behind the way across from one of its columns to another; 0 when that way is wider than a bay or lies inside. */
    private static double bay(TownOutline outline, List<WallCorner> line, int from, int to, int widest) {
        WallCorner start = line.get(from);
        WallCorner end = line.get(to);
        double wide = Math.hypot(end.x() - start.x(), end.z() - start.z());
        if (wide < 1 || wide > widest) {
            return 0;
        }
        for (int along = 1; along < 8; along++) {
            if (outline.contains(start.x() + (end.x() - start.x()) * along / 8D, start.z() + (end.z() - start.z()) * along / 8D)) {
                return 0;
            }
        }
        double inside = 0;
        double outside = 0;
        for (int at = 0; at < line.size(); at++) {
            WallCorner column = line.get(at);
            double away = Math.abs((column.x() - start.x()) * (end.z() - start.z()) - (column.z() - start.z()) * (end.x() - start.x())) / wide;
            inside = at > from && at < to ? Math.max(inside, away) : inside;
            outside = at < from || at > to ? Math.max(outside, away) : outside;
        }
        return Math.min(inside, outside);
    }

    @Test
    public void noHouseIsWalledInOnItsOwn() {
        int spacing = WALLED.getWall().getTowers().getSpacing();
        int houses = 0;
        for (long seed = 0; seed < 32; seed++) {
            for (SampleLand land : List.of(SampleLand.flat(), SampleLand.hills(seed))) {
                LayoutPlan plan = new TownPlanner(WALLED, TownPlannerTest.context(land, seed, ProceduralInputs.NONE)).plan();
                List<LayoutBounds> plots = plan.pieces().stream().filter(piece -> TownPlannerTest.BUILDINGS.contains(piece.key())).map(PlannedPiece::plot).toList();
                WallCorner square = new WallCorner(plan.known().getX(), plan.known().getZ());
                for (LayoutBounds plot : plots) {
                    boolean isAlone = plots.stream().filter(other -> other.intersects(plot, spacing)).count() <= 1
                            && Math.hypot(plot.minX() - square.x(), plot.minZ() - square.z()) > 2 * spacing;
                    assertFalse(seed + " " + land + " " + plot, isAlone);
                    houses++;
                }
            }
        }
        assertTrue("houses " + houses, houses > 32 * 2 * 16);
    }

    /** Whether a road or a house stands on the bank, with no room for a wall between it and the water. */
    private static boolean isByWater(LayoutPlan plan, SampleLand land) {
        boolean[] near = {false};
        plan.ground().forEach((key, column) -> {
            for (int away = -2 * MARGIN; away <= 2 * MARGIN && column.surface().top() != null; away++) {
                near[0] |= land.isWater(GroundWorks.x(key) + away, GroundWorks.z(key));
            }
        });
        return near[0] || plan.pieces().stream().anyMatch(piece -> piece.x() > 148);
    }

    private interface Column {
        void check(int x, int z);
    }

    /** Checks every column the loop runs over. */
    private static void line(TownOutline outline, Column column) {
        for (int index = 0; index < outline.corners().size(); index++) {
            WallCorner from = outline.corners().get(index);
            WallCorner to = outline.corners().get((index + 1) % outline.corners().size());
            int steps = Math.max(1, (int) Math.ceil(Math.hypot(to.x() - from.x(), to.z() - from.z())));
            for (int step = 0; step <= steps; step++) {
                column.check((int) Math.round(from.x() + (double) (to.x() - from.x()) * step / steps), (int) Math.round(from.z() + (double) (to.z() - from.z()) * step / steps));
            }
        }
    }
}
