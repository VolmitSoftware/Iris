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

import art.arcane.iris.generation.block.B;
import art.arcane.iris.generation.geometry.IrisBlockVector;
import art.arcane.iris.generation.procedural.BlockFace;
import art.arcane.iris.generation.procedural.ProceduralInputs;
import art.arcane.iris.spi.IrisPlatforms;
import art.arcane.iris.structure.layout.FittedPiece.Footing;
import art.arcane.iris.structure.object.IrisObject;
import art.arcane.volmlib.util.collection.KList;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static art.arcane.iris.structure.layout.PieceDoorTest.door;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.doReturn;

/** Assemblies whose pieces stand on each other, hang under each other, follow the ground or lead to other kinds of door. */
public class AssemblyJoinsTest {
    private static final long SEEDS = 24;
    private static final int RADIUS = 64;
    private static final String TOWER = """
            {"count":3,"start":[{"place":["base"],"sink":1}],"pieces":[{"place":["floor"]}]%s}""";

    private SamplePieces pieces;

    private record Built(LayoutPlan plan, AssemblyDrawing drawing, DugWorld world) {
        List<FittedPiece> pieces() {
            return drawing.pieces();
        }
    }

    @Before
    public void bind() {
        DungeonSamples.bind();
        pieces = new SamplePieces();
        object("base", 9, 6, 9, false, flat(DoorSide.UP, 3, 5, 3, 3, 2));
        object("floor", 9, 6, 9, false, flat(DoorSide.UP, 3, 5, 3, 3, 2), flat(DoorSide.DOWN, 3, 0, 3, 3, 2));
        object("cellar", 7, 6, 7, false, flat(DoorSide.UP, 2, 5, 2, 3, 2));
        object("house", 11, 6, 11, true, door(DoorSide.NORTH, 5, 1, 0, 1, 2), flat(DoorSide.DOWN, 4, 0, 4, 3, 2));
        object("road", 5, 2, 12, false, door(DoorSide.SOUTH, 2, 1, 11, 1, 1).setKind("street").setLeadsTo(new KList<>("street", "yard")),
                door(DoorSide.NORTH, 2, 1, 0, 1, 1).setKind("street").setLeadsTo(new KList<>("street", "yard")));
        object("hut", 7, 5, 7, false, door(DoorSide.SOUTH, 3, 1, 6, 1, 1).setKind("yard").setLeadsTo(new KList<>("none")));
    }

    @After
    public void unbind() {
        IrisPlatforms.unbind();
    }

    @Test
    public void aFloorStandsRightOnTheOneBelow() {
        for (long seed = 0; seed < SEEDS; seed++) {
            Built built = built(TOWER.formatted(""), SampleLand.hills(seed), seed);
            FittedPiece base = built.pieces().get(0);
            assertEquals(3, built.pieces().size());
            assertEquals(Footing.GROUND, base.footing());
            for (int storey = 1; storey < 3; storey++) {
                FittedPiece below = built.pieces().get(storey - 1);
                FittedPiece floor = built.pieces().get(storey);
                assertEquals(Footing.FREE, floor.footing());
                assertEquals(below.box().maxY() + 1, floor.box().minY());
                assertEquals("the openings lie over each other", below.doors().getFirst().columns(), floor.doors().getLast().columns());
                LayoutBounds opening = below.doors().getFirst().columns();
                for (int x = opening.minX(); x <= opening.maxX(); x++) {
                    for (int z = opening.minZ(); z <= opening.maxZ(); z++) {
                        assertEquals("", built.world().block(x, below.box().maxY(), z));
                        assertEquals("", built.world().block(x, floor.box().minY(), z));
                    }
                }
            }
            FittedPiece top = built.pieces().getLast();
            assertEquals("the last opening is filled", "cobblestone", built.world().material(top.doors().getFirst().middleX(), top.box().maxY(), top.doors().getFirst().middleZ()));
        }
    }

    @Test
    public void aFloorIsTurnedAnyWayItsDoorFitsOrKeepsTheOneBelow() {
        Set<Integer> turns = new HashSet<>();
        for (long seed = 0; seed < SEEDS; seed++) {
            List<FittedPiece> tower = built(TOWER.formatted(""), SampleLand.flat(), seed).pieces();
            turns.add(tower.get(1).front().quartersFrom(tower.get(0).front()));
        }
        assertEquals("an opening of 3 by 2 fits two ways", Set.of(0, 2), turns);

        object("base", 9, 6, 9, false, flat(DoorSide.UP, 3, 5, 3, 3, 2).setTurns(false));
        object("floor", 9, 6, 9, false, flat(DoorSide.UP, 3, 5, 3, 3, 2).setTurns(false), flat(DoorSide.DOWN, 3, 0, 3, 3, 2));
        for (long seed = 0; seed < SEEDS; seed++) {
            for (FittedPiece piece : built(TOWER.formatted(""), SampleLand.flat(), seed).pieces()) {
                assertEquals(built(TOWER.formatted(""), SampleLand.flat(), seed).pieces().getFirst().front(), piece.front());
            }
        }
    }

    @Test
    public void aCellarUnderAHouseNeedsNoOtherCover() {
        String cellar = """
                {"count":2,"start":[{"place":["house"],"sink":1}],"pieces":[{"place":["cellar"]}]}""";
        for (long seed = 0; seed < SEEDS; seed++) {
            Built built = built(cellar, SampleLand.flat(), seed);
            FittedPiece under = built.pieces().getLast();
            assertEquals(Footing.BURIED, under.footing());
            assertEquals(built.pieces().getFirst().box().minY() - 1, under.box().maxY());
            assertTrue(built.world().isDug(under.x(), under.y() + 2, under.z()));
        }
        object("cellar", 17, 6, 7, false, flat(DoorSide.UP, 7, 5, 2, 3, 2));
        assertNull("it sticks out from under the house", plan(cellar, SampleLand.flat(), 1));
        assertNotNull(plan(cellar.replace("\"count\"", "\"cover\":1,\"count\""), SampleLand.flat(), 1));
    }

    @Test
    public void aPieceOnTopIsRefusedWhereTheLandReachesIntoIt() {
        object("floor", 31, 6, 31, false, flat(DoorSide.DOWN, 14, 0, 14, 3, 2));
        String wide = TOWER.formatted("").replace("\"count\":3", "\"count\":2");
        assertNotNull(plan(wide, SampleLand.flat(), 1));
        JoinLog log = JoinLog.recording();
        assertNull(layout(wide).plan(context(SampleLand.slope(0.6), 1, log)));
        assertTrue(log.refusals().stream().anyMatch(refusal -> refusal.reason().equals(JoinRefusal.UNEVEN.text())));
        assertNotNull("without levelling only the piece below counts", plan(wide.replace("\"count\"", "\"levelLand\":false,\"count\""), SampleLand.slope(0.6), 1));
    }

    @Test
    public void aRoadFollowsTheGroundColumnByColumn() {
        String street = """
                {"count":[4,6],"start":[{"place":["road"],"sink":1,"followGround":true}],"pieces":[{"place":["road"],"sink":1,"followGround":true}]}""";
        for (long seed = 0; seed < SEEDS; seed++) {
            LayoutTerrain land = SampleLand.hills(seed);
            Built built = built(street, land, seed);
            assertEquals(built.plan().pieces().size() - 1, built.pieces().size());
            for (FittedPiece road : built.pieces()) {
                assertEquals(Footing.FOLLOWS, road.footing());
                for (int[] column : DungeonSamples.columns(road.columns())) {
                    int ground = land.ground(column[0], column[1]);
                    assertEquals("cobblestone", built.world().material(column[0], ground, column[1]));
                    assertEquals("cobblestone", built.world().material(column[0], ground + 1, column[1]));
                    assertEquals("", built.world().block(column[0], ground + 2, column[1]));
                    assertEquals("the ground itself stays", "stone", built.world().material(column[0], ground - 1, column[1]));
                }
                assertTrue(road.box().minY() >= built.plan().minY() && road.box().maxY() <= built.plan().maxY());
            }
        }
    }

    @Test
    public void aHouseStandsLevelWithTheRoadItIsJoinedTo() {
        String village = """
                {"count":[5,9],"start":[{"place":["road"],"sink":1,"followGround":true}],
                "pieces":[{"place":["road"],"sink":1,"followGround":true},{"place":["hut"],"sink":1}]}""";
        int huts = 0;
        for (long seed = 0; seed < SEEDS; seed++) {
            LayoutTerrain land = SampleLand.hills(seed);
            Built built = built(village, land, seed);
            for (FittedPiece hut : built.pieces()) {
                if (!hut.option().key().equals("hut")) {
                    continue;
                }
                huts++;
                assertEquals(Footing.GROUND, hut.footing());
                PieceDoor in = hut.doors().getFirst();
                LayoutBounds outside = in.outward(1);
                assertEquals("the road comes in on the level of the floor", hut.ground(), built.plan().ground().at(outside.minX(), outside.minZ()).y());
                assertEquals("cobblestone", built.world().material(outside.minX(), hut.ground(), outside.minZ()));
            }
        }
        assertTrue("some huts were joined: " + huts, huts >= SEEDS);
    }

    @Test
    public void aRoadCrossesWaterOnADeckWhereItMay() {
        String street = """
                {"count":4,"start":[{"place":["road"],"sink":1,"followGround":true}],"pieces":[{"place":["road"],"sink":1,"followGround":true}]}""";
        LayoutTerrain river = SampleLand.river(10, 20);
        int bridges = 0;
        for (long seed = 0; seed < SEEDS; seed++) {
            LayoutPlan dry = layout(street).plan(context(river, seed, JoinLog.NONE));
            assertTrue(dry == null || ((AssemblyDrawing) dry.drawing()).pieces().stream().allMatch(road -> !road.columns().intersects(new LayoutBounds(10, -64, 20, 64), 0)));
            LayoutPlan wet = layout(street).plan(new LayoutContext(DungeonSamples.data, 0, 70, 0, RADIUS, seed, true, ProceduralInputs.NONE, river, pieces));
            for (FittedPiece road : ((AssemblyDrawing) wet.drawing()).pieces()) {
                for (int[] column : DungeonSamples.columns(road.columns())) {
                    if (river.isWater(column[0], column[1])) {
                        GroundColumn deck = wet.ground().at(column[0], column[1]);
                        assertEquals(GroundColumn.Kind.DECK, deck.kind());
                        assertEquals(67, deck.y());
                        bridges++;
                    }
                }
            }
        }
        assertTrue(bridges > 0);
    }

    @Test
    public void aDoorTakesTheKindsItLeadsTo() {
        String village = """
                {"count":[4,8],"start":[{"place":["road"],"sink":1}],"pieces":[{"place":["road"],"sink":1},{"place":["hut"],"sink":1}]}""";
        for (long seed = 0; seed < SEEDS; seed++) {
            Built built = built(village, SampleLand.flat(), seed);
            List<FittedPiece> all = built.pieces();
            for (int index = 1; index < all.size(); index++) {
                FittedPiece piece = all.get(index);
                boolean joined = false;
                for (FittedPiece before : all.subList(0, index)) {
                    joined |= meets(before, piece);
                }
                assertTrue("a hut leads nowhere and is only entered", joined);
            }
        }
        object("road", 5, 2, 12, false, door(DoorSide.SOUTH, 2, 1, 11, 1, 1).setKind("street").setLeadsTo(new KList<>("none")),
                door(DoorSide.NORTH, 2, 1, 0, 1, 1).setKind("street").setLeadsTo(new KList<>("none")));
        assertNull("nothing goes on from none", plan(village, SampleLand.flat(), 1));
    }

    private static boolean meets(FittedPiece before, FittedPiece piece) {
        for (int one = 0; one < before.doors().size(); one++) {
            for (int two = 0; two < piece.doors().size(); two++) {
                if (before.isUsed(one) && piece.isUsed(two) && before.meets(one, piece, two) && before.doors().get(one).leadsTo().contains(piece.doors().get(two).kind())) {
                    return true;
                }
            }
        }
        return false;
    }

    @Test
    public void aDoorWithoutCutsStaysAsSaved() {
        object("base", 9, 6, 9, false, flat(DoorSide.UP, 4, 5, 4, 1, 1).setCuts(false), door(DoorSide.SOUTH, 4, 1, 8, 1, 1).setCuts(false), door(DoorSide.NORTH, 4, 1, 0, 1, 1).setCuts(false));
        object("floor", 9, 6, 9, true, flat(DoorSide.DOWN, 4, 0, 4, 1, 1).setCuts(false));
        Built built = built("{\"count\":2,\"start\":[{\"place\":[\"base\"],\"sink\":1}],\"pieces\":[{\"place\":[\"floor\"]}]}", SampleLand.flat(), 1);
        FittedPiece base = built.pieces().getFirst();
        assertTrue(base.isUsed(0));
        assertNull("a door in front that stays as saved is no way in", base.doorstep());
        for (PieceDoor door : base.doors()) {
            assertEquals("cobblestone", built.world().material(door.middleX(), door.y(), door.middleZ()));
        }
        FittedPiece floor = built.pieces().getLast();
        PieceDoor gap = PieceDoor.of(door(DoorSide.SOUTH, 4, 1, 8, 1, 2), floor.option().size()).turned(floor.front()).movedBy(floor.x(), floor.y(), floor.z());
        assertEquals("what is open stays open", "", built.world().block(gap.middleX(), gap.y(), gap.middleZ()));
    }

    @Test
    public void withoutLevellingPiecesTakeTheirHeightFromEachOther() {
        String terrace = """
                {"count":4,"levelLand":false,"start":[{"place":["deck"],"sink":1}],"pieces":[{"place":["deck"],"sink":1}]}""";
        object("deck", 9, 6, 9, false, door(DoorSide.EAST, 8, 1, 4, 1, 2), door(DoorSide.WEST, 0, 1, 4, 1, 2), door(DoorSide.NORTH, 4, 1, 0, 1, 2));
        LayoutTerrain slope = SampleLand.slope(0.5);
        for (long seed = 0; seed < SEEDS; seed++) {
            Built built = built(terrace, slope, seed);
            FittedPiece start = built.pieces().getFirst();
            assertEquals("the start stands on the ground at its middle", slope.ground(start.x(), start.z()), start.ground());
            for (FittedPiece piece : built.pieces()) {
                assertEquals(Footing.FREE, piece.footing());
                assertEquals(start.y(), piece.y());
            }
            built.plan().ground().forEach((at, column) -> assertEquals("no ground is moved", slope.ground(GroundWorks.x(at), GroundWorks.z(at)), column.y()));
        }
        LayoutTerrain steep = SampleLand.slope(1.5);
        assertNotNull(plan(terrace, steep, 1));
        assertNull("levelled, the ground is too steep", plan(terrace.replace("\"levelLand\":false,", ""), steep, 1));
    }

    @Test
    public void withoutLevellingTheHillIsOnlyCutWherePiecesStand() {
        object("deck", 9, 6, 9, false, door(DoorSide.EAST, 8, 1, 4, 1, 2), door(DoorSide.WEST, 0, 1, 4, 1, 2), door(DoorSide.NORTH, 4, 1, 0, 1, 2));
        LayoutTerrain slope = SampleLand.slope(0.7);
        for (boolean dig : List.of(false, true)) {
            for (long seed = 0; seed < SEEDS; seed++) {
                Built built = built("""
                        {"count":5,"levelLand":false,"dig":%s,"start":[{"place":["deck"],"sink":1}],"pieces":[{"place":["deck"],"sink":1}]}""".formatted(dig), slope, seed);
                int cut = 0;
                for (long at : built.world().written.keySet()) {
                    int x = DugWorld.x(at);
                    int y = DugWorld.y(at);
                    int z = DugWorld.z(at);
                    boolean land = y <= slope.ground(x, z);
                    FittedPiece piece = built.pieces().stream().filter(other -> other.columns().contains(x, z)).findFirst().orElse(null);
                    assertTrue("nothing beside, over or under the pieces changes: " + x + "," + y + "," + z,
                            piece != null && y >= piece.box().minY() && y <= piece.box().maxY() || !land && built.world().block(x, y, z).isEmpty());
                    boolean inside = piece != null && piece.box().columns().grown(-1).contains(x, z) && y > piece.box().minY() && y < piece.box().maxY();
                    cut += land && inside ? 1 : 0;
                }
                assertTrue("dug out where the doors lead", cut > 0);
            }
        }
    }

    @Test
    public void withoutLevellingAHeightBandHoldsTheStart() {
        LayoutPlan plan = layout(TOWER.formatted(",\"levelLand\":false,\"dig\":true")).plan(band(SampleLand.flat(), 20, 3));
        FittedPiece base = ((AssemblyDrawing) plan.drawing()).pieces().getFirst();
        assertEquals(20, base.ground());
        DugWorld world = DugWorld.solid(SampleLand.flat()).build(DungeonSamples.data, "test", plan);
        assertTrue(world.isDug(base.x(), 22, base.z()));
        assertEquals("no ground is touched far over it", 0, plan.ground().size());
    }

    @Test
    public void withoutLevellingAHeightBandHoldsTheStartOverLandAndWaterToo() {
        String tower = TOWER.formatted(",\"levelLand\":false");
        LayoutTerrain sea = new SampleLand((x, z) -> 30, 50);
        for (LayoutTerrain land : List.of(SampleLand.flat(), SampleLand.hills(2), sea)) {
            for (int height : new int[]{27, 29, 30, 31, 49, 50, 51, 69, 70, 71, 73, 120, 230}) {
                LayoutPlan plan = layout(tower).plan(band(land, height, height));
                assertNotNull(land + " at " + height, plan);
                assertEquals(height, ((AssemblyDrawing) plan.drawing()).pieces().getFirst().ground());
                assertEquals("no way leads to its door", null, ((AssemblyDrawing) plan.drawing()).pieces().getFirst().doorstep());
            }
        }
        assertNull("one that starts on the ground keeps out of the water", plan(tower, sea, 1));
        assertTrue("and on the ground otherwise", ((AssemblyDrawing) plan(tower, SampleLand.flat(), 1).drawing()).pieces().getFirst().ground() == 70);
    }

    @Test
    public void dungeonsKeepQuietAboutFlatDoors() {
        PieceCatalog walls = new WallDoors(pieces);
        assertEquals(1, walls.doors("house").size());
        assertEquals(BlockFace.NORTH, walls.doors("house").getFirst().side());
        assertEquals(pieces.size("house"), walls.size("house"));
    }

    @Test
    public void theSameSeedPlansTheSame() {
        for (String json : List.of(TOWER.formatted(""), TOWER.formatted(",\"levelLand\":false"))) {
            LayoutPlan first = plan(json, SampleLand.hills(1), 5);
            assertEquals(first.pieces(), plan(json, SampleLand.hills(1), 5).pieces());
            assertNotEquals(first.pieces(), plan(json, SampleLand.hills(1), 6).pieces());
        }
    }

    @Test
    public void twoHundredPiecesDoNotOverlap() {
        object("hall", 7, 6, 9, false, door(DoorSide.SOUTH, 2, 1, 8, 3, 3), door(DoorSide.NORTH, 2, 1, 0, 3, 3), flat(DoorSide.UP, 2, 5, 3, 3, 3), flat(DoorSide.DOWN, 2, 0, 3, 3, 3));
        object("cross", 9, 6, 9, false, door(DoorSide.SOUTH, 3, 1, 8, 3, 3), door(DoorSide.NORTH, 3, 1, 0, 3, 3), door(DoorSide.EAST, 8, 1, 3, 3, 3), door(DoorSide.WEST, 0, 1, 3, 3, 3));
        List<FittedPiece> all = built("""
                {"count":200,"buried":true,"cover":1,"depth":40,"start":[{"place":["cross"]}],"pieces":[{"place":["hall"]},{"place":["cross"]}]}""", SampleLand.flat(), 1).pieces();
        assertEquals(200, all.size());
        for (int one = 0; one < all.size(); one++) {
            for (int two = 0; two < one; two++) {
                assertFalse(all.get(one).box().intersects(all.get(two).box(), 0));
            }
        }
        assertTrue(all.stream().map(FittedPiece::y).distinct().count() > 3);
    }

    private static IrisObjectDoor flat(DoorSide side, int x, int y, int z, int width, int length) {
        return door(side, x, y, z, width, length);
    }

    private Built built(String json, LayoutTerrain land, long seed) {
        LayoutPlan plan = plan(json, land, seed);
        assertNotNull("seed " + seed + " " + json, plan);
        return new Built(plan, (AssemblyDrawing) plan.drawing(), DugWorld.solid(land).build(DungeonSamples.data, "test", plan));
    }

    private LayoutPlan plan(String json, LayoutTerrain land, long seed) {
        LayoutContext context = context(land, seed, JoinLog.NONE);
        LayoutPlan plan = layout(json).plan(context);
        assertTrue(plan == null || context.reach().contains(plan.bounds()));
        return plan;
    }

    private LayoutContext context(LayoutTerrain land, long seed, JoinLog log) {
        return new LayoutContext(DungeonSamples.data, 0, land.ground(0, 0), 0, false, RADIUS, seed, false, ProceduralInputs.NONE, land, pieces, new SiteObjects(DungeonSamples.data), new LayoutObjections(), log);
    }

    /** A site of a placement that gives it a height of its own. */
    private LayoutContext band(LayoutTerrain land, int height, long seed) {
        return new LayoutContext(DungeonSamples.data, 0, height, 0, true, RADIUS, seed, false, ProceduralInputs.NONE, land, pieces, new SiteObjects(DungeonSamples.data), new LayoutObjections(), JoinLog.NONE);
    }

    private static IrisAssemblyLayout layout(String json) {
        return DungeonSamples.gson.fromJson(json, IrisAssemblyLayout.class);
    }

    /** A hollow object, or one of two solid layers when it is no higher. */
    private void object(String key, int width, int height, int depth, boolean opening, IrisObjectDoor... doors) {
        IrisObject object = DungeonSamples.shell(width, height, depth, opening);
        object.setLoadKey(key);
        if (height <= 2) {
            object.getBlocks().put(new IrisBlockVector(0, 0, 0), B.getState("minecraft:cobblestone"));
        }
        doReturn(object).when(DungeonSamples.data).load(IrisObject.class, key, false);
        pieces.with(key, width, depth, height).doors(key, doors);
    }
}
