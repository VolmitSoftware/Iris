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
import art.arcane.volmlib.util.collection.KList;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import org.junit.Test;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.OptionalDouble;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class CompoundPlannerTest {
    private static final int RADIUS = 96;
    private static final int SEEDS = 16;
    private static final LayoutBounds REACH = new LayoutBounds(-RADIUS, -RADIUS, RADIUS, RADIUS);
    private static final String PLANS = """
            91e9aa6b 249e5cd2 731f470e 0befc389 d71f82a2 2baae38e 4e46017c 9f69349e 3848f5e0 98c70395 3ea85a72 d2c5539f faba9632 819dfa03 fef8e8ca 598b45b9
            f8c359a6 247be4b7 857d7395 0af1d9c2 0145ca70 a62b2cc2 e5e3a994 ab0cd534 f1a6e1e6 c323193f 4316689c b3c7756a d4e6911a 2e0a561c c17ea635 086846e1
            57ee97e9 196c6d77 a9839b54 31f2b81f f0a31537 c08b9759 5754ec22 3dbde55f db7d66bb 65dd8296 0033af38 b81964f2 e1ac5380 fd9cb454 9b32910b f3e4e9c0""";
    private static final LongOpenHashSet NOTHING = new LongOpenHashSet();
    private static final String WALK_BLOCK = "minecraft:smooth_stone";
    private static final IrisMaterialPalette WALK = new IrisMaterialPalette().qclear().qadd(WALK_BLOCK);
    private static final SamplePieces PIECES = new SamplePieces().with("keep", 15, 13, 24).with("church", 13, 21, 18).with("hall", 11, 8, 9)
            .with("stable", 13, 7, 7).with("hut", 7, 6, 6).with("well", 3, 3, 4);

    @Test
    public void theSameSeedPlansTheSameCompound() {
        for (Map.Entry<String, IrisCompoundLayout> kind : kinds().entrySet()) {
            String first = BuiltPlan.described(plan(kind.getValue(), SampleLand.hills(3), 5, 0.3));

            assertEquals(kind.getKey(), first, BuiltPlan.described(plan(kind.getValue(), SampleLand.hills(3), 5, 0.3)));
            assertNotEquals(kind.getKey(), first, BuiltPlan.described(plan(kind.getValue(), SampleLand.hills(3), 6, 0.3)));
        }
    }

    /** Planning may get faster, but a seed keeps its compound: every building, every column of the ground and every block of the walls. */
    @Test
    public void aSeedKeepsItsCompound() {
        List<String> plans = new ArrayList<>();
        for (long seed = 0; seed < SEEDS; seed++) {
            LayoutTerrain[] lands = {land(seed), SampleLand.rolling(seed), SampleLand.foothills(seed)};
            for (int kind = 0; kind < 3; kind++) {
                IrisCompoundLayout layout = List.of(castle(), monastery(), fort()).get(kind);
                layout.getWall().setHeight(4 + (int) (seed % 7)).getTowers().setSpacing(14 + (int) (seed % 5) * 4);
                plans.add(BuiltPlan.digest(plan(layout, lands[(int) (seed + kind) % 3], seed, seed % 2 * 0.6)));
            }
        }
        assertEquals(List.of(PLANS.split("\\s")), plans);
    }

    @Test
    public void everyDoorIsReachedFromTheRoadOnFoot() {
        for (long seed = 0; seed < SEEDS; seed++) {
            for (Map.Entry<String, IrisCompoundLayout> kind : kinds().entrySet()) {
                for (double decay : new double[]{0, 0.6}) {
                    SampleLand land = land(seed);
                    LayoutPlan plan = plan(kind.getValue(), land, seed, decay);
                    String name = kind.getKey() + " " + seed + " at " + decay;
                    assertNotNull(name, plan);
                    BuiltPlan built = new BuiltPlan(plan, land);
                    LongOpenHashSet reached = built.reached(new WallCorner(plan.known().getX(), plan.known().getZ()), REACH, NOTHING);
                    for (PlannedPiece piece : plan.pieces()) {
                        int x = piece.columnX(1, 0);
                        int z = piece.columnZ(1, 0);
                        assertTrue(name + " " + piece.key() + " at " + x + "," + z, reached.contains(BuiltPlan.place(x, built.ground(x, z), z)));
                    }
                }
            }
        }
    }

    /** Two buildings on both sides of a cliff may stand nearer to each other than it is high. */
    @Test
    public void everyDoorIsReachedWhereACliffRunsThroughTheYard() {
        int planned = 0;
        for (long seed = 0; seed < 2 * SEEDS; seed++) {
            int west = (int) (seed % 5) * 9 - 18;
            int north = (int) (seed % 7) * 8 - 24;
            SampleLand land = new SampleLand((x, z) -> 70 + (x > west ? 22 : 0) + (z > north ? 17 : 0), SampleLand.DRY_LEVEL);
            for (Map.Entry<String, IrisCompoundLayout> kind : kinds().entrySet()) {
                LayoutPlan plan = plan(kind.getValue().setMaxSlope(PackLimits.MAX_COMPOUND_SLOPE), land, seed, 0);
                if (plan == null) {
                    continue;
                }
                planned++;
                BuiltPlan built = new BuiltPlan(plan, land);
                LongOpenHashSet reached = built.reached(new WallCorner(plan.known().getX(), plan.known().getZ()), REACH, NOTHING);
                for (PlannedPiece piece : plan.pieces()) {
                    int x = piece.columnX(1, 0);
                    int z = piece.columnZ(1, 0);
                    assertTrue(kind.getKey() + " " + seed + " " + piece.key() + " at " + x + "," + z, reached.contains(BuiltPlan.place(x, built.ground(x, z), z)));
                }
            }
        }
        assertTrue("planned " + planned, planned >= 3 * SEEDS);
    }

    @Test
    public void nobodyGetsInButThroughTheGate() {
        for (long seed = 0; seed < SEEDS; seed++) {
            for (Map.Entry<String, IrisCompoundLayout> kind : kinds().entrySet()) {
                SampleLand land = land(seed);
                LayoutPlan plan = plan(kind.getValue(), land, seed, 0);
                BuiltPlan built = new BuiltPlan(plan, land);
                LongOpenHashSet gate = new LongOpenHashSet();
                for (int x = -9; x <= 9; x++) {
                    for (int z = -9; z <= 9; z++) {
                        gate.add(GroundWorks.key(plan.known().getX() + x, plan.known().getZ() + z));
                    }
                }
                LongOpenHashSet reached = built.reached(new WallCorner(-RADIUS, -RADIUS), REACH, gate);
                for (PlannedPiece piece : plan.pieces()) {
                    int x = piece.columnX(1, 0);
                    int z = piece.columnZ(1, 0);
                    assertFalse(kind.getKey() + " " + seed + " " + piece.key(), reached.contains(BuiltPlan.place(x, built.ground(x, z), z)));
                }
            }
        }
    }

    @Test
    public void everyTowerAndEveryWalkIsReachedFromTheRoad() {
        for (long seed = 0; seed < 4 * SEEDS; seed++) {
            int height = 5 + (int) (seed % 9);
            IrisLayoutWall outer = new IrisLayoutWall().setHeight(height).setFloor(WALK);
            IrisLayoutWall inner = new IrisLayoutWall().setHeight(height + 2).setFloor(WALK);
            outer.getTowers().setSpacing(16 + (int) (seed % 5) * 4);
            inner.getTowers().setSpacing(14 + (int) (seed % 4) * 4);
            IrisCompoundLayout castle = castle().setWall(outer);
            castle.getWard().setWall(inner);
            for (IrisCompoundLayout layout : List.of(castle, fort().setWall(outer))) {
                SampleLand land = land(seed);
                LayoutPlan plan = plan(layout, land, seed, 0);
                String name = (layout == castle ? "castle " : "fort ") + seed + ", " + height + " high";
                assertNotNull(name, plan);
                BuiltPlan built = new BuiltPlan(plan, land);

                List<String> missed = built.unreached(built.reached(new WallCorner(plan.known().getX(), plan.known().getZ()), REACH, NOTHING), WALK_BLOCK);

                assertTrue(name + ": " + missed.size() + " like " + missed.stream().limit(5).toList(), missed.isEmpty());
            }
        }
    }

    /** From the yard of a monastery nobody steps over its wall, which has no walk. */
    @Test
    public void theWallStandsOverTheYardOnASlope() {
        for (long seed = 0; seed < 2 * SEEDS; seed++) {
            SampleLand land = seed % 2 == 0 ? SampleLand.slope(0.15 + 0.01 * seed) : SampleLand.hills(seed);
            LayoutPlan plan = plan(monastery(), land, seed, 0);
            if (plan == null) {
                continue;
            }
            BuiltPlan built = new BuiltPlan(plan, land);
            WallCorner well = new WallCorner(piece(plan, "well").columnX(1, 0), piece(plan, "well").columnZ(1, 0));
            LongOpenHashSet gate = new LongOpenHashSet();
            for (int x = -9; x <= 9; x++) {
                for (int z = -9; z <= 9; z++) {
                    gate.add(GroundWorks.key(plan.known().getX() + x, plan.known().getZ() + z));
                }
            }

            assertFalse(seed + " can be left over the wall", built.falls(well, REACH, gate).contains(GroundWorks.key(-RADIUS, -RADIUS)));
        }
    }

    @Test
    public void noWallHasMuchMoreToItThanItsHeight() {
        int built = 0;
        for (long seed = 0; seed < 24; seed++) {
            for (Map.Entry<String, IrisCompoundLayout> kind : steepKinds().entrySet()) {
                for (SampleLand land : List.of(SampleLand.mountains(seed), SampleLand.flank((int) seed, 0.6 + seed * 0.1))) {
                    IrisLayoutWall wall = kind.getValue().getWall();
                    LayoutContext context = context(land, seed, 0);

                    LayoutPlan plan = kind.getValue().setWall(wall.setFloor(WALK)).plan(context);

                    if (plan == null) {
                        assertEquals(kind.getKey() + " " + seed, LayoutRefusal.TOO_STEEP, context.objections().most());
                        continue;
                    }
                    built++;
                    int height = kind.getValue().getWard() == null ? wall.getHeight() : Math.max(wall.getHeight(), kind.getValue().getWard().getWall().getHeight());
                    int face = new BuiltPlan(plan, land).tallestFace(WALK_BLOCK);
                    assertTrue(kind.getKey() + " " + seed + " has a face of " + face, face <= 2 * height + 3);
                }
            }
        }
        assertTrue("built " + built, built >= 40);
    }

    /** Compounds that follow the land, even it out and dig themselves in. */
    private static Map<String, IrisCompoundLayout> steepKinds() {
        Map<String, IrisCompoundLayout> kinds = new LinkedHashMap<>(kinds());
        kinds.put("level", monastery().setGround(SiteGround.LEVEL));
        kinds.put("follow", fort().setGround(SiteGround.FOLLOW));
        return kinds;
    }

    @Test
    public void everythingStandsOnTheGroundAndApart() {
        for (long seed = 0; seed < SEEDS; seed++) {
            for (Map.Entry<String, IrisCompoundLayout> kind : kinds().entrySet()) {
                SampleLand land = land(seed);
                LayoutPlan plan = plan(kind.getValue(), land, seed, seed % 2 == 0 ? 0 : 0.6);
                BuiltPlan built = new BuiltPlan(plan, land);
                String name = kind.getKey() + " " + seed;

                assertEquals(name, List.of(), built.floating().stream().limit(5).toList());
                assertTrue(name, REACH.contains(plan.bounds()));
                for (int index = 0; index < plan.pieces().size(); index++) {
                    PlannedPiece piece = plan.pieces().get(index);
                    for (int x = piece.plot().minX(); x <= piece.plot().maxX(); x++) {
                        for (int z = piece.plot().minZ(); z <= piece.plot().maxZ(); z++) {
                            assertEquals(name + " " + piece.key(), piece.y() - 1, built.ground(x, z));
                            assertTrue(name + " masonry in " + piece.key(), plan.ground().raised(x, z).isEmpty());
                        }
                    }
                    for (PlannedPiece other : plan.pieces().subList(index + 1, plan.pieces().size())) {
                        assertFalse(name + " " + piece.key() + " in " + other.key(), piece.plot().intersects(other.plot(), 0));
                    }
                }
            }
        }
    }

    @Test
    public void everyEntryKeepsItsLimits() {
        for (long seed = 0; seed < SEEDS; seed++) {
            for (Map.Entry<String, IrisCompoundLayout> kind : kinds().entrySet()) {
                Map<String, Integer> counts = counts(plan(kind.getValue(), land(seed), seed, 0));
                String name = kind.getKey() + " " + seed + " " + counts;

                assertTrue(name, counts.getOrDefault("hall", 0) >= 1);
                assertTrue(name, counts.getOrDefault("stable", 0) >= 1 && counts.get("stable") <= 2);
                assertEquals(name, 1, counts.getOrDefault("keep", 0) + counts.getOrDefault("church", 0));
                assertEquals(name, 1, counts.getOrDefault("well", 0).intValue());
                assertTrue(name, counts.values().stream().mapToInt(Integer::intValue).sum() >= 2 + 5);
            }
        }
    }

    @Test
    public void noCaveOpensBesideAWallOrInAYard() {
        for (long seed = 0; seed < SEEDS; seed++) {
            HollowLand land = HollowLand.withMouth(SampleLand.flat(), 36, seed);
            for (Map.Entry<String, IrisCompoundLayout> kind : kinds().entrySet()) {
                LayoutPlan plan = plan(kind.getValue(), land, seed, 0);

                assertNotNull(kind.getKey() + " " + seed, plan);
                assertEquals(kind.getKey() + " " + seed, List.of(), land.openBeside(plan));
            }
        }
    }

    @Test
    public void theMainBuildingStandsWhereItIsAskedTo() {
        for (long seed = 0; seed < SEEDS; seed++) {
            SampleLand hills = SampleLand.hills(seed);
            LayoutPlan high = plan(castle().setMainPlace(MainPlace.HIGH_GROUND).setWard(null), hills, seed, 0);
            BuiltPlan built = new BuiltPlan(high, hills);
            PlannedPiece keep = piece(high, "keep");
            double others = high.pieces().stream().filter(piece -> piece != keep).mapToInt(PlannedPiece::y).average().orElseThrow();
            assertTrue(seed + " keep at " + keep.y() + ", others at " + others, keep.y() >= others - 0.5);

            LayoutPlan far = plan(castle().setMainPlace(MainPlace.OPPOSITE_GATE).setWard(null), SampleLand.flat(), seed, 0);
            PlannedPiece opposite = piece(far, "keep");
            double away = Math.hypot(opposite.x() - far.known().getX(), opposite.z() - far.known().getZ());
            PlannedPiece well = piece(far, "well");
            assertTrue(seed + " behind the well", away > Math.hypot(well.x() - far.known().getX(), well.z() - far.known().getZ()));
        }
    }

    @Test
    public void aWardPutsASecondWallAroundTheMainBuilding() {
        for (long seed = 0; seed < SEEDS; seed++) {
            LayoutPlan plan = plan(castle(), SampleLand.flat(), seed, 0);
            BuiltPlan built = new BuiltPlan(plan, SampleLand.flat());
            PlannedPiece keep = piece(plan, "keep");

            for (int[] way : new int[][]{{1, 0}, {-1, 0}, {0, 1}, {0, -1}}) {
                int walls = 0;
                boolean inWall = false;
                for (int away = 0; away < RADIUS; away++) {
                    int x = keep.x() + way[0] * away;
                    int z = keep.z() + way[1] * away;
                    boolean raised = REACH.contains(x, z) && built.top(x, z) >= built.ground(x, z) + 4;
                    walls += raised && !inWall ? 1 : 0;
                    inWall = raised;
                }
                assertTrue(seed + " " + walls + " walls that way", walls >= 2);
            }
        }
    }

    @Test
    public void aCloisterIsWalkedAllAround() {
        for (long seed = 0; seed < SEEDS; seed++) {
            SampleLand land = land(seed);
            LayoutPlan plan = plan(monastery(), land, seed, 0);
            BuiltPlan built = new BuiltPlan(plan, land);
            PlannedPiece well = piece(plan, "well");
            LongOpenHashSet reached = built.reached(new WallCorner(plan.known().getX(), plan.known().getZ()), REACH, NOTHING);
            for (int[] corner : new int[][]{{1, 1}, {-1, 1}, {1, -1}, {-1, -1}}) {
                int x = well.x() + corner[0] * 8;
                int z = well.z() + corner[1] * 8;
                assertTrue(seed + " walk at " + x + "," + z, reached.contains(BuiltPlan.place(x, built.ground(x, z), z)));
                assertTrue(seed + " roof over " + x + "," + z, built.top(x, z) >= built.ground(x, z) + 4);
            }
        }
    }

    @Test
    public void aCompoundGrowsWithWhatGoesInside() {
        LayoutBounds small = plan(fort().setCount(ProceduralValue.constant(3)), SampleLand.flat(), 1, 0).bounds();
        LayoutBounds large = plan(fort().setCount(ProceduralValue.constant(14)), SampleLand.flat(), 1, 0).bounds();

        assertTrue((long) large.width() * large.depth() > 1.4 * small.width() * small.depth());
    }

    @Test
    public void landItCannotStandOnGetsNoCompound() {
        assertNull(plan(fort().setMaxSlope(0.2), SampleLand.slope(1.5), 1, 0));
        assertNull(plan(fort(), new SampleLand((x, z) -> 40, 60), 1, 0));
        assertNull(new CompoundPlanner(castle(), new LayoutContext(null, 0, 70, 0, 24, 1, false, ProceduralInputs.NONE, SampleLand.flat(), PIECES)).plan());
    }

    @Test
    public void aCompoundKeepsOffCliffs() {
        for (int rise : new int[]{-30, 30}) {
            SampleLand land = new SampleLand((x, z) -> Math.hypot(x - 14, z - 9) < 7 ? 70 + rise : 70, SampleLand.DRY_LEVEL);
            for (Map.Entry<String, IrisCompoundLayout> kind : kinds().entrySet()) {
                int standing = 0;
                for (long seed = 0; seed < SEEDS; seed++) {
                    LayoutPlan plan = plan(kind.getValue(), land, seed, 0);
                    if (plan != null) {
                        standing++;
                        assertTrue(kind.getKey() + " " + seed + " beside " + rise + " has a cliff of " + tallestStep(plan, land), tallestStep(plan, land) <= 10);
                    }
                }
                assertTrue(kind.getKey() + " beside " + rise + " stands " + standing, standing > SEEDS / 2);
            }
        }
    }

    @Test
    public void aCompoundKeepsOffLandBelowItsLowestHeight() {
        for (Map.Entry<String, IrisCompoundLayout> kind : kinds().entrySet()) {
            int standing = 0;
            for (long seed = 0; seed < 2 * SEEDS; seed++) {
                LayoutPlan plan = plan(kind.getValue(), new LowLand(seed < SEEDS ? 20 : -30), seed, 0);
                if (plan != null) {
                    standing += seed < SEEDS ? 1 : 0;
                    String name = kind.getKey() + " " + seed;
                    plan.pieces().forEach(piece -> assertTrue(name + " " + piece, piece.y() > LowLand.HIGH - 20));
                }
            }
            assertTrue(kind.getKey() + " stands " + standing, standing > SEEDS / 2);
        }
    }

    @Test
    public void aCompoundStaysInLandThatSuitsIt() {
        BorderLand land = new BorderLand(SampleLand.flat(), 20);
        for (Map.Entry<String, IrisCompoundLayout> kind : kinds().entrySet()) {
            int standing = 0;
            for (long seed = 0; seed < SEEDS; seed++) {
                LayoutPlan plan = plan(kind.getValue(), land, seed, 0);
                if (plan != null) {
                    standing++;
                    String name = kind.getKey() + " " + seed;
                    plan.pieces().forEach(piece -> assertTrue(name + " " + piece, piece.plot().maxX() < 20));
                    plan.ground().forEachRaised((key, runs) -> assertTrue(name + " wall at " + GroundWorks.x(key), GroundWorks.x(key) < 24));
                }
            }
            assertTrue(kind.getKey() + " stands " + standing, standing > SEEDS / 2);
        }
    }

    @Test
    public void aPathInTheYardLiesInTheGroundAndNotOnIt() {
        for (long seed = 0; seed < SEEDS; seed++) {
            for (Map.Entry<String, IrisCompoundLayout> kind : kinds().entrySet()) {
                IrisMaterialPalette path = new IrisMaterialPalette().qclear().qadd("minecraft:gravel");
                SampleLand land = new SampleLand(SampleLand.hills(seed).height(), SampleLand.DRY_LEVEL);
                LayoutPlan plan = plan(kind.getValue().setPath(path), land, seed, 0);
                String name = kind.getKey() + " " + seed + ": a path at ";
                LongOpenHashSet held = new LongOpenHashSet();
                plan.ground().forEachRaised((key, runs) -> held.add((long) key));
                plan.pieces().forEach(piece -> {
                    for (int x = piece.plot().minX(); x <= piece.plot().maxX(); x++) {
                        for (int z = piece.plot().minZ(); z <= piece.plot().maxZ(); z++) {
                            held.add(GroundWorks.key(x, z));
                        }
                    }
                });
                plan.ground().forEach((key, column) -> {
                    int x = GroundWorks.x(key);
                    int z = GroundWorks.z(key);
                    for (int[] side : new int[][]{{1, 0}, {-1, 0}, {0, 1}, {0, -1}}) {
                        GroundColumn beside = plan.ground().at(x + side[0], z + side[1]);
                        int y = beside == null ? land.ground(x + side[0], z + side[1]) : beside.y();
                        boolean onPath = beside != null && beside.surface().top() == path;
                        assertTrue(name + x + "," + z + " and " + side[0] + "," + side[1] + " " + (y - column.y()) + " higher",
                                column.surface().top() != path || held.contains((long) key) || held.contains(GroundWorks.key(x + side[0], z + side[1]))
                                        || Math.abs(y - column.y()) <= (!onPath && held.contains(GroundWorks.key(x + 2 * side[0], z + 2 * side[1])) ? 2 : 1));
                    }
                });
            }
        }
    }

    /** The tallest step of the yard. A wall may stand at the edge of a cliff, so the ground around the walls does not count. */
    /** The tallest step away from the walls, not counting those the land has by itself. */
    private static int tallestStep(LayoutPlan plan, SampleLand land) {
        LongOpenHashSet byWalls = new LongOpenHashSet();
        plan.ground().forEachRaised((key, runs) -> {
            for (int x = -7; x <= 7; x++) {
                for (int z = -7; z <= 7; z++) {
                    byWalls.add(GroundWorks.key(GroundWorks.x(key) + x, GroundWorks.z(key) + z));
                }
            }
        });
        int[] tallest = {0};
        plan.ground().forEach((key, column) -> {
            for (int[] side : new int[][]{{1, 0}, {0, 1}}) {
                int x = GroundWorks.x(key);
                int z = GroundWorks.z(key);
                GroundColumn beside = plan.ground().at(x + side[0], z + side[1]);
                boolean isShaped = beside != null && (column.y() != land.ground(x, z) || beside.y() != land.ground(x + side[0], z + side[1]));
                tallest[0] = Math.max(tallest[0], !isShaped || byWalls.contains((long) key) ? 0 : Math.abs(beside.y() - column.y()));
            }
        });
        return tallest[0];
    }

    @Test
    public void theRoadStaysInReachAndLeavesTheGate() {
        for (long seed = 0; seed < SEEDS; seed++) {
            LayoutPlan plan = plan(fort().setRoad(90), land(seed), seed, 0);
            assertTrue(REACH.contains(plan.bounds()));
            LayoutPlan without = plan(fort().setRoad(0), land(seed), seed, 0);
            assertTrue(paved(plan) > paved(without));
        }
    }

    private static int paved(LayoutPlan plan) {
        int[] paved = {0};
        plan.ground().forEach((key, column) -> paved[0] += column.surface().top() == null ? 0 : 1);
        return paved[0];
    }

    private static PlannedPiece piece(LayoutPlan plan, String key) {
        return plan.pieces().stream().filter(piece -> piece.key().equals(key)).findFirst().orElseThrow();
    }

    private static Map<String, Integer> counts(LayoutPlan plan) {
        Map<String, Integer> counts = new HashMap<>();
        plan.pieces().forEach(piece -> counts.merge(piece.key(), 1, Integer::sum));
        return counts;
    }

    private static SampleLand land(long seed) {
        return switch ((int) (seed % 4)) {
            case 0 -> SampleLand.flat();
            case 1 -> SampleLand.hills(seed);
            case 2 -> SampleLand.slope(0.3);
            default -> SampleLand.river(30, 38);
        };
    }

    private static Map<String, IrisCompoundLayout> kinds() {
        return Map.of("castle", castle(), "monastery", monastery(), "fort", fort());
    }

    private static IrisCompoundLayout castle() {
        return new IrisCompoundLayout().setOutline(CompoundOutline.FITTED).setMain(pieces("keep", 1, 1)).setMainPlace(MainPlace.HIGH_GROUND)
                .setBuildings(buildings()).setCount(ProceduralValue.constant(5)).setCenter(pieces("well", 1, 1)).setPath(palette()).setFloor(palette())
                .setWard(new IrisCompoundWard().setWall(new IrisLayoutWall().setHeight(9)).setCount(ProceduralValue.constant(1)).setBuildings(pieces("hut", 0, 0)));
    }

    private static IrisCompoundLayout monastery() {
        IrisLayoutWall wall = new IrisLayoutWall().setHeight(4).setThickness(1).setBattlements(WallBattlements.NONE).setOverhang(false)
                .setTowers(new IrisWallTowers().setShape(WallTowerShape.NONE)).setGates(new IrisWallGates().setFlanked(false));
        return new IrisCompoundLayout().setWall(wall).setMain(pieces("church", 1, 1)).setCloister(new IrisCompoundCloister()).setBuildings(buildings())
                .setCount(ProceduralValue.constant(5)).setCenter(pieces("well", 1, 1)).setPath(palette());
    }

    private static IrisCompoundLayout fort() {
        return new IrisCompoundLayout().setOutline(CompoundOutline.ROUNDED).setMain(pieces("keep", 1, 1)).setBuildings(buildings())
                .setCount(ProceduralValue.constant(5)).setCenter(pieces("well", 1, 1)).setPath(palette());
    }

    private static KList<IrisLayoutPiece> buildings() {
        return new KList<IrisLayoutPiece>().qadd(piece("hall", 1, 0)).qadd(piece("stable", 1, 2)).qadd(piece("hut", 0, 0));
    }

    private static KList<IrisLayoutPiece> pieces(String key, int min, int max) {
        return new KList<IrisLayoutPiece>().qadd(piece(key, min, max));
    }

    private static IrisLayoutPiece piece(String key, int min, int max) {
        return new IrisLayoutPiece().setPlace(new KList<String>().qadd(key)).setMin(min).setMax(max);
    }

    private static IrisMaterialPalette palette() {
        return new IrisMaterialPalette().qclear().qadd("minecraft:cobblestone");
    }

    private static LayoutPlan plan(IrisCompoundLayout layout, LayoutTerrain land, long seed, double decay) {
        return layout.plan(context(land, seed, decay));
    }

    private static LayoutContext context(LayoutTerrain land, long seed, double decay) {
        ProceduralInputs style = decay == 0 ? ProceduralInputs.NONE : new ProceduralInputs(Map.of(), null, OptionalDouble.of(decay));
        return new LayoutContext(null, 0, land.ground(0, 0), 0, RADIUS, seed, false, style, land, PIECES);
    }
}
