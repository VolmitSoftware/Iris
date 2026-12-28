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
import art.arcane.iris.generation.procedural.part.ProceduralValue;
import art.arcane.iris.generation.terrain.IrisMaterialPalette;
import art.arcane.iris.pack.PackLimits;
import art.arcane.iris.structure.layout.GroundColumn.Kind;
import art.arcane.volmlib.util.collection.KList;
import org.junit.Test;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.OptionalDouble;
import java.util.Set;
import java.util.function.BiConsumer;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class TownPlannerTest {
    private static final int RADIUS = 104;
    private static final int SEEDS = 12;
    private static final String DIGESTS = """
            dbee25bb cbe8be69 66a65f60 1db67652 81d9c37b 39c84298 93204177 bc69efa0 100f9cb1 51a540fb 44ecd130 faca228b 2d882295 45aad1e6 a2161c39 f1d4b6f9
            4e8260a1 a3f67d85 32820854 ec726f6e c5e8f382 f626f036 f22b8132 f76bc48f 476fcb98 cc67d068 043a5799 43e05602 732bf9a9 3936a74b f7189a67 324f9459
            0146b769 236ed2dd be552623 be2916a2 4ccfc13e 0536e998 cb831be2 a83e99ba 683d47f1 22a71bf1 9cf75a4a 21cd7b58 d381b9ab 784a8674 d4f05f32 34b81195
            833382c6 eda64d16 0dc44e6a ff23c605 1f7f230f 6e01fb22 8630332e 6279c87f f368eeb9 ac0f434b 758315cd 47db6369 20f9e913 bfd15938 661b0e49 de5cc393
            9c07ab7c f3408593 b0fd7ac5 237629b2 dd64202a 2f877106 afd9e852 ff189f0d""";
    static final Set<String> BUILDINGS = Set.of("cottage", "house", "inn", "smithy", "chapel");
    static final SamplePieces PIECES = new SamplePieces().with("cottage", 9, 9, 7).sized("cottage", 6).with("house", 7, 11, 10)
            .with("inn", 15, 11, 12).with("smithy", 11, 8, 6).with("chapel", 9, 17, 20).with("well", 5, 5, 4)
            .with("lamp", 1, 1, 4).with("bench", 3, 1, 1).with("stall", 5, 3, 4).with("tree", 3, 3, 5);

    @Test
    public void theSameSeedPlansTheSameTown() {
        everyTown((name, town) -> {
            LayoutPlan again = town().plan(context(town.land(), town.seed(), ProceduralInputs.NONE));

            assertEquals(name, described(town.plan()), described(again));
            assertNotEquals(name, described(town.plan()), described(town().plan(context(town.land(), town.seed() + 1000, ProceduralInputs.NONE))));
        });
    }

    /** Planning may get faster, but a seed keeps its town: every building and every column of the ground. */
    @Test
    public void aSeedKeepsItsTown() {
        List<String> plans = new ArrayList<>();
        everyTown((name, town) -> plans.add(BuiltPlan.digest(town.plan())));
        for (long seed = 0; seed < SEEDS; seed++) {
            plans.add(BuiltPlan.digest(town().plan(context(SampleLand.rolling(seed), seed, ProceduralInputs.NONE))));
            plans.add(BuiltPlan.digest(hamlet().plan(context(SampleLand.foothills(seed), seed, ProceduralInputs.NONE))));
        }
        assertEquals(List.of(DIGESTS.split("\\s")), plans);
    }

    @Test
    public void nothingLeavesTheReach() {
        LayoutBounds reach = new LayoutBounds(100 - RADIUS, -60 - RADIUS, 100 + RADIUS, -60 + RADIUS);
        everyTown((name, town) -> {
            assertTrue(name + " " + town.plan().bounds(), reach.contains(town.plan().bounds()));
            town.plan().ground().forEach((key, column) -> assertTrue(name, town.plan().bounds().contains(GroundWorks.x(key), GroundWorks.z(key))));
            town.plan().pieces().forEach(piece -> assertTrue(name, town.plan().bounds().contains(piece.plot())));
        });
    }

    @Test
    public void everyBuildingIsReachedFromTheSquareOnFoot() {
        everyTown((name, town) -> {
            GroundWorks ground = town.plan().ground();
            Set<Long> reached = walked(ground, town.plan().known().getX(), town.plan().known().getZ());
            for (PlannedPiece building : buildings(town.plan())) {
                long doorstep = GroundWorks.key(building.columnX(1, 0), building.columnZ(1, 0));
                assertTrue(name + " " + building, reached.contains(doorstep));
                assertEquals(name + " level with its doorstep", building.y() - 1, ground.at(building.columnX(1, 0), building.columnZ(1, 0)).y());
            }
        });
    }

    /** A cliff no road climbs cuts the land in two: nothing is built on the other side. */
    @Test
    public void everyBuildingBesideACliffIsReachedOnFoot() {
        for (int rise : new int[]{-24, 24}) {
            SampleLand land = new SampleLand((x, z) -> x + z / 4 > 118 ? 70 + rise : 70, SampleLand.DRY_LEVEL);
            for (long seed = 0; seed < SEEDS; seed++) {
                LayoutPlan plan = town().plan(context(land, seed, ProceduralInputs.NONE));

                assertNotNull("beside " + rise + " seed " + seed, plan);
                Set<Long> reached = walked(plan.ground(), plan.known().getX(), plan.known().getZ());
                for (PlannedPiece building : buildings(plan)) {
                    assertTrue(seed + " beside " + rise + " " + building, reached.contains(GroundWorks.key(building.columnX(1, 0), building.columnZ(1, 0))));
                }
            }
        }
    }

    /** The line of its wall does too, over which the towers stand out by their radius and their crown. */
    @Test
    public void aTownStaysInLandThatSuitsIt() {
        for (int border : new int[]{124, 88}) {
            for (IrisTownLayout layout : List.of(town(), town().setWall(new IrisLayoutWall()))) {
                BorderLand land = new BorderLand(SampleLand.flat(), border);
                for (long seed = 0; seed < SEEDS; seed++) {
                    LayoutPlan plan = layout.plan(context(land, seed, ProceduralInputs.NONE));
                    if (plan == null) {
                        continue;
                    }
                    plan.pieces().forEach(piece -> assertTrue(piece + " beyond " + border, piece.plot().maxX() < border));
                    plan.ground().forEach((key, column) -> assertTrue(GroundWorks.x(key) + "," + GroundWorks.z(key) + " beyond " + border + " walled " + (layout.getWall() != null),
                            GroundWorks.x(key) < border + 3 || column.surface().top() == null && column.fence() == null));
                    plan.ground().forEachRaised((key, runs) -> assertTrue("wall at " + GroundWorks.x(key) + " beyond " + border, GroundWorks.x(key) < border + 5));
                }
                assertNotNull(border + " leaves room", layout.plan(context(land, 3, ProceduralInputs.NONE)));
            }
        }
    }

    @Test
    public void aTownKeepsOffLandBelowItsLowestHeight() {
        for (int border : new int[]{124, 60}) {
            for (long seed = 0; seed < SEEDS; seed++) {
                LayoutPlan plan = hamlet().plan(context(new LowLand(border), seed, ProceduralInputs.NONE));
                if (plan != null) {
                    plan.pieces().forEach(piece -> assertTrue(piece + " beyond " + border, piece.y() > LowLand.HIGH - 20));
                }
            }
            assertNotNull(border + " leaves room", hamlet().plan(context(new LowLand(border), 3, ProceduralInputs.NONE)));
        }
    }

    /** Whatever stands under a tree is not seen, so nothing of a town is left under one. */
    @Test
    public void everythingInATownIsClearedAsHighAsAsked() {
        LayoutPlan plan = town().setClearance(40).plan(context(SampleLand.hills(4), 4, ProceduralInputs.NONE));

        plan.pieces().forEach(piece -> assertTrue(piece.toString(), plan.ground().at(piece.x(), piece.z()).headroom() >= 40));
        plan.ground().forEach((key, column) -> assertTrue(column.toString(), column.surface().top() == null && column.fence() == null || column.headroom() >= 40));
    }

    @Test
    public void fieldsRiseWithTheLandByOneBlockAtATime() {
        IrisMaterialPalette soil = new IrisMaterialPalette().qclear().qadd("minecraft:farmland");
        IrisTownLayout farming = town().setFieldCount(ProceduralValue.constant(PackLimits.MAX_TOWN_FIELDS)).setGardens(new KList<>()).setFields(new KList<>(new IrisTownField().setGround(soil)));
        Set<Integer> heights = new HashSet<>();
        for (long seed = 0; seed < 6; seed++) {
            LayoutPlan plan = farming.plan(context(SampleLand.rolling(seed), seed, ProceduralInputs.NONE));
            assertNotNull(plan);
            plan.ground().forEach((key, column) -> {
                GroundColumn beside = plan.ground().at(GroundWorks.x(key) + 1, GroundWorks.z(key));
                if (column.surface().top() == soil && beside != null && beside.surface().top() == soil) {
                    heights.add(Math.abs(beside.y() - column.y()));
                }
            });
        }
        assertEquals(Set.of(0, 1), heights);
    }

    @Test
    public void waterInAFieldNeverRunsOutOverLowerLand() {
        IrisMaterialPalette water = new IrisMaterialPalette().qclear().qadd("minecraft:water");
        IrisTownField field = new IrisTownField().setGround(new IrisMaterialPalette().qclear().qadd("minecraft:farmland")).setFurrow(water).setFurrowSpacing(3);
        IrisTownLayout farming = town().setFieldCount(ProceduralValue.constant(PackLimits.MAX_TOWN_FIELDS)).setGardens(new KList<>()).setFields(new KList<>(field));
        int[] furrows = {0};
        for (long seed = 0; seed < 6; seed++) {
            SampleLand land = SampleLand.rolling(seed);
            LayoutPlan plan = farming.plan(context(land, seed, ProceduralInputs.NONE));
            assertNotNull(plan);
            BuiltPlan built = new BuiltPlan(plan, land);
            plan.ground().forEach((key, column) -> {
                if (column.surface().top() != water) {
                    return;
                }
                furrows[0]++;
                int x = GroundWorks.x(key);
                int z = GroundWorks.z(key);
                for (int[] side : new int[][]{{1, 0}, {-1, 0}, {0, 1}, {0, -1}}) {
                    assertTrue(x + "," + z + " runs out", built.ground(x + side[0], z + side[1]) >= column.y());
                }
            });
        }
        assertTrue("furrows " + furrows[0], furrows[0] > 100);
    }

    @Test
    public void plotsKeepApartAndOffTheRoads() {
        everyTown((name, town) -> {
            List<PlannedPiece> pieces = town.plan().pieces();
            for (int index = 0; index < pieces.size(); index++) {
                PlannedPiece piece = pieces.get(index);
                for (PlannedPiece other : pieces.subList(index + 1, pieces.size())) {
                    assertFalse(name + " " + piece + " in " + other, piece.plot().intersects(other.plot(), 0));
                }
                if (!BUILDINGS.contains(piece.key())) {
                    continue;
                }
                for (int x = piece.plot().minX(); x <= piece.plot().maxX(); x++) {
                    for (int z = piece.plot().minZ(); z <= piece.plot().maxZ(); z++) {
                        assertNull(name + " paved under " + piece, town.plan().ground().at(x, z).surface().top());
                    }
                }
            }
        });
    }

    @Test
    public void buildingsStandSquareToTheirRoad() {
        int[] houses = new int[2];
        everyTown((name, town) -> {
            for (PlannedPiece building : buildings(town.plan())) {
                if (Math.hypot(building.x() - town.plan().known().getX(), building.z() - town.plan().known().getZ()) < 32) {
                    continue;
                }
                int nearest = Integer.MAX_VALUE;
                int furthest = 0;
                int half = (building.front().stepX() == 0 ? building.plot().width() : building.plot().depth()) / 2;
                for (int sideways = -half; sideways <= half; sideways++) {
                    for (int ahead = 1; Math.abs(sideways) > 1 && ahead < 12; ahead++) {
                        GroundColumn column = town.plan().ground().at(building.columnX(ahead, sideways), building.columnZ(ahead, sideways));
                        if (column != null && column.surface().top() != null) {
                            nearest = Math.min(nearest, ahead);
                            furthest = Math.max(furthest, ahead);
                            break;
                        }
                    }
                }
                houses[0]++;
                houses[1] += furthest - nearest > 4 ? 1 : 0;
            }
        });
        assertTrue(houses[1] + " of " + houses[0] + " stand askew", houses[1] < houses[0] * 0.05);
    }

    @Test
    public void noRoadHasAStepTooHighToWalk() {
        List<String> steps = new ArrayList<>();
        everyTown((name, town) -> steps.addAll(highSteps(name, town.plan())));
        SampleLand ledges = new SampleLand((x, z) -> 70 + 2 * Math.floorDiv(x + z / 3, 9), SampleLand.DRY_LEVEL);
        for (long seed = 0; seed < SEEDS; seed++) {
            LayoutPlan plan = town().plan(context(ledges, seed, ProceduralInputs.NONE));
            assertNotNull("ledges " + seed, plan);
            steps.addAll(highSteps("ledges " + seed, plan));
        }
        assertEquals(String.join("\n", steps.subList(0, Math.min(8, steps.size()))), 0, steps.size());
    }

    /** The land here is as uneven as an overhang or a cut leaves it, and the works of a town meet at many heights. */
    @Test
    public void noColumnInATownStandsUpOrSinksInAlone() {
        List<String> alone = new ArrayList<>();
        for (long seed = 0; seed < SEEDS; seed++) {
            for (SampleLand smooth : List.of(SampleLand.hills(seed), SampleLand.rolling(seed), SampleLand.slope(0.25), SampleLand.river(150, 158))) {
                SampleLand land = smooth.uneven(seed);
                LayoutPlan plan = town().plan(context(land, seed, ProceduralInputs.NONE));
                if (plan == null) {
                    continue;
                }
                LayoutBounds bounds = plan.bounds();
                for (int x = bounds.minX(); x <= bounds.maxX(); x++) {
                    for (int z = bounds.minZ(); z <= bounds.maxZ(); z++) {
                        if (isLaidOut(plan, x, z) && !land.isWater(x, z) && !isCovered(plan, x, z)) {
                            int[] steps = steps(plan, land, x, z);
                            int up = (int) Arrays.stream(steps).filter(step -> step > 0).count();
                            int down = (int) Arrays.stream(steps).filter(step -> step < 0).count();
                            if (up == 4 || down == 4) {
                                alone.add(seed + " " + Arrays.toString(steps) + " at " + x + "," + z + " " + plan.ground().at(x, z));
                            }
                        }
                    }
                }
            }
        }
        assertEquals(String.join("\n", alone.subList(0, Math.min(12, alone.size()))), 0, alone.size());
    }

    @Test
    public void aLedgeBesideARoadIsHeldByAWall() {
        List<String> ledges = new ArrayList<>();
        int held = 0;
        IrisTownLayout walled = town().setRetaining(new IrisMaterialPalette().qclear().qadd("minecraft:cobblestone"));
        for (long seed = 0; seed < SEEDS; seed++) {
            for (SampleLand land : List.of(SampleLand.hills(seed), SampleLand.rolling(seed), SampleLand.slope(0.25))) {
                LayoutPlan plan = walled.plan(context(land, seed, ProceduralInputs.NONE));
                if (plan == null) {
                    continue;
                }
                for (Map.Entry<Long, GroundColumn> paved : columns(plan).entrySet()) {
                    int x = GroundWorks.x(paved.getKey());
                    int z = GroundWorks.z(paved.getKey());
                    if (paved.getValue().surface().top() == null || paved.getValue().kind() == Kind.DECK) {
                        continue;
                    }
                    int[] steps = steps(plan, land, x, z);
                    for (int side = 0; side < SIDES.length; side++) {
                        GroundColumn beside = plan.ground().at(x + SIDES[side][0], z + SIDES[side][1]);
                        if (Math.abs(steps[side]) > 1 && !isCovered(plan, x + SIDES[side][0], z + SIDES[side][1])) {
                            GroundColumn higher = steps[side] > 0 ? paved.getValue() : beside;
                            held++;
                            if (higher == null || higher.surface().fill() == null) {
                                ledges.add(seed + " " + steps[side] + " at " + x + "," + z + " beside " + beside);
                            }
                        }
                    }
                }
            }
        }
        assertEquals(String.join("\n", ledges.subList(0, Math.min(12, ledges.size()))), 0, ledges.size());
        assertTrue("walls " + held, held > 100);
    }

    private static Map<Long, GroundColumn> columns(LayoutPlan plan) {
        Map<Long, GroundColumn> columns = new LinkedHashMap<>();
        plan.ground().forEach(columns::put);
        return columns;
    }

    private static final int[][] SIDES = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};

    /** How far the column stands above each of the four beside it. */
    private static int[] steps(LayoutPlan plan, SampleLand land, int x, int z) {
        int[] steps = new int[SIDES.length];
        for (int side = 0; side < SIDES.length; side++) {
            steps[side] = height(plan, land, x, z) - height(plan, land, x + SIDES[side][0], z + SIDES[side][1]);
        }
        return steps;
    }

    private static int height(LayoutPlan plan, SampleLand land, int x, int z) {
        GroundColumn column = plan.ground().at(x, z);
        return column != null ? column.y() : Math.max(land.ground(x, z), land.waterSurface(x, z));
    }

    /** Whether the town has something on the column or on one within three blocks. The land it only slopes has no headroom. */
    private static boolean isLaidOut(LayoutPlan plan, int x, int z) {
        for (int besideX = x - 3; besideX <= x + 3; besideX++) {
            for (int besideZ = z - 3; besideZ <= z + 3; besideZ++) {
                GroundColumn beside = plan.ground().at(besideX, besideZ);
                if (Math.abs(besideX - x) + Math.abs(besideZ - z) <= 3 && beside != null && beside.headroom() > 0) {
                    return true;
                }
            }
        }
        return false;
    }

    private static boolean isCovered(LayoutPlan plan, int x, int z) {
        return plan.pieces().stream().anyMatch(piece -> piece.plot().contains(x, z));
    }

    /** Every place where two paved columns lie more than a block apart in height and no other columns beside them lead up. */
    private static List<String> highSteps(String name, LayoutPlan plan) {
        List<String> steps = new ArrayList<>();
        plan.ground().forEach((key, column) -> {
            int x = GroundWorks.x(key);
            int z = GroundWorks.z(key);
            for (int[] side : new int[][]{{1, 0}, {0, 1}}) {
                GroundColumn beside = plan.ground().at(x + side[0], z + side[1]);
                if (column.surface().top() != null && beside != null && beside.surface().top() != null && Math.abs(beside.y() - column.y()) > 1
                        && !leads(plan.ground(), x, z, x + side[0], z + side[1], 8)) {
                    steps.add(name + " from " + column.y() + " to " + beside.y() + " at " + x + "," + z);
                }
            }
        });
        return steps;
    }

    private static boolean leads(GroundWorks ground, int x, int z, int toX, int toZ, int moves) {
        if (x == toX && z == toZ) {
            return true;
        }
        for (int side = 0; side < 4 && Math.abs(toX - x) + Math.abs(toZ - z) <= moves; side++) {
            int nextX = x + (side < 2 ? 1 - 2 * side : 0);
            int nextZ = z + (side < 2 ? 0 : 5 - 2 * side);
            GroundColumn next = ground.at(nextX, nextZ);
            if (next != null && Math.abs(next.y() - ground.at(x, z).y()) <= 1 && leads(ground, nextX, nextZ, toX, toZ, moves - 1)) {
                return true;
            }
        }
        return false;
    }

    /** Its door may be anywhere along the front. */
    @Test
    public void nothingStandsInFrontOfABuilding() {
        everyTown((name, town) -> {
            for (PlannedPiece building : buildings(town.plan())) {
                LayoutBounds around = building.plot().grown(1);
                for (PlannedPiece other : town.plan().pieces()) {
                    for (int x = around.minX(); x <= around.maxX(); x++) {
                        for (int z = around.minZ(); z <= around.maxZ(); z++) {
                            assertFalse(name + " " + other + " before " + building, building.plot().contains(x - building.front().stepX(), z - building.front().stepZ())
                                    && building.ahead(x, z) == 1 && other.plot().contains(x, z));
                        }
                    }
                }
            }
        });
    }

    @Test
    public void theBuildingsATownNeedsAreThere() {
        everyTown((name, town) -> {
            for (String needed : List.of("inn", "smithy", "chapel")) {
                assertEquals(name + " " + needed, 1, buildings(town.plan()).stream().filter(piece -> piece.key().equals(needed)).count());
            }
            assertTrue(name + " has " + buildings(town.plan()).size(), buildings(town.plan()).size() >= 24);
        });
    }

    @Test
    public void smallHousesFillATownOnUnevenLand() {
        Map<String, SampleLand> lands = Map.of("slope", SampleLand.slope(0.5), "ridges", new SampleLand((x, z) -> 70 + (int) Math.round(9 * Math.sin(x / 14D) * Math.cos(z / 17D)), SampleLand.DRY_LEVEL));
        lands.forEach((name, land) -> {
            int built = 0;
            for (long seed = 0; seed < SEEDS; seed++) {
                LayoutPlan plan = town().plan(context(land, seed, ProceduralInputs.NONE));
                built += plan == null ? 0 : buildings(plan).size();
            }
            assertTrue(name + " holds " + built + " of " + SEEDS * 32, built >= 0.9 * SEEDS * 32);
        });
    }

    @Test
    public void housesNeverStandFarOffTheLand() {
        everyTown((name, town) -> {
            for (PlannedPiece building : buildings(town.plan())) {
                for (int x = building.plot().minX(); x <= building.plot().maxX(); x++) {
                    for (int z = building.plot().minZ(); z <= building.plot().maxZ(); z++) {
                        assertEquals(name, building.y() - 1, town.plan().ground().at(x, z).y());
                        assertTrue(name + " moved too far at " + x + "," + z, Math.abs(town.land().ground(x, z) - building.y() + 1) <= 4);
                        assertFalse(name, town.land().isWater(x, z));
                    }
                }
            }
        });
    }

    @Test
    public void onlyBridgesCrossWater() {
        int[] bridged = {0};
        for (long seed = 0; seed < 30; seed++) {
            SampleLand land = SampleLand.river(140, 148);
            LayoutPlan plan = town().plan(context(land, seed, ProceduralInputs.NONE));
            assertNotNull(plan);
            plan.ground().forEach((key, column) -> {
                if (land.isWater(GroundWorks.x(key), GroundWorks.z(key))) {
                    assertEquals(Kind.DECK, column.kind());
                    assertTrue(column.y() > land.waterLevel());
                    bridged[0]++;
                }
            });
        }
        assertTrue("bridged columns " + bridged[0], bridged[0] > 100);
    }

    @Test
    public void housesOfOneRecipeDifferInSize() {
        LayoutPlan plan = town().plan(context(SampleLand.flat(), 4, ProceduralInputs.NONE));

        Set<LayoutBounds> sizes = new HashSet<>();
        for (PlannedPiece piece : plan.pieces()) {
            if (piece.key().equals("cottage")) {
                double width = piece.inputs().params().get(ProceduralInputs.WIDTH);
                double depth = piece.inputs().params().get(ProceduralInputs.DEPTH);
                assertTrue(width >= 6 && width <= 9 && depth >= 6 && depth <= 9);
                boolean turned = piece.front().stepX() != 0;
                assertEquals((int) width, turned ? piece.plot().depth() : piece.plot().width());
                assertEquals((int) depth, turned ? piece.plot().width() : piece.plot().depth());
                sizes.add(new LayoutBounds(0, 0, (int) width, (int) depth));
            }
        }
        assertTrue("sizes " + sizes.size(), sizes.size() >= 4);
    }

    @Test
    public void aHamletAndATownComeFromTheSameLayout() {
        for (long seed = 0; seed < SEEDS; seed++) {
            LayoutPlan plan = hamlet().plan(context(SampleLand.hills(seed), seed, ProceduralInputs.NONE));

            assertEquals(5, buildings(plan).size());
            assertTrue(plan.bounds().toString(), plan.bounds().width() < 150);
        }
    }

    @Test
    public void gardensMayBeAsShallowAsAsked() {
        IrisMaterialPalette soil = new IrisMaterialPalette().qclear().qadd("minecraft:farmland");
        LayoutPlan plan = town().setGardenChance(1).setGardens(new KList<>(new IrisTownField().setGround(soil).setDepth(ProceduralValue.constant(3))))
                .plan(context(SampleLand.flat(), 4, ProceduralInputs.NONE));

        int[] tilled = {0};
        plan.ground().forEach((key, column) -> tilled[0] += column.surface().top() == soil ? 1 : 0);
        assertTrue("tilled " + tilled[0], tilled[0] > 100);
    }

    /** The middle of the square has no zone, so an entry that is limited to one elsewhere still stands there. */
    @Test
    public void theCenterStandsWhateverItsZone() {
        LayoutPlan plan = town().setCenter(new KList<>(piece("well").setZone(new KList<>(0.5D, 1D)))).plan(context(SampleLand.flat(), 4, ProceduralInputs.NONE));

        assertTrue(plan.pieces().stream().anyMatch(piece -> piece.key().equals("well")));
    }

    @Test
    public void aTownKeepsOutOfGorgesAndSinkholes() {
        int planned = 0;
        for (long seed = 0; seed < SEEDS; seed++) {
            int aside = (int) seed * 4;
            for (SampleLand land : List.of(SampleLand.gorge(80 + aside, -40, 30), SampleLand.sinkhole(130 - aside, -90, 17))) {
                LayoutPlan plan = town().plan(context(land, seed, ProceduralInputs.NONE));
                if (plan == null) {
                    continue;
                }
                planned++;
                String name = "seed " + seed;
                for (PlannedPiece piece : plan.pieces()) {
                    assertTrue(name + " " + piece + " stands in it", land.ground(piece.x(), piece.z()) > 72);
                }
                plan.ground().forEach((key, column) -> assertTrue(name + " is worked on at " + GroundWorks.x(key) + "," + GroundWorks.z(key),
                        land.ground(GroundWorks.x(key), GroundWorks.z(key)) > 72));
            }
        }
        assertTrue(planned + " planned", planned >= 1.8 * SEEDS);
    }

    @Test
    public void aGorgeIsTooSteepAndNotTheWrongBiome() {
        LayoutContext context = context(new SampleLand((x, z) -> Math.floorMod(x, 40) < 20 ? 60 : 90, SampleLand.DRY_LEVEL), 1, ProceduralInputs.NONE);
        assertNull(town().plan(context));
        assertEquals(LayoutRefusal.TOO_STEEP, context.objections().most());
    }

    @Test
    public void nothingIsBuiltOverADeepCave() {
        HollowLand land = new HollowLand(SampleLand.flat(), new LayoutBounds(6, -90, 40, 90), 2, 20);
        for (long seed = 0; seed < SEEDS; seed++) {
            LayoutPlan plan = town().plan(context(land, seed, ProceduralInputs.NONE));

            assertNotNull("seed " + seed, plan);
            for (PlannedPiece building : buildings(plan)) {
                assertFalse(building.key() + " at " + building.x() + "," + building.z(), land.isHollow(building.plot(), building.y() - 1));
            }
        }
    }

    @Test
    public void noCaveOpensBetweenTheHousesOfATown() {
        for (long seed = 0; seed < SEEDS; seed++) {
            HollowLand land = HollowLand.withMouth(SampleLand.flat(), 30, seed);
            LayoutPlan plan = town().plan(context(land, seed, ProceduralInputs.NONE));

            assertNotNull("seed " + seed, plan);
            assertEquals("seed " + seed, List.of(), land.openBeside(plan));
        }
    }

    @Test
    public void aHamletFindsTheValleyBesideTheMountain() {
        for (int[] valley : new int[][]{{145, -50}, {62, -84}, {104, -13}}) {
            SampleLand land = SampleLand.terrace(valley[0], valley[1], 32);
            LayoutPlan plan = hamlet().plan(context(land, 3, ProceduralInputs.NONE));

            assertNotNull("valley at " + valley[0] + "," + valley[1], plan);
            assertTrue("houses " + buildings(plan).size(), buildings(plan).size() >= 4);
        }
    }

    @Test
    public void aHamletOnAHillsideCutsItsSquareIntoTheSlope() {
        for (long seed = 0; seed < SEEDS; seed++) {
            LayoutPlan plan = hamlet().plan(context(SampleLand.slope(0.55), seed, ProceduralInputs.NONE));

            assertNotNull("seed " + seed, plan);
            assertTrue("houses " + buildings(plan).size(), buildings(plan).size() >= 3);
        }
    }

    /** A plot is levelled only as far as a slope still leads from it to the land. */
    @Test
    public void aHouseIsLeftOutWhereNoSlopeMeetsTheLand() {
        for (double steep : new double[]{0.4, 1.1}) {
            SampleLand ledge = new SampleLand((x, z) -> 90 + (int) Math.round(steep * (Math.max(0, x - 107) + Math.min(0, x - 93))), SampleLand.DRY_LEVEL);
            int stand = 0;
            for (long seed = 0; seed < SEEDS; seed++) {
                LayoutPlan plan = hamlet().setBuildings(new KList<>(piece("house"))).plan(context(ledge, seed, ProceduralInputs.NONE));
                stand += plan == null ? 0 : 1;
                for (PlannedPiece house : plan == null ? List.<PlannedPiece>of() : buildings(plan)) {
                    assertTrue("moved too far", Math.abs(ledge.ground(house.plot().minX(), house.z()) - house.y() + 1) <= 6);
                    assertTrue("moved too far", Math.abs(ledge.ground(house.plot().maxX(), house.z()) - house.y() + 1) <= 6);
                }
            }
            assertTrue(stand + " of " + SEEDS + " at " + steep, steep < 1 ? stand >= SEEDS - 2 : stand < SEEDS / 2);
        }
    }

    /** The palette for retaining walls holds what lies between roads and terraces. It must not turn plots into walled tables. */
    @Test
    public void theLandSlopesUpToTheHousesOfATown() {
        IrisTownLayout walled = town().setRetaining(new IrisMaterialPalette().qclear().qadd("minecraft:cobblestone"));
        int houses = 0;
        List<String> tables = new ArrayList<>();
        for (long seed = 0; seed < SEEDS; seed++) {
            for (SampleLand land : List.of(SampleLand.slope(0.5), SampleLand.rolling(seed), SampleLand.foothills(seed))) {
                LayoutPlan plan = walled.plan(context(land, seed, ProceduralInputs.NONE));
                for (PlannedPiece house : plan == null ? List.<PlannedPiece>of() : buildings(plan)) {
                    houses++;
                    int sheer = sheer(plan, land, house.plot().grown(4));
                    if (sheer > 3) {
                        tables.add(seed + " " + house + " has " + sheer);
                    }
                }
            }
        }
        assertTrue("houses " + houses, houses > 400);
        assertTrue(tables.size() + " of " + houses + " on a table\n" + String.join("\n", tables.subList(0, Math.min(12, tables.size()))), tables.size() < houses * 0.05);
    }

    /** How many sides of columns drop by three blocks and more where the land itself does not. */
    private static int sheer(LayoutPlan plan, SampleLand land, LayoutBounds around) {
        int sheer = 0;
        for (int x = around.minX(); x <= around.maxX(); x++) {
            for (int z = around.minZ(); z <= around.maxZ(); z++) {
                int[] steps = steps(plan, land, x, z);
                for (int side = 0; side < SIDES.length; side++) {
                    int natural = land.ground(x, z) - land.ground(x + SIDES[side][0], z + SIDES[side][1]);
                    sheer += steps[side] >= 3 && steps[side] - natural >= 2 ? 1 : 0;
                }
            }
        }
        return sheer;
    }

    @Test
    public void gardensFieldsAndPensLieOnTheLand() {
        IrisMaterialPalette soil = new IrisMaterialPalette().qclear().qadd("minecraft:farmland");
        IrisTownField field = new IrisTownField().setGround(soil).setFence(new IrisLayoutFence());
        IrisTownLayout farming = town().setGardenChance(1).setGardens(new KList<>(field)).setFields(new KList<>(field))
                .setBuildings(new KList<>(piece("cottage").setWeight(2), piece("smithy").setFollowGround(true)));
        int tilled = 0;
        int pens = 0;
        for (long seed = 0; seed < SEEDS; seed++) {
            for (SampleLand land : List.of(SampleLand.slope(0.3), SampleLand.rolling(seed))) {
                LayoutPlan plan = farming.plan(context(land, seed, ProceduralInputs.NONE));
                if (plan == null) {
                    continue;
                }
                for (Map.Entry<Long, GroundColumn> column : columns(plan).entrySet()) {
                    int x = GroundWorks.x(column.getKey());
                    int z = GroundWorks.z(column.getKey());
                    if (column.getValue().surface().top() == soil) {
                        tilled++;
                        assertTrue("moved " + (column.getValue().y() - land.ground(x, z)) + " at " + x + "," + z, Math.abs(column.getValue().y() - land.ground(x, z)) <= 3);
                    }
                }
                for (PlannedPiece pen : plan.pieces()) {
                    assertEquals(pen.key(), pen.key().equals("smithy"), pen.level() != null);
                    if (pen.level() != null) {
                        pens++;
                        assertTrue(pen.toString(), Math.abs(plan.ground().at(pen.plot().minX(), pen.plot().minZ()).y() - land.ground(pen.plot().minX(), pen.plot().minZ())) <= 3);
                    }
                }
            }
        }
        assertTrue("tilled " + tilled + " pens " + pens, tilled > 1000 && pens > 40);
    }

    @Test
    public void decayReachesEveryObjectAndBreaksThePaving() {
        ProceduralInputs style = new ProceduralInputs(Map.of(), null, OptionalDouble.of(0.7));
        LayoutPlan intact = town().plan(context(SampleLand.flat(), 8, ProceduralInputs.NONE));
        LayoutPlan ruined = town().plan(context(SampleLand.flat(), 8, style));

        ruined.pieces().forEach(piece -> assertEquals(OptionalDouble.of(0.7), piece.inputs().decay()));
        assertEquals(buildings(intact).size(), buildings(ruined).size());
        assertTrue(paved(ruined) + " of " + paved(intact), paved(ruined) < 0.7 * paved(intact));
    }

    @Test
    public void landWithoutRoomHoldsNoTown() {
        assertNull(town().plan(context(new SampleLand((x, z) -> 50, 62), 1, ProceduralInputs.NONE)));
        assertNull(town().plan(context(SampleLand.slope(1.5), 1, ProceduralInputs.NONE)));
        assertNull(town().setBuildings(new KList<>(piece("gone"))).plan(context(SampleLand.flat(), 1, ProceduralInputs.NONE)));
    }

    /** A town planned on every kind of land that has room for one. */
    private static void everyTown(BiConsumer<String, Town> check) {
        for (long seed = 0; seed < SEEDS; seed++) {
            Map<String, SampleLand> lands = new LinkedHashMap<>();
            lands.put("flat", SampleLand.flat());
            lands.put("slope", SampleLand.slope(0.25));
            lands.put("hills", SampleLand.hills(seed));
            lands.put("river", SampleLand.river(150, 158));
            for (Map.Entry<String, SampleLand> land : lands.entrySet()) {
                String name = land.getKey() + " " + seed;
                LayoutPlan plan = PLANS.computeIfAbsent(name, ignored -> town().plan(context(land.getValue(), Long.parseLong(name.split(" ")[1]), ProceduralInputs.NONE)));
                assertNotNull(name, plan);
                check.accept(name, new Town(plan, land.getValue(), seed));
            }
        }
    }

    private static final Map<String, LayoutPlan> PLANS = new LinkedHashMap<>();

    private record Town(LayoutPlan plan, SampleLand land, long seed) {
    }

    private static Set<Long> walked(GroundWorks ground, int fromX, int fromZ) {
        Set<Long> reached = new HashSet<>();
        ArrayDeque<Long> open = new ArrayDeque<>();
        reached.add(GroundWorks.key(fromX, fromZ));
        open.add(GroundWorks.key(fromX, fromZ));
        while (!open.isEmpty()) {
            long at = open.remove();
            for (int side = 0; side < 9; side++) {
                int x = GroundWorks.x(at) + side / 3 - 1;
                int z = GroundWorks.z(at) + side % 3 - 1;
                GroundColumn next = ground.at(x, z);
                if (next != null && next.surface().top() != null && next.fence() == null
                        && Math.abs(next.y() - ground.at(GroundWorks.x(at), GroundWorks.z(at)).y()) <= 1 && reached.add(GroundWorks.key(x, z))) {
                    open.add(GroundWorks.key(x, z));
                }
            }
        }
        return reached;
    }

    private static List<PlannedPiece> buildings(LayoutPlan plan) {
        return plan.pieces().stream().filter(piece -> BUILDINGS.contains(piece.key())).toList();
    }

    private static int paved(LayoutPlan plan) {
        int[] paved = {0};
        plan.ground().forEach((key, column) -> paved[0] += column.surface().top() != null ? 1 : 0);
        return paved[0];
    }

    private static IrisTownLayout hamlet() {
        return town().setCount(ProceduralValue.constant(5)).setRoads(ProceduralValue.constant(2)).setSquare(ProceduralValue.constant(9))
                .setBuildings(new KList<>(piece("cottage")));
    }

    static IrisTownLayout town() {
        IrisTownField field = new IrisTownField().setPlants(new IrisMaterialPalette().qclear().qadd("minecraft:wheat")).setFence(new IrisLayoutFence());
        IrisTownField orchard = new IrisTownField().setObjects(new KList<>(piece("tree")));
        KList<IrisLayoutPiece> buildings = new KList<>(piece("cottage").setWeight(4), piece("house").setWeight(3).setZone(new KList<>(0D, 0.6D)),
                piece("inn").setMin(1).setMax(1).setZone(new KList<>(0D, 0.3D)), piece("smithy").setMin(1).setMax(1), piece("chapel").setMin(1).setMax(1).setZone(new KList<>(0D, 0.4D)));
        return new IrisTownLayout().setBuildings(buildings).setCount(ProceduralValue.constant(32)).setCenter(new KList<>(piece("well")))
                .setFields(new KList<>(field, orchard)).setGardens(new KList<>(new IrisTownField().setFence(new IrisLayoutFence())))
                .setFurniture(new KList<>(piece("lamp"), piece("bench"), piece("stall").setMax(2)));
    }

    private static IrisLayoutPiece piece(String object) {
        return new IrisLayoutPiece().setPlace(new KList<>(object));
    }

    static LayoutContext context(LayoutTerrain land, long seed, ProceduralInputs style) {
        return new LayoutContext(null, 100, land.ground(100, -60) + 1, -60, RADIUS, seed, false, style, land, PIECES);
    }

    private static String described(LayoutPlan plan) {
        if (plan == null) {
            return "none";
        }
        List<String> lines = new ArrayList<>();
        plan.pieces().forEach(piece -> lines.add(piece.toString()));
        plan.ground().forEach((key, column) -> lines.add(key + " " + column.y() + " " + column.kind() + " " + (column.surface().top() == null) + (column.fence() == null)));
        lines.sort(null);
        return String.join("\n", lines);
    }
}
