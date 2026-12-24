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
import art.arcane.iris.generation.procedural.ProceduralInputs;
import art.arcane.iris.generation.terrain.IrisMaterialPalette;
import art.arcane.volmlib.util.collection.KList;
import it.unimi.dsi.fastutil.ints.IntOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongArrayFIFOQueue;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.OptionalDouble;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

public class WallPlannerTest {
    private static final int RADIUS = 80;
    private static final LayoutBounds REACH = new LayoutBounds(-RADIUS, -RADIUS, RADIUS, RADIUS);
    private static final SamplePieces PIECES = new SamplePieces().with("hut", 3, 3, 4).with("keeptower", 9, 9, 16).with("gatehouse", 15, 9, 12);
    private static final LongOpenHashSet NOTHING = new LongOpenHashSet();
    private static final List<WallCorner> CORNERS = List.of(new WallCorner(-34, -30), new WallCorner(34, -30), new WallCorner(34, 30), new WallCorner(-34, 30));
    private static final WallGate GATE = new WallGate(-12, -30, BlockFace.NORTH);
    private static final String FLOOR_BLOCK = "minecraft:smooth_stone";
    private static final String DECK_BLOCK = "minecraft:birch_planks";
    private static final IrisMaterialPalette FLOOR = new IrisMaterialPalette().qclear().qadd(FLOOR_BLOCK);

    @Test
    public void theSameSeedRaisesTheSameWall() {
        for (WallKind kind : WallKind.values()) {
            IrisLayoutWall settings = new IrisLayoutWall().setKind(kind).setMoat(new IrisWallMoat());

            assertEquals(BuiltPlan.described(raise(settings, SampleLand.hills(4), 9, 0.4).plan()),
                    BuiltPlan.described(raise(settings, SampleLand.hills(4), 9, 0.4).plan()));
            assertNotEquals(BuiltPlan.described(raise(settings, SampleLand.hills(4), 9, 0.4).plan()),
                    BuiltPlan.described(raise(settings, SampleLand.hills(4), 10, 0.4).plan()));
        }
    }

    @Test
    public void nobodyGetsInButThroughTheGate() {
        for (long seed = 0; seed < 24; seed++) {
            for (IrisLayoutWall settings : settings()) {
                SampleLand land = land(seed);
                Raised raised = raise(settings, land, seed, 0);
                BuiltPlan built = new BuiltPlan(raised.plan(), land);
                WallGate gate = raised.gates().getFirst();
                WallCorner outside = raised.wall().outside(gate);
                WallCorner inside = raised.wall().inside(gate);
                String wall = seed + " " + settings.getKind() + " " + settings.getTowers().getShape();

                assertTrue("the gate lets one through " + wall, built.leads(outside, inside, REACH, NOTHING));
                LongOpenHashSet shut = new LongOpenHashSet();
                for (int sideways = -1; sideways <= 1; sideways++) {
                    shut.add(GroundWorks.key(gate.columnX(0, sideways), gate.columnZ(0, sideways)));
                }
                assertFalse("the wall is closed " + wall, built.falls(outside, REACH, shut).contains(GroundWorks.key(inside.x(), inside.z())));
            }
        }
    }

    @Test
    public void aBankOutsideNeverLeadsOntoTheWall() {
        LongOpenHashSet shut = new LongOpenHashSet();
        for (int sideways = -1; sideways <= 1; sideways++) {
            shut.add(GroundWorks.key(GATE.columnX(0, sideways), GATE.columnZ(0, sideways)));
        }
        for (int bank = 1; bank <= 7; bank++) {
            for (double steepness : new double[]{0.5, 1, 2, 3}) {
                for (IrisLayoutWall settings : settings()) {
                    int high = bank;
                    SampleLand land = new SampleLand((x, z) -> 70 + (int) Math.round(Math.clamp((x - 34) * steepness, 0, high * Math.clamp((z + 30) / 40D, 0, 1))), SampleLand.DRY_LEVEL);
                    Raised raised = raise(settings.setHeight(4).setMoat(null), land, bank, 0, CORNERS, GATE, null);
                    WallCorner inside = raised.wall().inside(GATE);
                    LongOpenHashSet reached = new BuiltPlan(raised.plan(), land).falls(raised.wall().outside(GATE), REACH, shut);

                    assertFalse("over a bank of " + bank + " by " + steepness + " " + settings.getKind() + " " + settings.getThickness(),
                            reached.contains(GroundWorks.key(inside.x(), inside.z())));
                }
            }
        }
    }

    @Test
    public void aBankOutsideNeverCostsASiteItsWall() {
        IrisLayoutWall settings = new IrisLayoutWall().setFloor(FLOOR);
        for (int seed = 0; seed < 30; seed++) {
            SampleLand open = SampleLand.foothills(seed);
            SampleLand banked = new SampleLand((x, z) -> open.ground(x, z) + (Math.max(Math.abs(x) - 34, Math.abs(z) - 30) >= 5 && x > z ? 14 : 0), SampleLand.DRY_LEVEL);
            LayoutContext context = new LayoutContext(null, 0, 71, 0, RADIUS, seed, false, ProceduralInputs.NONE, banked, PIECES);
            LayoutDraft draft = new LayoutDraft(context);
            WallPlanner wall = new WallPlanner(context, draft, settings, CORNERS, List.of(GATE), (x, z) -> false);

            assertFalse("seed " + seed, wall.isTooTall());
            draft.place("hut", PIECES.size("hut"), 0, banked.ground(0, 0) + 1, 0, BlockFace.SOUTH, ProceduralInputs.NONE, 1);
            wall.raise();

            int tallest = new BuiltPlan(draft.finish(), banked).tallestFace(FLOOR_BLOCK);
            assertTrue("seed " + seed + " has a face of " + tallest, tallest <= WallPlanner.limit(settings) + 1);
        }
    }

    @Test
    public void nothingFloatsHoweverWorn() {
        for (long seed = 0; seed < 24; seed++) {
            for (IrisLayoutWall settings : settings()) {
                SampleLand land = land(seed);
                for (double decay : new double[]{0, 0.3, 0.6, 1}) {
                    LayoutPlan plan = raise(settings, land, seed, decay).plan();
                    List<String> floating = new BuiltPlan(plan, land).floating();
                    assertTrue(seed + " " + settings + " at " + decay + ": " + floating.size() + " like " + floating.stream().limit(5).toList(), floating.isEmpty());
                }
            }
        }
    }

    @Test
    public void everyRungHangsOnAWall() {
        for (long seed = 0; seed < 24; seed++) {
            for (IrisLayoutWall settings : settings()) {
                SampleLand land = land(seed);
                for (double decay : new double[]{0, 0.3, 0.6, 1}) {
                    LayoutPlan plan = raise(settings, land, seed, decay).plan();

                    assertEquals(seed + " " + settings.getKind() + " " + settings.getTowers().getShape() + " at " + decay, List.of(), new BuiltPlan(plan, land).looseRungs());
                }
            }
        }
    }

    @Test
    public void theWallStandsOnTheGroundAllAround() {
        for (long seed = 0; seed < 24; seed++) {
            SampleLand land = land(seed);
            Raised raised = raise(new IrisLayoutWall(), land, seed, 0);
            BuiltPlan built = new BuiltPlan(raised.plan(), land);
            WallLine line = new WallTrace(context(land, seed, 0), new IrisLayoutWall(), raised.corners(), raised.gates(), (x, z) -> false, NOTHING, WallPlaces.Lead.SQUARE).line();
            WallGate gate = raised.gates().getFirst();
            for (int step = 0; step < line.length(); step++) {
                int x = line.x(step);
                int z = line.z(step);
                if (Math.abs(gate.sideways(x, z)) > 5) {
                    assertTrue(seed + " no masonry at " + x + "," + z, isWalled(built, x, z));
                }
            }
        }
    }

    /** Whether masonry stands on the ground on or right beside a place on the line. */
    private static boolean isWalled(BuiltPlan built, int x, int z) {
        for (int besideX = x - 1; besideX <= x + 1; besideX++) {
            for (int besideZ = z - 1; besideZ <= z + 1; besideZ++) {
                int ground = built.ground(besideX, besideZ);
                if (built.isRaised(besideX, ground + 1, besideZ) && built.isRaised(besideX, ground + 3, besideZ) && built.top(besideX, besideZ) >= ground + 5) {
                    return true;
                }
            }
        }
        return false;
    }

    @Test
    public void nothingLeavesTheReach() {
        for (long seed = 0; seed < 12; seed++) {
            for (IrisLayoutWall settings : settings()) {
                assertTrue(REACH.contains(raise(settings, land(seed), seed, 0.5).plan().bounds()));
            }
        }
    }

    @Test
    public void whatIsBuiltWasSpokenFor() {
        for (IrisLayoutWall settings : settings()) {
            Raised raised = raise(settings.setStairs(false), SampleLand.hills(2), 2, 0);
            raised.plan().ground().forEachRaised((key, runs) -> {
                int x = GroundWorks.x(key);
                int z = GroundWorks.z(key);
                assertTrue(settings.getKind() + " at " + x + "," + z, raised.wall().takes(new LayoutBounds(x, z, x, z)));
            });
        }
    }

    @Test
    public void stairsLeadUpToTheWalk() {
        for (WallKind kind : WallKind.values()) {
            SampleLand land = SampleLand.flat();
            Raised raised = raise(new IrisLayoutWall().setKind(kind), land, 3, 0);
            BuiltPlan built = new BuiltPlan(raised.plan(), land);

            LongOpenHashSet reached = built.reached(raised.wall().inside(raised.gates().getFirst()), REACH, NOTHING);

            assertTrue(kind + " walk", reached.longStream().anyMatch(place -> (int) (place & 0xFFF) - 2_048 == 70 + new IrisLayoutWall().getHeight()));
        }
    }

    @Test
    public void everyTowerAndEveryWalkIsReachedFromTheGate() {
        for (long seed = 0; seed < 24; seed++) {
            for (IrisLayoutWall settings : settings()) {
                if (settings.getThickness() == 1) {
                    continue;
                }
                SampleLand land = land(seed);
                Raised raised = raise(settings.setFloor(FLOOR), land, seed, 0);
                BuiltPlan built = new BuiltPlan(raised.plan(), land);
                String wall = seed + " " + settings.getKind() + " " + settings.getThickness() + " " + settings.getTowers().getShape();

                LongOpenHashSet reached = built.reached(raised.wall().inside(raised.gates().getFirst()), REACH, NOTHING);

                List<String> missed = built.unreached(reached, FLOOR_BLOCK);
                assertTrue(wall + ": " + missed.size() + " like " + missed.stream().limit(5).toList(), missed.isEmpty());
                List<String> gaps = built.drops(reached, FLOOR_BLOCK).stream().filter(column -> !raised.wall().isBehind(column.x(), column.z())).map(WallCorner::toString).toList();
                assertTrue(wall + " is open to the outside at " + gaps, gaps.isEmpty());
            }
        }
    }

    @Test
    public void aWalkHasAWayUpHoweverHighAndShortItsSidesAre() {
        for (int height = 5; height <= 13; height++) {
            for (int half = 14; half <= 26; half += 3) {
                for (WallKind kind : WallKind.values()) {
                    IrisLayoutWall settings = new IrisLayoutWall().setKind(kind).setHeight(height).setFloor(FLOOR);
                    settings.getTowers().setSpacing(16);
                    SampleLand land = half % 2 == 0 ? SampleLand.flat() : SampleLand.slope(0.3);
                    int cut = half / 2;
                    List<WallCorner> corners = List.of(new WallCorner(-cut, -half), new WallCorner(cut, -half), new WallCorner(half, -cut), new WallCorner(half, cut),
                            new WallCorner(cut, half), new WallCorner(-cut, half), new WallCorner(-half, cut), new WallCorner(-half, -cut));
                    Raised raised = raise(settings, land, height, 0, corners, new WallGate(0, -half, BlockFace.NORTH), null);
                    BuiltPlan built = new BuiltPlan(raised.plan(), land);

                    List<String> missed = built.unreached(built.reached(raised.wall().inside(raised.gates().getFirst()), REACH, NOTHING), FLOOR_BLOCK);

                    assertTrue(kind + " " + height + " high, " + half + " wide: " + missed.size() + " like " + missed.stream().limit(5).toList(), missed.isEmpty());
                }
            }
        }
    }

    @Test
    public void oneWalksFromAGateIntoTheTowersRightBesideIt() {
        for (int tenths = 2; tenths <= 6; tenths++) {
            double rise = tenths / 10D;
            for (int half = 11; half <= 16; half++) {
                SampleLand valley = new SampleLand((x, z) -> 70 + (int) Math.round(Math.abs(x) * rise), SampleLand.DRY_LEVEL);
                List<WallCorner> corners = List.of(new WallCorner(-half, -30), new WallCorner(half, -30), new WallCorner(half, 30), new WallCorner(-half, 30));
                Raised raised = raise(new IrisLayoutWall().setFloor(FLOOR), valley, 0, 0, corners, new WallGate(0, -30, BlockFace.NORTH), null);
                BuiltPlan built = new BuiltPlan(raised.plan(), valley);

                List<String> missed = built.unreached(built.reached(raised.wall().inside(raised.gates().getFirst()), REACH, NOTHING), FLOOR_BLOCK);

                assertTrue(half + " wide in a valley of " + rise + ": " + missed.size() + " like " + missed.stream().limit(5).toList(), missed.isEmpty());
            }
        }
    }

    @Test
    public void aGateAtASharpCornerHasTheWallRunBackAlongIt() {
        WallLine line = new WallLine(List.of(new WallCorner(-8, -28), new WallCorner(0, 3), new WallCorner(35, 3), new WallCorner(35, 40), new WallCorner(-40, 40), new WallCorner(-40, -28)));

        assertFalse(WallPlaces.runsOn(line, 0, new WallGate(0, 0, BlockFace.EAST), 9));
        assertTrue(WallPlaces.runsOn(line, 1, new WallGate(17, 3, BlockFace.NORTH), 9));
    }

    @Test
    public void aSlantedSideIsNotBentAcrossAHouse() {
        List<WallCorner> corners = List.of(new WallCorner(-34, -30), new WallCorner(34, -30), new WallCorner(34, 24), new WallCorner(-34, 40));
        LayoutBounds house = new LayoutBounds(-28, 22, -18, 30);
        SampleLand pond = new SampleLand((x, z) -> Math.hypot(x - 14, z - 42) < 9 ? 60 : 70, 66);
        LayoutContext context = new LayoutContext(null, 0, 71, 0, RADIUS, 0, false, ProceduralInputs.NONE, pond, PIECES);

        WallPlanner wall = new WallPlanner(context, new LayoutDraft(context), new IrisLayoutWall(), corners, List.of(GATE), (x, z) -> house.contains(x, z));

        assertTrue("the house stands behind the wall", wall.isBehind(house.minX(), house.maxZ()) && wall.isBehind(house.maxX(), house.maxZ()));
        assertFalse("the wall runs through the house", wall.takes(house));
    }

    @Test
    public void theWallStandsOverTheYardBehindIt() {
        for (long seed = 0; seed < 24; seed++) {
            for (IrisLayoutWall settings : settings()) {
                SampleLand land = SampleLand.slope(0.2 + 0.02 * seed);
                Raised raised = raise(settings.setHeight(4), land, seed, 0, CORNERS, GATE, new LayoutBounds(-31, -6, -24, 4));
                BuiltPlan built = new BuiltPlan(raised.plan(), land);
                WallLine line = new WallLine(CORNERS);
                for (int step = 0; step < line.length(); step++) {
                    int side = line.side(step);
                    for (int back = 1; back <= 3; back++) {
                        int x = (int) Math.round(line.x(step) - line.outX(side) * (settings.getThickness() / 2 + back));
                        int z = (int) Math.round(line.z(step) - line.outZ(side) * (settings.getThickness() / 2 + back));
                        if (raised.wall().isInside(x, z)) {
                            assertTrue(seed + " " + settings.getKind() + " " + settings.getThickness() + " the yard at " + x + "," + z + " is " + built.ground(x, z) + ", the wall "
                                    + built.top(line.x(step), line.z(step)), built.top(line.x(step), line.z(step)) >= built.ground(x, z) + 2);
                        }
                    }
                }
            }
        }
    }

    @Test
    public void aWideRiverEndsTheWallAtTowers() {
        SampleLand land = SampleLand.river(8, 20);

        Raised raised = raise(new IrisLayoutWall(), land, 4, 0);

        BuiltPlan built = new BuiltPlan(raised.plan(), land);
        raised.plan().ground().forEachRaised((key, runs) -> assertFalse("nothing wades", land.isWater(GroundWorks.x(key), GroundWorks.z(key))));
        for (int bank : new int[]{8 - 5, 20 + 5}) {
            for (int z : new int[]{-30, 30}) {
                assertTrue("a tower at " + bank + "," + z, built.top(bank, z) > 70 + new IrisLayoutWall().getHeight() + 3);
            }
        }
        assertTrue(built.floating().isEmpty());
    }

    @Test
    public void aGorgeEndsTheWallAtTowers() {
        SampleLand land = new SampleLand((x, z) -> x >= 8 && x <= 16 ? 20 : 70, SampleLand.DRY_LEVEL);
        LayoutContext context = new LayoutContext(null, 0, 71, 0, RADIUS, 4, false, ProceduralInputs.NONE, land, PIECES);
        LayoutDraft draft = new LayoutDraft(context);
        WallPlanner wall = new WallPlanner(context, draft, new IrisLayoutWall().setFloor(FLOOR), CORNERS, List.of(GATE), (x, z) -> false);

        assertTrue(wall.isTooTall());
        assertTrue(wall.endAtCliffs());
        draft.place("hut", PIECES.size("hut"), -20, 71, 0, BlockFace.SOUTH, ProceduralInputs.NONE, 1);
        wall.raise();

        BuiltPlan built = new BuiltPlan(draft.finish(), land);
        assertFalse(wall.isTooTall());
        assertTrue("a face of " + built.tallestFace(FLOOR_BLOCK), built.tallestFace(FLOOR_BLOCK) <= 17);
        for (int[] ends : new int[][]{{0, 7}, {17, 24}}) {
            for (int z : new int[]{-30, 30}) {
                int highest = 0;
                for (int x = ends[0]; x <= ends[1]; x++) {
                    highest = Math.max(highest, built.top(x, z));
                }
                assertTrue("a tower between " + ends[0] + " and " + ends[1] + " at " + z, highest > 70 + new IrisLayoutWall().getHeight() + 3);
            }
        }
        assertTrue(built.floating().isEmpty());
    }

    @Test
    public void aWallThatEndsAtTheCliffsIsNowhereTooTall() {
        int ended = 0;
        for (int seed = 0; seed < 40; seed++) {
            double turn = seed * 0.37;
            int slope = 1 + seed % 6;
            SampleLand land = new SampleLand((x, z) -> 70 - (int) Math.clamp(slope * (x * Math.cos(turn) + z * Math.sin(turn) - 12), 0, 22), SampleLand.DRY_LEVEL);
            LayoutContext context = new LayoutContext(null, 0, 71, 0, RADIUS, seed, false, ProceduralInputs.NONE, land, PIECES);
            WallPlanner wall = new WallPlanner(context, new LayoutDraft(context), new IrisLayoutWall(), CORNERS, List.of(GATE), (x, z) -> false);
            if (wall.isTooTall() && wall.endAtCliffs()) {
                ended++;
                assertFalse("seed " + seed, wall.isTooTall());
            }
        }
        assertTrue("ended " + ended, ended >= 5);
    }

    @Test
    public void aNarrowGapAtACliffIsClosedBetweenItsTowers() {
        int ended = 0;
        for (int seed = 0; seed < 40; seed++) {
            double turn = seed * 0.37;
            SampleLand land = new SampleLand((x, z) -> 70 - (int) Math.clamp(6 * (x * Math.cos(turn) + z * Math.sin(turn) - 12), 0, 14), SampleLand.DRY_LEVEL);
            LayoutContext context = new LayoutContext(null, 0, 71, 0, RADIUS, seed, false, ProceduralInputs.NONE, land, PIECES);
            LayoutDraft draft = new LayoutDraft(context);
            WallPlanner wall = new WallPlanner(context, draft, new IrisLayoutWall(), CORNERS, List.of(GATE), (x, z) -> false);
            if (!wall.isTooTall() || !wall.endAtCliffs()) {
                continue;
            }
            draft.place("hut", PIECES.size("hut"), 0, land.ground(0, 0) + 1, 0, BlockFace.SOUTH, ProceduralInputs.NONE, 1);
            wall.raise();
            LayoutPlan plan = draft.finish();
            assertEquals("seed " + seed, List.of(), new BuiltPlan(plan, land).floating().stream().limit(5).toList());
            assertTrue("seed " + seed + " is open", isRound(barred(plan), land, wall));
            ended++;
        }
        assertTrue("ended " + ended, ended >= 20);
    }

    /** The columns nobody walks over: those with masonry over the ground, and the way through the gate. */
    private static LongOpenHashSet barred(LayoutPlan plan) {
        LongOpenHashSet barred = new LongOpenHashSet();
        plan.ground().forEachRaised((key, runs) -> {
            if (runs.stream().anyMatch(run -> run.to() > plan.ground().at(GroundWorks.x(key), GroundWorks.z(key)).y() + 2)) {
                barred.add(key.longValue());
            }
        });
        for (int x = GATE.x() - 6; x <= GATE.x() + 6; x++) {
            barred.add(GroundWorks.key(x, GATE.z()));
        }
        return barred;
    }

    @Test
    public void aWallAcrossLandThatFallsAwayUnderAllOfItIsTooTall() {
        SampleLand land = SampleLand.slope(3);
        LayoutContext context = new LayoutContext(null, 0, 71, 0, RADIUS, 4, false, ProceduralInputs.NONE, land, PIECES);

        WallPlanner wall = new WallPlanner(context, new LayoutDraft(context), new IrisLayoutWall(), CORNERS, List.of(GATE), (x, z) -> false);

        assertTrue(wall.isTooTall());
        assertFalse(wall.endAtCliffs());
    }

    @Test
    public void aYardCutIntoAHillLeavesItsWallTooTallFromInside() {
        LayoutContext context = new LayoutContext(null, 0, 71, 0, RADIUS, 4, false, ProceduralInputs.NONE, SampleLand.flat(), PIECES);
        for (int cut : new int[]{4, 24}) {
            LayoutDraft draft = new LayoutDraft(context);
            WallPlanner wall = new WallPlanner(context, draft, new IrisLayoutWall(), CORNERS, List.of(GATE), (x, z) -> false);
            for (int x = -34; x <= 34; x++) {
                for (int z = -30; z <= 30; z++) {
                    if (wall.isInside(x, z)) {
                        draft.shape(x, z, new GroundColumn(70 - cut, GroundColumn.Kind.GROUND, GroundSurface.BARE, 6));
                    }
                }
            }

            assertEquals(cut + " deep", cut > 10, wall.isTooTall());
        }
    }

    @Test
    public void aGateBesideTheRiverStandsInItsWall() {
        for (int side = -1; side <= 1; side += 2) {
            SampleLand land = SampleLand.river(Math.min(20 * side, 32 * side), Math.max(20 * side, 32 * side));
            List<WallCorner> corners = List.of(new WallCorner(-50, -30), new WallCorner(50, -30), new WallCorner(50, 30), new WallCorner(-50, 30));
            LayoutContext context = new LayoutContext(null, 0, land.ground(0, 0) + 1, 0, RADIUS, 1, false, ProceduralInputs.NONE, land, PIECES);
            LayoutDraft draft = new LayoutDraft(context);
            WallGate gate = new WallGate(10 * side, -30, BlockFace.NORTH);
            WallPlanner wall = new WallPlanner(context, draft, new IrisLayoutWall(), corners, List.of(gate), (x, z) -> false);
            draft.place("hut", PIECES.size("hut"), 0, land.ground(0, 0) + 1, 0, BlockFace.SOUTH, ProceduralInputs.NONE, 1);
            wall.raise();
            BuiltPlan built = new BuiltPlan(draft.finish(), land);

            assertEquals(List.of(gate), wall.gates());
            for (int x = -16; x <= 16; x++) {
                assertTrue("no masonry at " + x, Math.abs(x - gate.x()) <= 1 || built.isRaised(x, 71, -30));
            }
        }
    }

    @Test
    public void aNarrowStreamIsCrossedOnAnArch() {
        SampleLand land = SampleLand.river(9, 12);

        Raised raised = raise(new IrisLayoutWall(), land, 5, 0);

        BuiltPlan built = new BuiltPlan(raised.plan(), land);
        for (int x = 9; x <= 12; x++) {
            assertFalse("open over the water", built.isRaised(x, land.waterLevel() + 1, -30));
            assertTrue("closed above it", built.isRaised(x, 75, -30));
        }
        assertTrue(built.floating().isEmpty());
    }

    @Test
    public void decayOpensGapsThatRubbleSlopesInto() {
        int breached = 0;
        for (long seed = 0; seed < 20; seed++) {
            SampleLand land = SampleLand.hills(seed);
            Raised worn = raise(new IrisLayoutWall(), land, seed, 0.6);
            Raised intact = raise(new IrisLayoutWall(), land, seed, 0);
            BuiltPlan built = new BuiltPlan(worn.plan(), land);
            WallGate gate = worn.gates().getFirst();

            assertTrue("the gate stays open", built.leads(worn.wall().outside(gate), worn.wall().inside(gate), REACH, NOTHING));
            LongOpenHashSet shut = new LongOpenHashSet();
            for (int sideways = -1; sideways <= 1; sideways++) {
                shut.add(GroundWorks.key(gate.columnX(0, sideways), gate.columnZ(0, sideways)));
            }
            breached += built.leads(worn.wall().outside(gate), worn.wall().inside(gate), REACH, shut) ? 1 : 0;
            assertTrue(blocks(worn.plan()) < blocks(intact.plan()));
        }
        assertTrue("breached " + breached, breached >= 14);
    }

    @Test
    public void aWornWallFallsInStretches() {
        for (long seed = 0; seed < 20; seed++) {
            BuiltPlan built = new BuiltPlan(raise(new IrisLayoutWall(), SampleLand.flat(), seed, 0.6).plan(), SampleLand.flat());
            int spikes = 0;
            for (int x = REACH.minX(); x <= REACH.maxX(); x++) {
                for (int z = REACH.minZ(); z <= REACH.maxZ(); z++) {
                    int beside = Integer.MIN_VALUE;
                    for (int side = 0; side < 9; side++) {
                        beside = side == 4 ? beside : Math.max(beside, built.top(x + side / 3 - 1, z + side % 3 - 1));
                    }
                    spikes += built.top(x, z) >= beside + 3 ? 1 : 0;
                }
            }
            assertTrue(seed + " has " + spikes + " single columns", spikes <= 1);

            int stretches = 1;
            int standing = 0;
            for (int x = -20; x <= 20; x++) {
                int here = built.top(x, 30);
                stretches += x > -20 && Math.abs(here - built.top(x - 1, 30)) > 1 ? 1 : 0;
                standing += here > 74 ? 1 : 0;
            }
            assertTrue(seed + " breaks " + stretches + " times over 41 blocks", stretches <= 14);
            assertTrue(seed + " leaves scraps of " + standing, standing <= 1 || standing >= 4 || seed % 2 != 0);
        }
    }

    @Test
    public void aBrokenTowerLosesOneSide() {
        int broken = 0;
        for (long seed = 0; seed < 40; seed += 2) {
            BuiltPlan built = new BuiltPlan(raise(new IrisLayoutWall(), SampleLand.flat(), seed, 0.6).plan(), SampleLand.flat());
            for (int cornerX : new int[]{-34, 34}) {
                WallTower tower = new WallTower(cornerX, 30, new IrisWallTowers().widestRadius(), new IrisWallTowers().highestRise(), true, BlockFace.NORTH);
                List<WallCorner> ring = new ArrayList<>();
                for (int x = tower.plot().minX(); x <= tower.plot().maxX(); x++) {
                    for (int z = tower.plot().minZ(); z <= tower.plot().maxZ(); z++) {
                        if (tower.isRing(x, z)) {
                            ring.add(new WallCorner(x, z));
                        }
                    }
                }
                ring.sort(java.util.Comparator.comparingDouble(column -> Math.atan2(column.z() - tower.z(), column.x() - tower.x())));
                int crown = 70 + new IrisLayoutWall().getHeight() + new IrisWallTowers().highestRise();
                int breaks = 0;
                int fallen = 0;
                for (int index = 0; index < ring.size(); index++) {
                    boolean down = true;
                    for (int along = 0; along < 3; along++) {
                        WallCorner column = ring.get((index + along) % ring.size());
                        down &= built.top(column.x(), column.z()) < crown - 3;
                    }
                    WallCorner before = ring.get(Math.floorMod(index - 1, ring.size()));
                    breaks += down && built.top(before.x(), before.z()) >= crown - 3 ? 1 : 0;
                    fallen += built.top(ring.get(index).x(), ring.get(index).z()) < crown - 3 ? 1 : 0;
                }
                assertTrue(seed + " is broken in " + breaks + " places", breaks <= 1);
                broken += fallen > 0 && fallen < ring.size() ? 1 : 0;
            }
        }
        assertTrue("half broken towers " + broken, broken >= 8);
    }

    /** Cut into the ground or banked up, or else there is none at all. */
    @Test
    public void aMoatIsOneRingAtOneLevel() {
        int ringed = 0;
        int bare = 0;
        for (long seed = 0; seed < 24; seed++) {
            for (SampleLand land : List.of(SampleLand.slope(0.02 * seed), SampleLand.hills(seed), SampleLand.river(38, 46))) {
                for (boolean isWater : new boolean[]{true, false}) {
                    Raised raised = raise(new IrisLayoutWall().setMoat(new IrisWallMoat().setWet(isWater)), land, seed, seed % 4 == 3 ? 0.5 : 0);
                    BuiltPlan built = new BuiltPlan(raised.plan(), land);
                    IntOpenHashSet levels = new IntOpenHashSet();
                    LongOpenHashSet ring = new LongOpenHashSet();
                    raised.plan().ground().forEachRaised((key, runs) -> runs.stream().filter(run -> run.blocks().getPalette().getFirst().getBlock().contains("water")).forEach(run -> {
                        levels.add(run.to());
                        ring.add(key.longValue());
                    }));
                    String place = seed + " " + land + " " + levels;
                    assertTrue(place, levels.size() <= 1);
                    assertEquals(place, List.of(), built.leaks());
                    if (isWater && !ring.isEmpty()) {
                        ringed++;
                        assertTrue(place + " is not closed", isRound(ring, land, raised.wall()));
                    } else {
                        bare += isWater ? 1 : 0;
                    }
                }
            }
        }
        assertTrue("ringed " + ringed + ", without one " + bare, ringed >= 16 && bare >= 16);
    }

    /** Whether the water lies between the wall and all of the land outside. */
    private static boolean isRound(LongOpenHashSet water, SampleLand land, WallPlanner wall) {
        LongOpenHashSet seen = new LongOpenHashSet();
        LongArrayFIFOQueue next = new LongArrayFIFOQueue();
        next.enqueue(GroundWorks.key(-RADIUS, -RADIUS));
        while (!next.isEmpty()) {
            long at = next.dequeueLong();
            for (int[] side : WallDrawing.SIDES) {
                int x = GroundWorks.x(at) + side[0];
                int z = GroundWorks.z(at) + side[1];
                long key = GroundWorks.key(x, z);
                if (REACH.contains(x, z) && !water.contains(key) && !land.isWater(x, z) && seen.add(key)) {
                    if (wall.isBehind(x, z)) {
                        return false;
                    }
                    next.enqueue(key);
                }
            }
        }
        return true;
    }

    @Test
    public void landTooSteepForAMoatIsLeftAsItIs() {
        for (boolean water : new boolean[]{true, false}) {
            SampleLand land = SampleLand.slope(1.1);
            Raised raised = raise(new IrisLayoutWall().setMoat(new IrisWallMoat().setWet(water)), land, 2, 0);
            int[] dug = {0};
            raised.plan().ground().forEach((key, column) -> {
                boolean beside = Math.abs(GroundWorks.x(key) - GATE.x()) < 10 && GroundWorks.z(key) < GATE.z() + 9;
                dug[0] += !beside && column.y() < land.ground(GroundWorks.x(key), GroundWorks.z(key)) ? 1 : 0;
            });
            assertEquals(0, dug[0]);
        }
    }

    @Test
    public void aMoatHoldsTheFluidOfItsSettings() {
        IrisWallMoat moat = new IrisWallMoat()
                .setFluid(new IrisMaterialPalette().qclear().qadd("minecraft:lava"))
                .setBed(new IrisMaterialPalette().qclear().qadd("minecraft:blackstone"));
        int[] filled = {0};
        Raised raised = raise(new IrisLayoutWall().setMoat(moat), SampleLand.slope(0), 1, 0);
        raised.plan().ground().forEachRaised((key, runs) -> runs.forEach(run -> {
            String block = run.blocks().getPalette().getFirst().getBlock();
            assertFalse(block, block.contains("water"));
            if (block.contains("lava")) {
                filled[0]++;
                assertSame(moat.getBed(), raised.plan().ground().at(GroundWorks.x(key), GroundWorks.z(key)).surface().top());
            }
        }));
        assertTrue(filled[0] > 0);
    }

    @Test
    public void aMoatNeverRunsOutBesideARiver() {
        for (long seed = 0; seed < 6; seed++) {
            for (SampleLand land : List.of(SampleLand.river(8, 20), SampleLand.river(38, 46), SampleLand.river(9, 12))) {
                assertEquals(List.of(), new BuiltPlan(raise(new IrisLayoutWall().setMoat(new IrisWallMoat()), land, seed, 0).plan(), land).leaks());
            }
        }
    }

    @Test
    public void softenedLandStillHoldsTheMoat() {
        int moats = 0;
        for (long seed = 0; seed < 24; seed++) {
            SampleLand land = land(seed);
            LayoutContext context = context(land, seed, 0);
            LayoutDraft draft = new LayoutDraft(context);
            draft.place("hut", PIECES.size("hut"), 0, land.ground(0, 0) + 1, 0, BlockFace.SOUTH, ProceduralInputs.NONE, 1);
            new WallPlanner(context, draft, new IrisLayoutWall().setMoat(new IrisWallMoat()), CORNERS, List.of(GATE), (x, z) -> false).raise();
            draft.soften(LayoutDraft.SOFTEN_REACH);
            LayoutPlan plan = draft.finish();
            moats += moat(plan).isEmpty() ? 0 : 1;
            assertEquals(seed + " leaks", List.of(), new BuiltPlan(plan, land).leaks());
        }
        assertTrue("moats " + moats, moats >= 8);
    }

    @Test
    public void aMoatHoldsItsWaterAndIsBridgedAtTheGate() {
        for (long seed = 0; seed < 24; seed++) {
            SampleLand land = land(seed);
            Raised raised = raise(new IrisLayoutWall().setMoat(new IrisWallMoat()), land, seed, 0);
            BuiltPlan built = new BuiltPlan(raised.plan(), land);
            WallGate gate = raised.gates().getFirst();

            assertEquals(seed + " leaks", List.of(), built.leaks());
            assertTrue(seed + " bridge", built.leads(raised.wall().outside(gate), raised.wall().inside(gate), REACH, NOTHING));
        }
    }

    @Test
    public void aRoadCrossesTheMoatOnOneLevelDeck() {
        IrisLayoutWall settings = new IrisLayoutWall().setMoat(new IrisWallMoat().setBridge(new IrisMaterialPalette().qclear().qadd(DECK_BLOCK)));
        settings.getGates().setWidth(5);
        int moats = 0;
        for (long seed = 0; seed < 24; seed++) {
            SampleLand land = seed % 2 == 0 ? land(seed / 2) : SampleLand.slope(0.01 * seed);
            Raised raised = raise(settings, land, seed, seed % 4 == 3 ? 0.5 : 0);
            BuiltPlan built = new BuiltPlan(raised.plan(), land);
            WallGate gate = raised.gates().getFirst();
            WallCorner outside = raised.wall().outside(gate);
            int road = built.ground(gate.x(), gate.z());
            int bridged = 0;
            for (int ahead = 1; ahead <= gate.ahead(outside.x(), outside.z()); ahead++) {
                int planks = 0;
                for (int sideways = GateDrawing.first(settings); sideways <= GateDrawing.last(settings); sideways++) {
                    int x = gate.columnX(ahead, sideways);
                    int z = gate.columnZ(ahead, sideways);
                    String place = seed + " at " + ahead + "," + sideways;
                    boolean isDeck = built.isRaised(x, road, z);
                    assertTrue(place + " is no way", isDeck || built.ground(x, z) == road && raised.plan().ground().at(x, z).surface().top() != null);
                    for (int above = road + 1; above < road + GateDrawing.opening(settings); above++) {
                        assertFalse(place + " is blocked", built.isSolid(x, above, z));
                    }
                    assertTrue(place + " is not cleared", raised.plan().ground().at(x, z).y() + raised.plan().ground().at(x, z).headroom() >= road + 4);
                    planks += isDeck || raised.plan().ground().at(x, z).surface().top().getPalette().getFirst().getBlock().equals(DECK_BLOCK) ? 1 : 0;
                }
                assertTrue(seed + " has " + planks + " planks across", planks == 0 || planks == 5);
                bridged += planks / 5;
            }
            boolean isMoated = !moat(raised.plan()).isEmpty();
            assertTrue(seed + " bridges " + bridged, isMoated ? bridged >= settings.getMoat().getWidth() : bridged == 0);
            moats += isMoated ? 1 : 0;
        }
        assertTrue("moats " + moats, moats >= 8);
    }

    /** The columns with water in the moat. */
    private static LongOpenHashSet moat(LayoutPlan plan) {
        LongOpenHashSet columns = new LongOpenHashSet();
        plan.ground().forEachRaised((key, runs) -> {
            if (runs.stream().anyMatch(run -> run.blocks().getPalette().getFirst().getBlock().contains("water"))) {
                columns.add(key.longValue());
            }
        });
        return columns;
    }

    @Test
    public void noCrownHangsOverTheWallOrItsMoat() {
        for (long seed = 0; seed < 8; seed++) {
            for (IrisLayoutWall settings : List.of(new IrisLayoutWall(), new IrisLayoutWall().setMoat(new IrisWallMoat()))) {
                Raised raised = raise(settings, SampleLand.flat(), seed, 0);
                GroundWorks ground = raised.plan().ground();
                int walk = SampleLand.flat().ground(0, 0) + settings.getHeight();
                ground.forEachRaised((key, runs) -> {
                    for (int x = GroundWorks.x(key) - 1; x <= GroundWorks.x(key) + 1; x++) {
                        for (int z = GroundWorks.z(key) - 1; z <= GroundWorks.z(key) + 1; z++) {
                            GroundColumn column = ground.at(x, z);
                            assertTrue(x + "," + z + " " + column, column != null && column.y() + column.headroom() >= walk + 12);
                        }
                    }
                });
            }
        }
    }

    @Test
    public void aGateWithoutTowersStandsOutOfItsWall() {
        IrisLayoutWall low = new IrisLayoutWall().setHeight(4).setThickness(1).setBattlements(WallBattlements.NONE).setOverhang(false);
        low.getTowers().setShape(WallTowerShape.NONE);
        IrisLayoutWall walked = new IrisLayoutWall();
        walked.getGates().setFlanked(false);
        for (IrisLayoutWall settings : List.of(low, walked, new IrisLayoutWall().setKind(WallKind.PALISADE).setHeight(4))) {
            for (long seed = 0; seed < 12; seed++) {
                Raised raised = raise(settings, land(seed), seed, 0);
                BuiltPlan built = new BuiltPlan(raised.plan(), land(seed));
                WallGate gate = raised.gates().getFirst();
                int road = built.ground(gate.x(), gate.z());
                int front = GateDrawing.front(settings);
                String place = settings.getKind() + " " + settings.getThickness() + " " + seed;
                for (int sideways = GateDrawing.first(settings) - 1; sideways <= GateDrawing.last(settings) + 1; sideways++) {
                    boolean isPost = sideways < GateDrawing.first(settings) || sideways > GateDrawing.last(settings);
                    int x = gate.columnX(front, sideways);
                    int z = gate.columnZ(front, sideways);
                    for (int y = road + 1; y <= road + 3; y++) {
                        assertEquals(place + " at " + sideways + "," + (y - road), isPost, built.isSolid(x, y, z));
                    }
                    assertTrue(place + " has nothing over " + sideways, built.isRaised(x, road + GateDrawing.opening(settings) + 1, z));
                }
                for (int sideways : new int[]{GateDrawing.first(settings) - 2, GateDrawing.last(settings) + 2}) {
                    int x = gate.columnX(front, sideways);
                    int z = gate.columnZ(front, sideways);
                    assertTrue(place + " has no lamp at " + sideways, raised.plan().ground().raised(x, z).stream()
                            .anyMatch(run -> run.covers(road + 3) && run.blocks().getPalette().getFirst().getBlock().equals("minecraft:lantern")));
                    assertTrue(place + " has a lamp in the air", built.isRaised(x, road + 2, z));
                }
            }
        }
    }

    @Test
    public void theGroundIsAsLevelBehindAGateAsBeforeIt() {
        for (long seed = 0; seed < 24; seed++) {
            for (IrisLayoutWall settings : settings()) {
                Raised raised = raise(settings, land(seed), seed, 0);
                WallGate gate = raised.gates().getFirst();
                WallCorner inside = raised.wall().inside(gate);
                int before = settings.getMoat() == null ? GateDrawing.front(settings) + 3 : 0;
                for (int ahead = gate.ahead(inside.x(), inside.z()); ahead <= before; ahead++) {
                    for (int sideways = GateDrawing.first(settings) - 2; sideways <= GateDrawing.last(settings) + 2; sideways++) {
                        GroundColumn column = raised.plan().ground().at(gate.columnX(ahead, sideways), gate.columnZ(ahead, sideways));
                        assertEquals(seed + " at " + ahead + "," + sideways, raised.plan().ground().at(gate.x(), gate.z()).y(), column.y());
                    }
                }
                assertTrue(gate.ahead(inside.x(), inside.z()) <= -GateDrawing.back(settings) - 3);
            }
        }
    }

    @Test
    public void nothingOfTheLandStandsBesideAGateOrTheRoadToIt() {
        for (long seed = 0; seed < 8; seed++) {
            SampleLand land = land(seed);
            LayoutContext context = new LayoutContext(null, 0, land.ground(0, 0) + 1, 0, RADIUS, seed, false, ProceduralInputs.NONE, land, PIECES);
            LayoutDraft draft = new LayoutDraft(context);
            IrisLayoutWall settings = new IrisLayoutWall();
            WallPlanner wall = new WallPlanner(context, draft, settings, CORNERS, List.of(GATE), (x, z) -> false);
            WallCorner outside = wall.outside(GATE);
            draft.path(outside.x(), outside.z(), outside.x() + 9, -RADIUS + 6, 3, GroundSurface.paved(FLOOR), GroundSurface.paved(FLOOR), 4);
            wall.raise();
            wall.clearObjects();

            for (int x = -RADIUS; x <= RADIUS; x++) {
                for (int z = -RADIUS; z <= RADIUS; z++) {
                    boolean isBeside = Math.abs(GATE.sideways(x, z)) <= GateDrawing.reach(settings) + 3 && GATE.ahead(x, z) >= -GateDrawing.back(settings) - 3
                            && GATE.ahead(x, z) <= GateDrawing.front(settings) + 3;
                    for (int nearX = x - 3; nearX <= x + 3 && z < CORNERS.getFirst().z(); nearX++) {
                        for (int nearZ = z - 3; nearZ <= z + 3; nearZ++) {
                            isBeside |= nearZ < CORNERS.getFirst().z() && draft.isWay(nearX, nearZ);
                        }
                    }
                    GroundColumn column = draft.column(x, z);
                    assertTrue(seed + " at " + x + "," + z + " " + column, !isBeside || column != null && column.headroom() >= 6);
                }
            }
        }
    }

    @Test
    public void objectsTakeThePlaceOfTowersAndGates() {
        IrisLayoutWall settings = new IrisLayoutWall();
        settings.getTowers().getObjects().add(new IrisLayoutPiece().setPlace(new KList<>("keeptower")));
        settings.getGates().getObjects().add(new IrisLayoutPiece().setPlace(new KList<>("gatehouse")));

        Raised raised = raise(settings, SampleLand.hills(1), 1, 0);

        assertTrue(raised.plan().pieces().stream().filter(piece -> piece.key().equals("keeptower")).count() >= 4);
        PlannedPiece gatehouse = raised.plan().pieces().stream().filter(piece -> piece.key().equals("gatehouse")).findFirst().orElseThrow();
        assertEquals(raised.gates().getFirst().out(), gatehouse.front());
        assertTrue(gatehouse.inputs().params().get(WallPlanner.RAMPART) >= 6);
        for (PlannedPiece piece : raised.plan().pieces()) {
            for (int x = piece.plot().minX(); x <= piece.plot().maxX(); x++) {
                for (int z = piece.plot().minZ(); z <= piece.plot().maxZ(); z++) {
                    assertTrue(piece.key() + " is built over", raised.plan().ground().raised(x, z).isEmpty());
                }
            }
        }
    }

    @Test
    public void objectsInAWallKeepTheirLimitsWhateverTheirZone() {
        for (long seed = 0; seed < 8; seed++) {
            IrisLayoutWall settings = new IrisLayoutWall();
            settings.getTowers().getObjects().add(new IrisLayoutPiece().setPlace(new KList<>("keeptower")).setMin(2).setMax(2).setZone(new KList<>(0D, 0.3D)));
            settings.getGates().getObjects().add(new IrisLayoutPiece().setPlace(new KList<>("gatehouse")).setMax(1).setZone(new KList<>(0D, 0.3D)));
            SampleLand land = SampleLand.flat();
            LayoutContext context = new LayoutContext(null, 0, 71, 0, RADIUS, seed, false, ProceduralInputs.NONE, land, PIECES);
            LayoutDraft draft = new LayoutDraft(context);
            WallPlanner wall = new WallPlanner(context, draft, settings, CORNERS, List.of(GATE, new WallGate(10, 30, BlockFace.SOUTH)), (x, z) -> false);

            wall.raise();

            LayoutPlan plan = draft.finish();
            BuiltPlan built = new BuiltPlan(plan, land);
            assertEquals(2, plan.pieces().stream().filter(piece -> piece.key().equals("keeptower")).count());
            assertEquals(1, plan.pieces().stream().filter(piece -> piece.key().equals("gatehouse")).count());
            for (WallCorner corner : CORNERS) {
                boolean isObject = plan.pieces().stream().anyMatch(piece -> piece.plot().contains(corner.x(), corner.z()));
                assertTrue(seed + " no tower at " + corner, isObject || built.top(corner.x(), corner.z()) > 70 + settings.getHeight() + 3);
            }
            for (WallGate gate : wall.gates()) {
                boolean isObject = plan.pieces().stream().anyMatch(piece -> piece.plot().contains(gate.x(), gate.z()));
                assertTrue(seed + " no gate at " + gate, isObject || built.leads(wall.outside(gate), wall.inside(gate), REACH, NOTHING));
            }
        }
    }

    @Test
    public void aPalisadeHighOverTheGroundStandsOnMasonry() {
        int high = 0;
        for (long seed = 0; seed < 8; seed++) {
            SampleLand land = new SampleLand((x, z) -> Math.abs(z) < 4 ? 78 : 90, SampleLand.DRY_LEVEL);
            LayoutPlan plan = raise(new IrisLayoutWall().setKind(WallKind.PALISADE).setHeight(5), land, seed, 0).plan();
            for (Map.Entry<Long, List<GroundRun>> column : raised(plan).entrySet()) {
                for (GroundRun run : column.getValue()) {
                    boolean log = run.blocks().getPalette().getFirst().getBlock().contains("log");
                    assertTrue(seed + " timber of " + (run.to() - run.from() + 1) + " blocks", !log || run.to() - run.from() < 17);
                    high += log || run.to() - run.from() < 5 ? 0 : 1;
                }
            }
        }
        assertTrue("columns on masonry " + high, high > 40);
    }

    private static Map<Long, List<GroundRun>> raised(LayoutPlan plan) {
        Map<Long, List<GroundRun>> raised = new HashMap<>();
        plan.ground().forEachRaised(raised::put);
        return raised;
    }

    @Test
    public void theWalkStepsRatherThanSlants() {
        int[] ground = new int[200];
        for (int step = 0; step < ground.length; step++) {
            ground[step] = 70 + (int) Math.round(9 * Math.sin(step * Math.PI / 100));
        }
        int[] spans = new int[ground.length];
        Arrays.fill(spans, WallLevels.CURTAIN);

        int[] highest = Arrays.stream(ground).map(height -> height + 17).toArray();
        WallLevels levels = new WallLevels(ground, ground.clone(), highest, ground.clone(), spans, new boolean[ground.length], 7);

        int changes = 0;
        for (int step = 0; step < ground.length; step++) {
            int rise = Math.abs(levels.level(step + 1) - levels.level(step));
            changes += rise > 0 ? 1 : 0;
            assertTrue("a step of " + rise, rise <= 3);
            assertTrue("walkable", Math.abs(levels.walk(step + 1) - levels.walk(step)) <= 1);
            assertTrue(levels.level(step) >= ground[step] + 3);
        }
        assertTrue("changes " + changes, changes >= 4 && changes <= 16);
    }

    private static int blocks(LayoutPlan plan) {
        int[] blocks = {0};
        plan.ground().forEachRaised((key, runs) -> runs.forEach(run -> blocks[0] += run.to() - run.from() + 1));
        return blocks[0];
    }

    private static List<IrisLayoutWall> settings() {
        List<IrisLayoutWall> settings = new ArrayList<>();
        settings.add(new IrisLayoutWall());
        settings.add(new IrisLayoutWall().setKind(WallKind.PALISADE).setHeight(5));
        settings.add(new IrisLayoutWall().setOverhang(false).setThickness(2).setMoat(new IrisWallMoat().setWet(false)));
        IrisLayoutWall square = new IrisLayoutWall().setMoat(new IrisWallMoat());
        square.getTowers().setShape(WallTowerShape.SQUARE);
        settings.add(square);
        IrisLayoutWall plain = new IrisLayoutWall().setThickness(1).setBattlements(WallBattlements.NONE);
        plain.getTowers().setShape(WallTowerShape.NONE);
        settings.add(plain);
        settings.add(TowerRoofTest.roofed("{\"shape\":\"WITCH_HAT\",\"pitch\":2.5,\"overhang\":2,\"bend\":[0,3],\"finial\":2}", "{\"shape\":\"HIP\",\"overhang\":3,\"sweep\":2,\"lanterns\":true}")
                .setBattlements(WallBattlements.POINTED));
        settings.add(TowerRoofTest.roofed("{\"shape\":\"GABLE\",\"pitch\":1.5}").setKind(WallKind.PALISADE).setHeight(5));
        return settings;
    }

    private static SampleLand land(long seed) {
        return seed % 3 == 0 ? SampleLand.flat() : seed % 3 == 1 ? SampleLand.hills(seed) : SampleLand.slope(0.15 + seed * 0.01);
    }

    private record Raised(LayoutPlan plan, WallPlanner wall, List<WallCorner> corners, List<WallGate> gates) {
    }

    /** A wall around the middle, square for even seeds and an eight-sided one for odd ones. */
    private static Raised raise(IrisLayoutWall settings, SampleLand land, long seed, double decay) {
        List<WallCorner> corners = seed % 2 == 0
                ? CORNERS
                : List.of(new WallCorner(-34, -30), new WallCorner(34, -30), new WallCorner(48, -4), new WallCorner(34, 30), new WallCorner(2, 40),
                new WallCorner(-34, 30), new WallCorner(-44, 6));
        return raise(settings, land, seed, decay, corners, GATE, null);
    }

    private static LayoutContext context(SampleLand land, long seed, double decay) {
        return new LayoutContext(null, 0, land.ground(0, 0) + 1, 0, RADIUS, seed, false,
                new ProceduralInputs(Map.of(), null, decay == 0 ? OptionalDouble.empty() : OptionalDouble.of(decay)), land, PIECES);
    }

    /** @param terrace land behind the wall that is raised two blocks before; null for none */
    private static Raised raise(IrisLayoutWall settings, SampleLand land, long seed, double decay, List<WallCorner> corners, WallGate gate, LayoutBounds terrace) {
        LayoutContext context = context(land, seed, decay);
        LayoutDraft draft = new LayoutDraft(context);
        WallPlanner wall = new WallPlanner(context, draft, settings, corners, List.of(gate), (x, z) -> false);
        if (terrace != null) {
            draft.pad(terrace, land.ground(terrace.maxX(), terrace.minZ()) + 2, GroundSurface.BARE, 6);
        }
        int hut = corners.size() == 8 ? 0 : -20;
        draft.place("hut", PIECES.size("hut"), hut, land.ground(hut, 0) + 1, 0, BlockFace.SOUTH, ProceduralInputs.NONE, 1);
        wall.raise();
        wall.clearObjects();
        return new Raised(draft.finish(), wall, corners, wall.gates());
    }
}
