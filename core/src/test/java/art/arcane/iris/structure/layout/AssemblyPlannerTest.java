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
import art.arcane.iris.pack.PackLimits;
import art.arcane.iris.spi.IrisPlatforms;
import art.arcane.iris.structure.layout.DugWorld.Spot;
import art.arcane.iris.structure.layout.PieceCatalog.PieceSize;
import art.arcane.iris.structure.object.IrisObject;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static art.arcane.iris.structure.layout.PieceDoorTest.door;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.doReturn;

public class AssemblyPlannerTest {
    private static final long SEEDS = 24;
    private static final int RADIUS = 64;
    private static final int COVER = 2;
    /** How far the ground around the house reaches up its walls. */
    private static final int CELLAR = 8;
    private static final String PIECES = """
            "pieces":[{"place":["hall"],"weight":3},{"place":["cross"],"weight":2},{"place":["stairs"],"max":2},{"place":["vault"],"min":1,"max":1,"zone":[0.6,1]}]""";
    private static final String BURIED = """
            {"count":[8,12],"buried":true,"cover":2,"start":[{"place":["cross"]}],%s%s}""";
    private static final String HALF_BURIED = """
            {"count":[7,10],"buried":true,"cover":2,"start":[{"place":["house"],"sink":8}],%s%s}""";
    private static final String SURFACE = """
            {"count":[5,8],"start":[{"place":["gate"],"sink":1}],"pieces":[{"place":["hall"],"weight":3,"sink":1},{"place":["cross"],"sink":1},{"place":["vault"],"min":1,"max":1,"sink":1}]%s}""";

    private SamplePieces pieces;

    /** An assembly that was planned and built. */
    private record Built(String name, LayoutPlan plan, AssemblyDrawing drawing, DugWorld world, LayoutTerrain land) {
        List<FittedPiece> pieces() {
            return drawing.pieces();
        }

        List<FittedPiece> all() {
            List<FittedPiece> all = new ArrayList<>(pieces());
            all.addAll(drawing.caps());
            return all;
        }
    }

    @Before
    public void bind() {
        DungeonSamples.bind();
        pieces = new SamplePieces();
        object("hall", 7, 6, 9, DungeonSamples.shell(7, 6, 9, false), door(DoorSide.SOUTH, 2, 1, 8, 3, 3), door(DoorSide.NORTH, 2, 1, 0, 3, 3));
        object("cross", 9, 6, 9, DungeonSamples.shell(9, 6, 9, false), door(DoorSide.SOUTH, 3, 1, 8, 3, 3), door(DoorSide.NORTH, 3, 1, 0, 3, 3),
                door(DoorSide.EAST, 8, 1, 3, 3, 3), door(DoorSide.WEST, 0, 1, 3, 3, 3));
        object("stairs", 5, 12, 12, stairs(), door(DoorSide.SOUTH, 1, 7, 11, 3, 3), door(DoorSide.NORTH, 1, 1, 0, 3, 3));
        object("vault", 11, 6, 10, DungeonSamples.shell(11, 6, 10, false), door(DoorSide.SOUTH, 4, 1, 9, 3, 3));
        object("niche", 5, 5, 3, DungeonSamples.shell(5, 5, 3, false), door(DoorSide.SOUTH, 1, 1, 2, 3, 3));
        object("gate", 9, 6, 9, DungeonSamples.shell(9, 6, 9, true), door(DoorSide.SOUTH, 4, 1, 8, 1, 2).setKind("front"), door(DoorSide.NORTH, 3, 1, 0, 3, 3),
                door(DoorSide.EAST, 8, 1, 3, 3, 3), door(DoorSide.WEST, 0, 1, 3, 3, 3));
        object("house", 11, 16, 11, house(), door(DoorSide.SOUTH, 5, CELLAR, 10, 1, 2).setKind("front"), door(DoorSide.NORTH, 4, 1, 0, 3, 3), door(DoorSide.EAST, 10, 1, 4, 3, 3));
        object("sluice", 7, 6, 7, DungeonSamples.shell(7, 6, 7, false), door(DoorSide.SOUTH, 2, 1, 6, 3, 3).setKind("sewer"));
    }

    @After
    public void unbind() {
        IrisPlatforms.unbind();
    }

    @Test
    public void theSameSeedPlansTheSameAssembly() {
        for (String json : layouts("")) {
            for (long seed = 0; seed < 4; seed++) {
                Built one = built(json, SampleLand.flat(), seed);
                Built two = built(json, SampleLand.flat(), seed);
                assertEquals(one.plan().pieces(), two.plan().pieces());
                assertEquals(one.world().written, two.world().written);
            }
        }
    }

    @Test
    public void piecesMeetDoorToDoorAndNeverOverlap() {
        for (Built built : sites(",\"caps\":[{\"place\":[\"niche\"]}]")) {
            List<FittedPiece> all = built.all();
            for (int one = 0; one < all.size(); one++) {
                for (int other = one + 1; other < all.size(); other++) {
                    assertFalse(built.name() + " " + all.get(one).box() + " overlaps " + all.get(other).box(), all.get(one).box().intersects(all.get(other).box(), 0));
                }
                for (int door = 0; door < all.get(one).doors().size(); door++) {
                    boolean front = one == 0 && all.get(one).doors().get(door).kind().equals("front");
                    assertEquals(built.name() + " " + all.get(one).option().key() + " door " + door, all.get(one).isUsed(door), front || meetsAny(all, all.get(one), door));
                }
            }
        }
    }

    @Test
    public void everyPieceIsReachedFromTheStart() {
        int stairs = 0;
        for (Built built : sites("")) {
            FittedPiece start = built.pieces().getFirst();
            PieceDoor from = start.doors().stream().filter(door -> door.kind().equals("front")).findFirst().orElseGet(() -> usedDoor(start));
            Set<Spot> walked = built.world().walk(List.of(new Spot(from.middleX() - from.side().stepX(), 2 * from.y(), from.middleZ() - from.side().stepZ())));
            for (FittedPiece piece : built.pieces()) {
                for (int door = 0; door < piece.doors().size(); door++) {
                    PieceDoor listed = piece.doors().get(door);
                    assertEquals(built.name() + " " + piece.option().key() + " at " + piece.box() + " door " + door, piece.isUsed(door),
                            walked.contains(new Spot(listed.middleX(), 2 * listed.y(), listed.middleZ())));
                }
                stairs += piece.option().key().equals("stairs") ? 1 : 0;
            }
        }
        assertTrue(stairs + " stairs", stairs > 20);
    }

    @Test
    public void countMaximumMinimumAndZoneHold() {
        for (Built built : sites("")) {
            List<String> keys = built.pieces().stream().map(piece -> piece.option().key()).toList();
            boolean surface = built.name().startsWith("surface");
            assertTrue(built.name() + " has " + keys, keys.size() >= (surface ? 5 : 7) && keys.size() <= 12);
            assertEquals(built.name(), 1, keys.stream().filter("vault"::equals).count());
            assertTrue(built.name(), keys.stream().filter("stairs"::equals).count() <= 2);
            assertTrue(built.name() + " " + keys, surface || keys.indexOf("vault") >= 0.6 * 6);
        }
    }

    @Test
    public void aSiteWithoutARequiredPieceIsRefused() {
        String lost = PIECES.replace("\"vault\"", "\"sluice\"");
        for (long seed = 0; seed < SEEDS; seed++) {
            assertNotNull(plan(BURIED.formatted(PIECES, ""), SampleLand.flat(), seed, RADIUS));
            LayoutContext context = context(SampleLand.flat(), seed, RADIUS);
            assertNull(layout(BURIED.formatted(lost, "")).plan(context));
            assertEquals(LayoutRefusal.NO_ROOM, context.objections().most());
            assertNull("too little room for eight pieces", plan(BURIED.formatted(PIECES, ""), SampleLand.flat(), seed, 12));
        }
    }

    @Test
    public void aStartThatCannotStandTellsWhy() {
        String surface = SURFACE.formatted("");
        assertRefused(LayoutRefusal.WATER, surface, new SampleLand((x, z) -> 40, 62));
        assertRefused(LayoutRefusal.TOO_STEEP, surface, SampleLand.slope(3));
        assertRefused(LayoutRefusal.WRONG_BIOME, surface, new BorderLand(SampleLand.flat(), -300));
        assertRefused(LayoutRefusal.HOLLOW_GROUND, surface, new HollowLand(SampleLand.flat(), new LayoutBounds(-200, -200, 200, 200), 1, 14));
        assertRefused(LayoutRefusal.NO_OBJECTS, surface.replace("gate", "gone"), SampleLand.flat());
    }

    @Test
    public void buriedPiecesKeepTheirCoverAndStayOffLava() {
        int kept = 0;
        for (long seed = 0; seed < SEEDS; seed++) {
            for (String json : List.of(BURIED.formatted(PIECES, ""), HALF_BURIED.formatted(PIECES, ""))) {
                LayoutTerrain land = lavaAt(SampleLand.hills(seed), 38);
                Built built = build(json, land, seed);
                if (built == null) {
                    continue;
                }
                kept++;
                for (FittedPiece piece : built.pieces()) {
                    assertTrue(built.name() + " stands in lava", piece.box().minY() >= 40);
                    for (int[] column : piece.option().entry().getSink() > 0 ? List.<int[]>of() : DungeonSamples.columns(piece.box().columns())) {
                        GroundColumn shaped = built.plan().ground().at(column[0], column[1]);
                        int ground = shaped == null ? land.ground(column[0], column[1]) : shaped.y();
                        assertTrue(built.name() + " " + (ground - piece.box().maxY()) + " blocks over " + piece.box(), ground - piece.box().maxY() >= COVER);
                    }
                }
            }
        }
        assertTrue(kept + " sites", kept > 30);
    }

    @Test
    public void surfacePiecesStandOnGroundLevelledForThem() {
        int kept = 0;
        for (long seed = 0; seed < SEEDS; seed++) {
            Built built = build(SURFACE.formatted(""), SampleLand.hills(seed), seed);
            if (built == null) {
                continue;
            }
            kept++;
            for (FittedPiece piece : built.pieces()) {
                for (int[] column : DungeonSamples.columns(piece.box().columns())) {
                    assertEquals(built.name(), piece.y(), built.plan().ground().at(column[0], column[1]).y());
                }
            }
        }
        assertTrue(kept + " sites", kept > 12);
    }

    @Test
    public void theFrontDoorOfAStartOnTheSurfaceLeadsOutside() {
        for (String json : List.of(SURFACE.formatted(""), HALF_BURIED.formatted(PIECES, ""))) {
            for (long seed = 0; seed < SEEDS; seed++) {
                Built built = built(json, SampleLand.flat(), seed);
                PieceDoor front = built.pieces().getFirst().doors().getFirst();
                Set<Spot> walked = built.world().walk(front.middleX() + front.side().stepX(), front.middleZ() + front.side().stepZ());
                for (FittedPiece piece : built.pieces()) {
                    PieceDoor door = usedDoor(piece);
                    assertTrue(built.name() + " " + piece.option().key() + " " + door, walked.contains(new Spot(door.middleX(), 2 * door.y(), door.middleZ())));
                }
            }
        }
    }

    @Test
    public void aHalfBuriedSiteStartsAtTheSurfaceAndGoesOnBelow() {
        for (long seed = 0; seed < SEEDS; seed++) {
            Built built = built(HALF_BURIED.formatted(PIECES, ""), SampleLand.flat(), seed);
            assertEquals("the cellar lies in the ground", 70 + 1 - CELLAR, built.pieces().getFirst().y());
            for (FittedPiece piece : built.pieces().subList(1, built.pieces().size())) {
                assertTrue(built.name() + " " + piece.box(), piece.box().maxY() <= 70 - COVER);
            }
        }
    }

    @Test
    public void aBuriedStartLiesAtItsDepth() {
        for (int depth : new int[]{12, 30}) {
            Built built = built(BURIED.formatted(PIECES, ",\"depth\":" + depth), SampleLand.flat(), 3);
            assertEquals(70 - depth, built.pieces().getFirst().lowestDoor() - 1);
        }
        LayoutContext deep = new LayoutContext(DungeonSamples.data, 0, 20, 0, true, RADIUS, 3, false, ProceduralInputs.NONE, SampleLand.flat(), pieces, new SiteObjects(DungeonSamples.data), new LayoutObjections(), JoinLog.NONE);
        LayoutPlan plan = layout(BURIED.formatted(PIECES, "")).plan(deep);
        assertEquals("an underground placement brings its own height", 20, ((AssemblyDrawing) plan.drawing()).pieces().getFirst().lowestDoor() - 1);
    }

    @Test
    public void theRestOfAPieceStaysClosedOrIsCapped() {
        int caps = 0;
        for (Built built : sites(",\"caps\":[{\"place\":[\"niche\"]}]")) {
            caps += built.drawing().caps().size();
            for (FittedPiece piece : built.all()) {
                LayoutBounds walls = piece.box().columns();
                for (int door = 0; door < piece.doors().size(); door++) {
                    PieceDoor listed = piece.doors().get(door);
                    for (int[] column : DungeonSamples.columns(listed.columns())) {
                        for (int y = listed.y(); y < listed.y() + listed.height(); y++) {
                            assertEquals(built.name() + " " + piece.option().key() + " in " + walls + " door " + door, piece.isUsed(door), built.world().block(column[0], y, column[1]).isEmpty());
                        }
                    }
                }
            }
        }
        assertTrue(caps + " caps", caps > 40);
    }

    @Test
    public void aCapStaysAsSavedBehindItsDoorway() {
        IrisObject wall = DungeonSamples.wall();
        object("niche", 5, 5, 3, wall, door(DoorSide.SOUTH, 1, 1, 2, 3, 3));
        int caps = 0;
        for (boolean dig : new boolean[]{false, true}) {
            for (Built built : sites(",\"dig\":" + dig + ",\"caps\":[{\"place\":[\"niche\"]}]")) {
                for (FittedPiece cap : built.drawing().caps()) {
                    DungeonSamples.assertAsSaved(built.name(), built.world(), cap, wall);
                    caps++;
                }
            }
        }
        assertTrue(caps + " caps", caps > 80);
    }

    @Test
    public void whatAnObjectLeavesFreeIsOnlyDugOutWhenAskedTo() {
        IrisObject corner = DungeonSamples.shell(7, 6, 9, false);
        for (int y = 0; y < 6; y++) {
            for (int[] column : DungeonSamples.columns(new LayoutBounds(2, 2, 3, 4))) {
                corner.getBlocks().remove(new IrisBlockVector(column[0], y - 3, column[1]));
            }
        }
        for (int z = 6; z < 8; z++) {
            for (int y = 0; y < 6; y++) {
                put(corner, 4, y, z, "minecraft:cobblestone");
            }
        }
        for (int x = 4; x < 7; x++) {
            for (int y = 0; y < 6; y++) {
                put(corner, x, y, 5, "minecraft:cobblestone");
            }
        }
        object("hall", 7, 6, 9, corner, door(DoorSide.SOUTH, 1, 1, 8, 3, 3), door(DoorSide.NORTH, 2, 1, 0, 3, 3));
        for (boolean dig : new boolean[]{false, true}) {
            int halls = 0;
            Built built = built(BURIED.formatted(PIECES, ",\"dig\":" + dig), SampleLand.flat(), 5);
            for (FittedPiece piece : built.pieces()) {
                if (piece.option().key().equals("hall")) {
                    LayoutBounds outside = new PieceSize(1, 1, 1, 0).footprint(3, 3, BlockFace.SOUTH);
                    PieceDoor at = new PieceDoor(BlockFace.SOUTH, outside, 0, 1, "").turned(piece.front()).movedBy(piece.x(), piece.y(), piece.z());
                    assertEquals(dig, built.world().isDug(at.middleX(), at.y() + 2, at.middleZ()));
                    halls++;
                }
            }
            assertTrue(halls > 0);
        }
    }

    @Test
    public void cavesAreClosedOffFromTheRoomsAndNothingIsBuiltInTheOpen() {
        DugWorld.Caves caves = (x, y, z) -> (Math.floorMod(x, 16) < 6 || Math.floorMod(z, 14) < 5) && y < 66 ? "" : null;
        for (String json : layouts("")) {
            for (long seed = 0; seed < 6; seed++) {
                LayoutPlan plan = plan(json, SampleLand.flat(), seed, RADIUS);
                Built built = new Built("caves " + seed, plan, (AssemblyDrawing) plan.drawing(), new DugWorld(SampleLand.flat(), caves).build(DungeonSamples.data, "test", plan), SampleLand.flat());
                for (long at : built.world().written.keySet()) {
                    boolean inside = built.all().stream().anyMatch(piece -> piece.box().columns().contains(DugWorld.x(at), DugWorld.z(at)));
                    assertTrue(built.name() + " builds over the ground at " + DugWorld.x(at) + "," + DugWorld.y(at) + "," + DugWorld.z(at),
                            inside || DugWorld.y(at) <= 70 || built.world().block(DugWorld.x(at), DugWorld.y(at), DugWorld.z(at)).isEmpty());
                }
            }
        }
    }

    @Test
    public void evenSizedPiecesStayFlushInEveryTurn() {
        PieceSize even = new PieceSize(4, 6, 2, 0);
        assertEquals(new LayoutBounds(8, 27, 11, 32), even.footprint(10, 30, BlockFace.SOUTH));
        for (PieceSize size : List.of(even, new PieceSize(5, 8, 3, 0), new PieceSize(6, 5, 3, 0))) {
            SamplePieces catalog = new SamplePieces().with("box", size.width(), size.depth(), size.height())
                    .doors("box", door(DoorSide.SOUTH, 1, 0, size.depth() - 1, 2, 2), door(DoorSide.EAST, size.width() - 1, 0, 2, 2, 2), door(DoorSide.WEST, 0, 0, 1, 2, 2));
            List<PieceDoor> listed = catalog.doors("box");
            PieceDraw.Option option = new PieceDraw.Option("box", size, new IrisLayoutPiece());
            for (BlockFace front : DungeonFloor.SIDES) {
                FittedPiece first = new FittedPiece(option, listed, 10, 20, 30, front);
                for (int out = 0; out < listed.size(); out++) {
                    for (int in = 0; in < listed.size(); in++) {
                        FittedPiece next = FittedPiece.joined(option, listed, in, new JoinDraw.Exit(first.doors().get(out), first.box(), first.front(), null), first.front());
                        assertTrue(front + " " + out + " to " + in, next.meets(in, first, out));
                        assertFalse(front + " " + out + " to " + in, next.box().intersects(first.box(), 0));
                    }
                }
            }
        }
    }

    @Test
    public void theLargestWeightsDoNotOverflow() {
        Set<String> drawn = new HashSet<>();
        String heavy = """
                {"count":4,"buried":true,"start":[{"place":["cross"]}],"pieces":[{"place":["hall"],"weight":2147483647},{"place":["stairs"],"weight":2147483647},{"place":["cross"],"weight":2147483647}]}""";
        for (long seed = 0; seed < SEEDS; seed++) {
            built(heavy, SampleLand.flat(), seed).pieces().forEach(piece -> drawn.add(piece.option().key()));
        }
        assertEquals(Set.of("hall", "stairs", "cross"), drawn);
    }

    @Test
    public void numbersOutOfRangeAreHeldToTheLimits() {
        String wild = """
                {"count":100000,"buried":true,"depth":-500,"cover":-3,"start":[{"place":["cross"]}],"pieces":[{"place":["hall"]},{"place":["cross"],"weight":4}]}""";
        IrisAssemblyLayout layout = layout(wild);
        LayoutPlan plan = layout.plan(new LayoutContext(DungeonSamples.data, 0, 70, 0, 400, 1, false, ProceduralInputs.NONE, SampleLand.flat(), pieces));
        List<FittedPiece> built = ((AssemblyDrawing) plan.drawing()).pieces();
        assertEquals(PackLimits.MAX_ASSEMBLY_PIECES, built.size());
        assertTrue(built.stream().allMatch(piece -> piece.box().maxY() <= 70 - PackLimits.MIN_ASSEMBLY_COVER));
    }

    @Test
    public void aStartMayStandAlone() {
        Built built = built("{\"count\":1,\"start\":[{\"place\":[\"gate\"],\"sink\":1}]}", SampleLand.flat(), 1);
        assertEquals(1, built.pieces().size());
    }

    @Test
    public void aStartWithNothingToGoOnNeedsNoDoors() {
        object("tomb", 9, 7, 11, DungeonSamples.shell(9, 7, 11, false));
        Built surface = built("{\"count\":1,\"start\":[{\"place\":[\"tomb\"],\"sink\":1}]}", SampleLand.hills(3), 3);
        assertEquals(1, surface.pieces().size());
        assertNull(surface.pieces().getFirst().doorstep());

        LayoutContext band = new LayoutContext(DungeonSamples.data, 0, 20, 0, true, RADIUS, 3, false, ProceduralInputs.NONE, SampleLand.flat(), pieces, new SiteObjects(DungeonSamples.data), new LayoutObjections(), JoinLog.NONE);
        LayoutPlan plan = layout("{\"count\":1,\"buried\":true,\"start\":[{\"place\":[\"tomb\"]}]}").plan(band);
        AssemblyDrawing drawing = (AssemblyDrawing) plan.drawing();
        FittedPiece tomb = drawing.pieces().getFirst();
        assertEquals("its lowest layer is the floor", 20, tomb.y());
        assertEquals(List.of(20), drawing.floors());
        assertEquals(20, drawing.places().getFirst().floor());
        assertEquals(tomb.x(), drawing.places().getFirst().x());
        DugWorld world = DugWorld.solid(SampleLand.flat()).build(DungeonSamples.data, "test", plan);
        assertTrue("the room is dug", world.isDug(tomb.x(), 22, tomb.z()));
        assertFalse(world.isDug(tomb.box().columns().minX() - 1, 22, tomb.z()));
    }

    @Test
    public void aStartThatOthersGoOnFromStillNeedsDoors() {
        object("tomb", 9, 7, 11, DungeonSamples.shell(9, 7, 11, false));
        LayoutContext context = context(SampleLand.flat(), 1, RADIUS);
        assertNull(layout("{\"count\":1,\"buried\":true,\"start\":[{\"place\":[\"tomb\"]}],\"pieces\":[{\"place\":[\"hall\"]}]}").plan(context));
        assertEquals(LayoutRefusal.NO_OBJECTS, context.objections().most());
    }

    private static PieceDoor usedDoor(FittedPiece piece) {
        for (int door = 0; door < piece.doors().size(); door++) {
            if (piece.isUsed(door)) {
                return piece.doors().get(door);
            }
        }
        throw new AssertionError(piece.option().key() + " has no door in use");
    }

    private static boolean meetsAny(List<FittedPiece> all, FittedPiece piece, int door) {
        for (FittedPiece other : all) {
            for (int index = 0; index < other.doors().size(); index++) {
                if (other != piece && other.isUsed(index) && piece.meets(door, other, index)) {
                    return true;
                }
            }
        }
        return false;
    }

    private void assertRefused(LayoutRefusal reason, String json, LayoutTerrain land) {
        LayoutContext context = context(land, 5, RADIUS);
        assertNull(layout(json).plan(context));
        assertEquals(reason, context.objections().most());
    }

    private static LayoutTerrain lavaAt(SampleLand land, int y) {
        return new LayoutTerrain() {
            @Override
            public int ground(int x, int z) {
                return land.ground(x, z);
            }

            @Override
            public int waterSurface(int x, int z) {
                return land.waterSurface(x, z);
            }

            @Override
            public int minY() {
                return land.minY();
            }

            @Override
            public int maxY() {
                return land.maxY();
            }

            @Override
            public int lavaSurface() {
                return y;
            }
        };
    }

    private List<Built> sites(String more) {
        List<Built> sites = new ArrayList<>();
        for (String json : layouts(more)) {
            for (long seed = 0; seed < SEEDS; seed++) {
                sites.add(built(json, SampleLand.flat(), seed));
            }
        }
        return sites;
    }

    private static List<String> layouts(String more) {
        return List.of(BURIED.formatted(PIECES, more), SURFACE.formatted(more.replace("[\"niche\"]", "[\"niche\"],\"sink\":1")), HALF_BURIED.formatted(PIECES, more));
    }

    private Built built(String json, LayoutTerrain land, long seed) {
        Built built = build(json, land, seed);
        assertNotNull("seed " + seed + " " + json, built);
        return built;
    }

    private Built build(String json, LayoutTerrain land, long seed) {
        LayoutPlan plan = plan(json, land, seed, RADIUS);
        String kind = !json.contains("buried") ? "surface" : json.contains("house") ? "half buried" : "buried";
        return plan == null ? null : new Built(kind + " seed " + seed, plan, (AssemblyDrawing) plan.drawing(), DugWorld.solid(land).build(DungeonSamples.data, "test", plan), land);
    }

    private LayoutPlan plan(String json, LayoutTerrain land, long seed, int radius) {
        LayoutContext context = context(land, seed, radius);
        LayoutPlan plan = layout(json).plan(context);
        assertTrue(plan == null || context.reach().contains(plan.bounds()));
        return plan;
    }

    private LayoutContext context(LayoutTerrain land, long seed, int radius) {
        return new LayoutContext(DungeonSamples.data, 0, land.ground(0, 0), 0, radius, seed, false, ProceduralInputs.NONE, land, pieces);
    }

    private static IrisAssemblyLayout layout(String json) {
        return DungeonSamples.gson.fromJson(json, IrisAssemblyLayout.class);
    }

    private void object(String key, int width, int height, int depth, IrisObject object, IrisObjectDoor... doors) {
        doReturn(object).when(DungeonSamples.data).load(IrisObject.class, key, false);
        pieces.with(key, width, depth, height).doors(key, doors);
    }

    /** Down from the front to the back. */
    private static IrisObject stairs() {
        IrisObject stairs = DungeonSamples.shell(5, 12, 12, false);
        for (int x = 1; x < 4; x++) {
            for (int z = 4; z < 11; z++) {
                int floor = Math.min(6, z - 3);
                for (int y = 1; y <= floor; y++) {
                    put(stairs, x, y, z, y == floor && z < 10 ? "minecraft:stone_stairs[facing=south,half=bottom,shape=straight,waterlogged=false]" : "minecraft:cobblestone");
                }
            }
        }
        return stairs;
    }

    /** A room over a cellar, with a ladder between them. */
    private static IrisObject house() {
        IrisObject house = DungeonSamples.shell(11, 16, 11, false);
        for (int x = 1; x < 10; x++) {
            for (int z = 1; z < 10; z++) {
                put(house, x, CELLAR - 1, z, "minecraft:spruce_planks");
            }
        }
        for (int y = 1; y < CELLAR; y++) {
            put(house, 1, y, 1, "minecraft:ladder[facing=south,waterlogged=false]");
        }
        return house;
    }

    private static void put(IrisObject object, int x, int y, int z, String block) {
        object.getBlocks().put(new IrisBlockVector(x - object.getW() / 2, y - object.getH() / 2, z - object.getD() / 2), B.getState(block));
    }
}
