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
import art.arcane.iris.generation.procedural.GameLikeBlocks;
import art.arcane.iris.generation.procedural.ProceduralInputs;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.pack.loading.ResourceLoader;
import art.arcane.iris.spi.IrisPlatforms;
import art.arcane.iris.structure.layout.DungeonLink.Kind;
import art.arcane.iris.structure.layout.DungeonLink.Step;
import art.arcane.iris.structure.layout.DugWorld.Spot;
import art.arcane.iris.structure.object.IrisObject;
import art.arcane.volmlib.util.math.RNG;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import org.junit.AfterClass;
import org.junit.BeforeClass;
import org.junit.Test;

import java.io.File;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.OptionalDouble;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.CALLS_REAL_METHODS;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.withSettings;

/** Digs crypts, dungeons, mines and ones with settings drawn from the seed into made-up land, and walks through them. */
public class DungeonLayoutTest {
    private static final int X = 100;
    private static final int Z = -60;
    private static final int RADIUS = 80;
    private static final int COVER = 3;
    private static final int HUT = 11;

    private static final String LOOT = """
            {"at":"WALL","count":[[0,0],[1,4]],"blocks":[{"fixture":{"block":"minecraft:chest","loot":["chests/any"]}}]}""";
    private static final String FURNITURE = """
            {"at":"CORNER","count":3,"blocks":[{"fixture":{"block":"minecraft:barrel"}}]},
            {"at":"WALL","row":[1,4],"count":[2,8],"blocks":[{"fixture":{"block":"minecraft:bookshelf"}},{"up":1,"fixture":{"block":"minecraft:bookshelf"}}]},
            {"at":"ROWS","count":4,"blocks":[{"form":"SLAB"},{"out":1,"form":"STAIRS"}]},{"at":"MIDDLE","blocks":[{"form":"FENCE"}]}""";
    private static final String CRYPT = """
            {"count":6,"branches":0.35,"loops":0.2,"spacing":[6,9],"depth":13,"cover":3,"entrance":{"way":"STAIRS","top":[{"place":["hut"]}]},
             "corridor":{"width":3,"height":4,"supports":4},
             "chambers":[{"weight":3,"width":[7,9],"length":[7,11],"height":[4,5],"furniture":[%s]},{"shape":"CROSS","width":11,"length":11,"height":5,"max":1}],
             "endChamber":{"shape":"HALL","width":11,"length":15,"height":6},
             "contents":[{"area":"ROOMS","at":"WALL","objects":[{"place":["tomb"]}],"count":[[0,1],[1,3]]},{"area":"ROOMS","furniture":[%s]},
              {"area":"END","at":"FAR_WALL","objects":[{"place":["tomb"]}]}]}""".formatted(FURNITURE, LOOT);
    private static final String DUNGEON = """
            {"count":[16,20],"levels":3,"branches":0.4,"loops":0.3,"spacing":[7,12],"depth":[15,18],"cover":3,"entrance":{"way":"STAIRS"},
             "corridor":{"width":3,"height":4,"supports":5,"doors":0.5},
             "chambers":[{"weight":3,"width":[5,7],"length":[5,7],"height":4,"furniture":[%s]},{"shape":"ROUND","width":[9,13],"length":[9,13],"height":6},
              {"shape":"HALL","width":11,"length":[13,17],"height":6,"max":2},{"shape":"CROSS","width":13,"length":13,"height":6,"max":2}],
             "rooms":[{"place":["cell"],"min":2,"max":3,"zone":[0.2,1]}],
             "contents":[{"area":"ROOMS","furniture":[%s]},{"area":"CORRIDORS","furniture":[{"at":"WALL","chance":0.5,"blocks":[{"fixture":{"block":"minecraft:barrel"}}]}]}]}""".formatted(FURNITURE, LOOT);
    private static final String MINE = """
            {"count":[9,12],"levels":2,"branches":0.45,"loops":0.35,"spacing":[10,16],"depth":[18,24],"cover":3,"entrance":{"way":"SHAFT","top":[{"place":["hut"]}]},
             "corridor":{"style":"TUNNEL","width":3,"height":4,"supports":5,"rails":0.8},
             "chambers":[{"rough":true,"width":[7,11],"length":[7,11],"height":[4,5],"furniture":[%s]}],"endChamber":{"rough":true,"width":13,"length":15,"height":7},
             "contents":[{"area":"ROOMS","furniture":[%s]}]}""".formatted(FURNITURE, LOOT);
    private static final Map<String, String> KINDS = Map.of("crypt", CRYPT, "dungeon", DUNGEON, "mine", MINE);

    private static final long SEEDS = 10;
    private static final Map<Double, List<Dug>> DUNGEONS = new HashMap<>();

    private static Gson gson;
    private static IrisData data;
    private static final SamplePieces PIECES = new SamplePieces().with("hut", HUT, HUT, 6).with("tomb", 2, 3, 2).with("cell", 9, 7, 6);

    /** A dungeon that was planned and dug, with the way it was asked for. */
    private record Dug(String name, LayoutPlan plan, DungeonMap map, DungeonSetting set, DugWorld world, LayoutTerrain land) {
        /** Everywhere one gets to from the grass before the entrance. */
        Set<Spot> walked() {
            Step first = map.entrance().steps().getFirst();
            boolean topped = plan.pieces().getFirst().key().equals("hut");
            BlockFace out = topped ? plan.pieces().getFirst().front() : first.ahead().opposite();
            int away = topped ? HUT / 2 + 1 : map.entrance().isShaft() ? 2 + map.entrance().spread().high() : 2;
            int surface = ((DungeonDrawing) plan.drawing()).surface();
            return world.walk(List.of(new Spot(first.x() + away * out.stepX(), 2 * surface + 2, first.z() + away * out.stepZ())));
        }
    }

    @BeforeClass
    public static void readPack() {
        new GameLikeBlocks().bind();
        data = mock(IrisData.class, withSettings().stubOnly().defaultAnswer(CALLS_REAL_METHODS));
        doReturn(new File("no-such-pack")).when(data).getDataFolder();
        doReturn(mock(ResourceLoader.class)).when(data).getBlockLoader();
        doReturn(null).when(data).getEngine();
        doReturn(null).when(data).load(eq(IrisObject.class), any(String.class), anyBoolean());
        doReturn(shell(HUT, 6, HUT, true)).when(data).load(IrisObject.class, "hut", false);
        doReturn(shell(9, 6, 7, false)).when(data).load(IrisObject.class, "cell", false);
        doReturn(shell(2, 2, 3, false)).when(data).load(IrisObject.class, "tomb", false);
        gson = new GsonBuilder().registerTypeAdapterFactory(data).create();
        doReturn(gson).when(data).getGson();
    }

    @AfterClass
    public static void unbindPlatform() {
        DUNGEONS.clear();
        IrisPlatforms.unbind();
    }

    /** Walls, a floor and a roof around nothing, with a door in the south if asked for. Its floor is the lowest layer. */
    private static IrisObject shell(int width, int height, int depth, boolean door) {
        IrisObject object = new IrisObject(width, height, depth);
        for (int x = 0; x < width; x++) {
            for (int y = 0; y < height; y++) {
                for (int z = 0; z < depth; z++) {
                    boolean inside = x > 0 && x < width - 1 && y > 0 && y < height - 1 && z > 0 && z < depth - 1;
                    boolean opening = door && x == width / 2 && z == depth - 1 && y > 0 && y < 3;
                    if (!inside && !opening) {
                        object.getBlocks().put(new IrisBlockVector(x - width / 2, y - height / 2, z - depth / 2), B.getState("minecraft:cobblestone"));
                    }
                }
            }
        }
        return object;
    }

    private static IrisDungeonLayout layout(String json) {
        IrisDungeonLayout layout = gson.fromJson(json, IrisDungeonLayout.class);
        for (IrisLayoutPiece piece : layout.pieces()) {
            if (List.of("hut", "cell").contains(piece.getPlace().getFirst())) {
                piece.setSink(1);
            }
        }
        return layout;
    }

    /** A dungeon with settings drawn from the seed. */
    private static String random(long seed) {
        RNG rng = new RNG(seed * 7_919L + 5);
        boolean tunnel = rng.nextInt(3) == 0;
        int width = 1 + rng.nextInt(5);
        int height = 3 + rng.nextInt(4);
        String shapes = "";
        for (DungeonRoomShape shape : DungeonRoomShape.values()) {
            int least = 5 + rng.nextInt(7);
            shapes += (shapes.isEmpty() ? "" : ",") + "{\"shape\":\"" + shape + "\",\"rough\":" + (rng.nextInt(4) == 0) + ",\"width\":[" + least + "," + (least + 6) + "],\"length\":["
                    + least + "," + (least + 8) + "],\"height\":[" + (3 + rng.nextInt(3)) + "," + (6 + rng.nextInt(4)) + "],\"furniture\":[" + FURNITURE + "]}";
        }
        String way = rng.nextBoolean() ? "STAIRS" : "SHAFT";
        return "{\"count\":[5,14],\"levels\":[1,4],\"branches\":" + rng.nextDouble() + ",\"loops\":" + rng.nextDouble() + ",\"spacing\":[4," + (5 + rng.nextInt(12))
                + "],\"depth\":[10,20],\"cover\":" + COVER + ",\"lights\":1,\"entrance\":{\"way\":\"" + way + "\"" + (rng.nextBoolean() ? ",\"top\":[{\"place\":[\"hut\"]}]" : "")
                + "},\"corridor\":{\"style\":\"" + (tunnel ? "TUNNEL" : "VAULT") + "\",\"width\":" + width + ",\"height\":" + height + ",\"supports\":" + rng.nextInt(7)
                + ",\"doors\":" + rng.nextDouble() + ",\"rails\":" + rng.nextDouble() + "},\"chambers\":[" + shapes + "],\"endChamber\":{\"shape\":\""
                + DungeonRoomShape.values()[rng.nextInt(4)] + "\",\"width\":[7,15],\"length\":[7,21],\"height\":[4,9],\"furniture\":[" + FURNITURE + "]},"
                + "\"contents\":[{\"area\":\"ROOMS\",\"furniture\":[" + LOOT + "]},{\"area\":\"END\",\"furniture\":[" + LOOT + "]},{\"area\":\"CORRIDORS\",\"furniture\":["
                + LOOT + "]},{\"area\":\"ROOMS\",\"at\":\"CORNER\",\"count\":[0,2],\"objects\":[{\"place\":[\"tomb\"]}]}]}";
    }

    private static LayoutContext context(LayoutTerrain land, long seed, double decay, int y) {
        return new LayoutContext(data, X, y, Z, RADIUS, seed, false, new ProceduralInputs(Map.of(), null, OptionalDouble.of(decay)), land, PIECES);
    }

    /** Null when the dungeon did not fit. */
    private static Dug dig(String name, String json, LayoutTerrain land, long seed, double decay) {
        IrisDungeonLayout layout = layout(json);
        LayoutContext context = context(land, seed, decay, land.ground(X, Z));
        LayoutPlan plan = layout.plan(context);
        return plan == null ? null : new Dug(name + " seed " + seed + " decay " + decay, plan, ((DungeonDrawing) plan.drawing()).map(),
                ((DungeonDrawing) plan.drawing()).set(), DugWorld.solid(land).build(data, "test", plan), land);
    }

    /** Dungeons of every kind over many seeds, half of them on hills, dug once for all tests. */
    private static List<Dug> dungeons(double decay) {
        return DUNGEONS.computeIfAbsent(decay, worn -> {
            List<Dug> dungeons = new ArrayList<>();
            for (String kind : KINDS.keySet()) {
                for (long seed = 0; seed < SEEDS; seed++) {
                    Dug dug = dig(kind, KINDS.get(kind), seed % 2 == 0 ? SampleLand.flat() : SampleLand.hills(seed), seed, worn);
                    assertNotNull(kind + " seed " + seed + " fits", dug);
                    dungeons.add(dug);
                }
            }
            int fits = 0;
            for (long seed = 0; seed < 3 * SEEDS; seed++) {
                Dug dug = dig("random", random(seed), seed % 2 == 0 ? SampleLand.flat() : SampleLand.hills(seed), seed, worn);
                if (dug != null) {
                    fits++;
                    dungeons.add(dug);
                }
            }
            assertTrue("random dungeons that fit " + fits, fits >= 2.7 * SEEDS);
            return dungeons;
        });
    }

    @Test
    public void theSameSeedDigsTheSameDungeon() {
        for (String kind : KINDS.keySet()) {
            for (long seed = 0; seed < 4; seed++) {
                Dug first = dig(kind, KINDS.get(kind), SampleLand.hills(3), seed, 0.5);
                Dug second = dig(kind, KINDS.get(kind), SampleLand.hills(3), seed, 0.5);
                Dug other = dig(kind, KINDS.get(kind), SampleLand.hills(3), seed + 1, 0.5);

                assertEquals(first.name, first.plan.pieces().toString(), second.plan.pieces().toString());
                assertEquals(first.name, first.world.written, second.world.written);
                assertNotEquals(first.name, first.world.written, other.world.written);
            }
        }
    }

    @Test
    public void everyRoomIsReachedOnFootFromTheEntrance() {
        List<String> failures = new ArrayList<>();
        dungeons(0).forEach(dug -> failures.addAll(cutOff(dug)));
        assertEquals(String.join("\n", failures), 0, failures.size());
    }

    @Test
    public void decayAlwaysLeavesAWay() {
        List<String> failures = new ArrayList<>();
        dungeons(1).forEach(dug -> failures.addAll(cutOff(dug)));
        assertEquals(String.join("\n", failures), 0, failures.size());
    }

    /** What one does not get to: rooms of which most is out of reach, open corridors that are blocked, and chests nobody can open. */
    private static List<String> cutOff(Dug dug) {
        List<String> failures = new ArrayList<>();
        Set<Spot> walked = dug.walked();
        for (DungeonLink link : dug.map.links()) {
            if (link.isCollapsed()) {
                continue;
            }
            for (Step step : link.steps()) {
                int height = 2 * step.floor() + 2;
                if (!walked.contains(new Spot(step.x(), height, step.z()))) {
                    failures.add(dug.name + ": " + link.kind() + " corridor blocked at " + step + " by " + dug.world.material(step.x(), step.floor() + 1, step.z())
                            + "/" + dug.world.material(step.x(), step.floor() + 2, step.z()));
                    break;
                }
            }
        }
        for (DungeonRoom room : dug.map.rooms()) {
            int floor = 0;
            int reached = 0;
            for (int x = room.walls().minX() + 1; x < room.walls().maxX(); x++) {
                for (int z = room.walls().minZ() + 1; z < room.walls().maxZ(); z++) {
                    for (int height = 2 * room.floor() + 2; height <= 2 * room.floor() + 4; height++) {
                        boolean inside = !room.isBuilt() || room.plan(dug.set.spread).isOpen(x, z);
                        if (inside && dug.world.isDug(x, room.floor() + 1, z) && dug.world.isStandable(x, height, z)) {
                            floor++;
                            reached += walked.contains(new Spot(x, height, z)) ? 1 : 0;
                        }
                    }
                }
            }
            if (reached == 0 || reached < 0.8 * floor) {
                failures.add(dug.name + ": " + reached + " of " + floor + " in the room at " + room.walls() + " y " + room.floor() + " " + (room.design() == null ? "object" : room.design().getShape() + " rough " + room.isRough()) + (room.isEnd() ? " end" : ""));
            }
        }
        dug.world.written.forEach((long at, String state) -> {
            if (state.startsWith("minecraft:chest")) {
                boolean beside = false;
                for (BlockFace side : DungeonFloor.SIDES) {
                    for (int height = 2 * DugWorld.y(at) - 1; height <= 2 * DugWorld.y(at) + 1; height++) {
                        beside |= walked.contains(new Spot(DugWorld.x(at) + side.stepX(), height, DugWorld.z(at) + side.stepZ()));
                    }
                }
                if (!beside) {
                    failures.add(dug.name + ": nobody gets to the chest at " + DugWorld.x(at) + "," + DugWorld.y(at) + "," + DugWorld.z(at));
                }
            }
        });
        return failures;
    }

    @Test
    public void everythingStaysInReachWithRockAbove() {
        LayoutBounds reach = new LayoutBounds(X - RADIUS, Z - RADIUS, X + RADIUS, Z + RADIUS);
        dungeons(1).forEach(dug -> {
            for (long at : dug.world.written.keySet()) {
                assertTrue(dug.name + " wrote " + DugWorld.x(at) + "," + DugWorld.z(at) + " outside of " + dug.plan.bounds(), dug.plan.bounds().contains(DugWorld.x(at), DugWorld.z(at)));
                assertTrue(dug.name + " wrote at y " + DugWorld.y(at), reach.contains(DugWorld.x(at), DugWorld.z(at)) && DugWorld.y(at) >= dug.plan.minY() && DugWorld.y(at) <= dug.plan.maxY());
            }
            for (DungeonRoom room : dug.map.rooms()) {
                assertCovered(dug, room.box().columns(), room.box().maxY());
            }
            for (DungeonLink link : dug.map.links()) {
                for (Step step : link.kind() == Kind.ENTRANCE ? List.<Step>of() : link.steps()) {
                    assertCovered(dug, link.spread().across(step.x(), step.z(), step.ahead()), step.floor() + link.height() + 1);
                }
            }
        });
    }

    private static void assertCovered(Dug dug, LayoutBounds columns, int ceiling) {
        for (int x = columns.minX(); x <= columns.maxX(); x++) {
            for (int z = columns.minZ(); z <= columns.maxZ(); z++) {
                int rock = dug.land.ground(x, z) - ceiling;
                assertTrue(dug.name + " " + rock + " blocks over " + columns + " at " + x + "," + ceiling + "," + z, rock >= COVER);
            }
        }
    }

    @Test
    public void roomsAndCorridorsKeepApart() {
        dungeons(0).forEach(dug -> {
            List<DungeonRoom> rooms = dug.map.rooms();
            for (int one = 0; one < rooms.size(); one++) {
                for (DungeonRoom other : rooms.subList(one + 1, rooms.size())) {
                    assertFalse(dug.name + " " + rooms.get(one).box() + " in " + other.box(), rooms.get(one).box().intersects(other.box(), 1));
                }
                assertOpensOnlyAtDoors(dug, rooms.get(one));
            }
        });
    }

    /** Walls have openings where a corridor of the room meets them, and nowhere else. */
    private static void assertOpensOnlyAtDoors(Dug dug, DungeonRoom room) {
        if (!room.isBuilt() || room.isRough()) {
            return;
        }
        LayoutBounds walls = room.walls();
        for (int x = walls.minX(); x <= walls.maxX(); x++) {
            for (int z = walls.minZ(); z <= walls.maxZ(); z++) {
                if (walls.grown(-1).contains(x, z)) {
                    continue;
                }
                int column = x;
                int row = z;
                boolean door = room.doors().entrySet().stream().anyMatch(entry -> RoomMason.doorway(room, entry.getKey(), entry.getValue().spread(), 1).contains(column, row));
                for (int y = room.floor() + 1; y <= room.floor() + room.height(); y++) {
                    assertTrue(dug.name + " " + room.box() + " is open at " + x + "," + y + "," + z, door || !dug.world.isDug(x, y, z));
                }
            }
        }
    }

    @Test
    public void thereAreLoopsAndSideBranches() {
        dungeons(0).forEach(dug -> {
            long ways = dug.map.links().stream().filter(link -> link.kind() == Kind.WAY).count();
            assertEquals(dug.name + " joins every room once", dug.map.rooms().size() - 1, ways);
        });
        int loops = 0;
        int rooms = 0;
        int branches = 0;
        for (long seed = 0; seed < 20; seed++) {
            DungeonMap map = dig("dungeon", DUNGEON, SampleLand.flat(), seed, 0).map;
            loops += (int) map.links().stream().filter(link -> link.kind() == Kind.LOOP).count();
            rooms += map.rooms().size();
            branches += (int) map.rooms().stream().filter(room -> !room.isEnd() && room.doors().size() == 1).count();
            assertEquals("three levels", 3, map.rooms().stream().mapToInt(DungeonRoom::floor).distinct().count());
        }
        assertTrue(loops + " loops for " + rooms + " rooms", loops > 0.2 * rooms && loops <= 0.35 * rooms);
        assertTrue(branches + " rooms at the end of a branch", branches > 20);
    }

    @Test
    public void withoutLoopsThereIsOneWayToEveryRoom() {
        for (long seed = 0; seed < 10; seed++) {
            Dug dug = dig("tree", DUNGEON.replace("\"loops\":0.3", "\"loops\":0"), SampleLand.flat(), seed, 0);
            assertTrue(dug.map.links().stream().noneMatch(link -> link.kind() == Kind.LOOP));
        }
    }

    @Test
    public void wallsAndFloorsStandWhereACaveCrosses() {
        LayoutTerrain land = SampleLand.flat();
        for (String kind : KINDS.keySet()) {
            for (double decay : new double[]{0, 0.8}) {
                LayoutPlan plan = layout(KINDS.get(kind)).plan(context(land, 11, decay, 70));
                DugWorld world = new DugWorld(land, (x, y, z) -> y < 66 && y > 20 && Math.floorMod(x + 2 * z, 23) < 9 ? "" : null).build(data, "test", plan);

                int crossed = 0;
                for (long at : world.dug) {
                    if (!world.block(DugWorld.x(at), DugWorld.y(at), DugWorld.z(at)).isEmpty()) {
                        continue;
                    }
                    for (int[] step : Excavation.AROUND) {
                        int x = DugWorld.x(at) + step[0];
                        int y = DugWorld.y(at) + step[1];
                        int z = DugWorld.z(at) + step[2];
                        assertFalse(kind + " decay " + decay + " is open to a cave at " + x + "," + y + "," + z, world.isOpen(x, y, z));
                        crossed += y < 66 && y > 20 && Math.floorMod(x + 2 * z, 23) < 9 ? 1 : 0;
                    }
                }
                assertTrue("caves around it " + crossed, crossed > 500);
            }
        }
    }

    @Test
    public void aRoughRoomIsBoardedAllOverOnceACaveTookMuchOfItsFloor() {
        LayoutTerrain land = SampleLand.flat();
        int boarded = 0;
        int patched = 0;
        for (long seed = 0; seed < SEEDS; seed++) {
            LayoutPlan plan = layout(KINDS.get("mine")).plan(context(land, seed, 0, 70));
            for (DungeonRoom room : ((DungeonDrawing) plan.drawing()).map().rooms()) {
                if (!room.isBuilt() || !room.isRough()) {
                    continue;
                }
                LayoutBounds walls = room.walls();
                for (int taken : new int[]{1, walls.width() / 2}) {
                    DugWorld world = new DugWorld(land, (x, y, z) -> y <= room.floor() && y > room.floor() - 6 && x > walls.minX() + 2 && x <= walls.minX() + 2 + taken
                            && (taken > 1 || z == walls.minZ() + walls.depth() / 2) ? "" : null).build(data, "test", plan);
                    int bare = 0;
                    for (int x = walls.minX() + 1; x < walls.maxX(); x++) {
                        for (int z = walls.minZ() + 1; z < walls.maxZ(); z++) {
                            bare += world.isDug(x, room.floor() + 1, z) && world.material(x, room.floor(), z).equals("stone") ? 1 : 0;
                        }
                    }
                    if (taken > 1) {
                        assertEquals("seed " + seed + " bare rock beside the boards of " + walls, 0, bare);
                        boarded++;
                    } else {
                        patched += bare > 0 ? 1 : 0;
                    }
                }
            }
        }
        assertTrue("rooms seen " + boarded, boarded > 5);
        assertTrue("a small hole is only mended, in " + patched, patched > 5);
    }

    @Test
    public void withoutAnEntranceItOpensIntoACaveNearby() {
        LayoutTerrain land = SampleLand.flat();
        String sealed = CRYPT.replace("\"way\":\"STAIRS\"", "\"way\":\"NONE\",\"caveReach\":16");
        int opened = 0;
        for (long seed = 0; seed < 12; seed++) {
            LayoutPlan plan = layout(sealed).plan(context(land, seed, 0.3, 40));
            assertNotNull(plan);
            DungeonRoom start = ((DungeonDrawing) plan.drawing()).map().rooms().getFirst();
            assertEquals("the first room lies at the height it was placed at", 40, start.floor());
            DugWorld closed = DugWorld.solid(land).build(data, "test", plan);
            assertTrue("nothing leads up", closed.dug.longStream().allMatch(at -> DugWorld.y(at) < 60));

            for (CaveWorks.Mouth mouth : ((DungeonDrawing) plan.drawing()).mouths()) {
                if (mouth.reach() < 6) {
                    continue;
                }
                int caveX = mouth.x() + mouth.ahead().stepX() * 9;
                int caveZ = mouth.z() + mouth.ahead().stepZ() * 9;
                DugWorld world = new DugWorld(land, (x, y, z) -> Math.abs(x - caveX) <= 3 && Math.abs(z - caveZ) <= 3 && y > 40 && y < 47 ? "" : null).walkedAround(16).build(data, "test", plan);
                Set<Spot> walked = world.walk(List.of(new Spot(caveX, 2 * 41, caveZ)));
                assertTrue("seed " + seed + " leads into the cave " + mouth, walked.stream().anyMatch(spot -> start.walls().grown(-1).contains(spot.x(), spot.z())));
                opened++;
            }
        }
        assertTrue("opened into the cave " + opened, opened >= 12);
    }

    @Test
    public void itStaysOutOfLavaAndBedrock() {
        for (long seed = 0; seed < 20; seed++) {
            LayoutTerrain land = new HotLand(SampleLand.flat(), 38);
            Dug dug = dig("dungeon", DUNGEON, land, seed, 0.3);
            assertNotNull(dug);
            assertTrue(dug.name + " lowest " + dug.plan.minY(), dug.plan.minY() > 38);
            assertTrue("fewer levels fit", dug.map.rooms().stream().mapToInt(DungeonRoom::floor).distinct().count() < 3);
        }
    }

    @Test
    public void itStaysOutOfACaveRoomThePackPlans() {
        LayoutBounds room = new LayoutBounds(X + 6, Z - 40, X + 40, Z + 40);
        int without = 0;
        int with = 0;
        for (long seed = 0; seed < 12; seed++) {
            without += dugIn(room, dig("dungeon", DUNGEON, SampleLand.flat(), seed, 0));
            Dug dug = dig("dungeon", DUNGEON, new CaveRoomLand(SampleLand.flat(), room, Integer.MAX_VALUE), seed, 0);
            if (dug != null) {
                with++;
                assertEquals("rock is left beside it, " + dug.name, 0, dugIn(room.grown(2), dug));
            }
        }
        assertTrue("dug there otherwise " + without, without > 100);
        assertTrue("dungeons that find another way " + with, with > 6);
    }

    @Test
    public void rockIsLeftOverACaveRoom() {
        LayoutBounds room = new LayoutBounds(X + 6, Z - 40, X + 40, Z + 40);
        int without = 0;
        int with = 0;
        for (long seed = 0; seed < 12; seed++) {
            Dug open = dig("dungeon", DUNGEON, SampleLand.flat(), seed, 0);
            int ceiling = open.plan.minY() - 1;
            without += lowestDugIn(room, open) <= ceiling + 2 ? 1 : 0;
            Dug dug = dig("dungeon", DUNGEON, new CaveRoomLand(SampleLand.flat(), room, ceiling), seed, 0);
            if (dug != null) {
                with++;
                assertTrue(dug.name, lowestDugIn(room.grown(2), dug) > ceiling + 2);
            }
        }
        assertTrue("dug close to it otherwise " + without, without > 3);
        assertTrue("dungeons that find another way " + with, with > 6);
    }

    private static int lowestDugIn(LayoutBounds columns, Dug dug) {
        int lowest = Integer.MAX_VALUE;
        for (long at : dug.world.dug) {
            if (columns.contains(DugWorld.x(at), DugWorld.z(at))) {
                lowest = Math.min(lowest, DugWorld.y(at));
            }
        }
        return lowest;
    }

    private static int dugIn(LayoutBounds columns, Dug dug) {
        int blocks = 0;
        for (long at : dug.world.dug) {
            blocks += columns.contains(DugWorld.x(at), DugWorld.z(at)) ? 1 : 0;
        }
        return blocks;
    }

    @Test
    public void theWayInIsDryAndCorridorsPassUnderARiver() {
        LayoutTerrain land = SampleLand.river(X - 20, X - 4);
        int under = 0;
        for (long seed = 0; seed < 20; seed++) {
            Dug dug = dig("dungeon", DUNGEON, land, seed, 0);
            if (dug == null) {
                continue;
            }
            Step first = dug.map.entrance().steps().getFirst();
            assertFalse(dug.name, land.isWater(first.x(), first.z()));
            for (long at : dug.world.dug) {
                if (land.isWater(DugWorld.x(at), DugWorld.z(at))) {
                    under++;
                    assertTrue(dug.name + " y " + DugWorld.y(at), DugWorld.y(at) <= 56 - COVER);
                }
            }
        }
        assertTrue("under the river " + under, under > 100);
    }

    @Test
    public void lootGrowsTowardTheEnd() {
        int near = 0;
        int far = 0;
        for (long seed = 0; seed < 20; seed++) {
            Dug dug = dig("dungeon", DUNGEON, SampleLand.flat(), seed, 0);
            for (DungeonRoom room : dug.map.rooms()) {
                long chests = dug.world.written.long2ObjectEntrySet().stream().filter(entry -> entry.getValue().startsWith("minecraft:chest")
                        && room.walls().contains(DugWorld.x(entry.getLongKey()), DugWorld.z(entry.getLongKey())) && DugWorld.y(entry.getLongKey()) == room.floor() + 1).count();
                if (room.zone() < 0.35) {
                    near += (int) chests;
                } else if (room.zone() > 0.65 && !room.isEnd()) {
                    far += (int) chests;
                }
            }
        }
        assertTrue("chests near the entrance " + near + ", near the end " + far, far > 2 * near && near + far > 40);
    }

    @Test
    public void roomsOfThePackKeepTheirLimits() {
        for (long seed = 0; seed < 20; seed++) {
            Dug dug = dig("dungeon", DUNGEON, SampleLand.flat(), seed, 0);
            List<DungeonRoom> cells = dug.map.rooms().stream().filter(room -> room.object() != null).toList();

            assertTrue(dug.name + " has " + cells.size(), cells.size() >= 2 && cells.size() <= 3);
            assertTrue(cells.stream().allMatch(room -> room.zone() >= 0.2));
        }
    }

    @Test
    public void aRoomWithAPillarInItsMiddleIsEmptied() {
        IrisObject cell = data.load(IrisObject.class, "cell", false);
        IrisObject pillared = shell(9, 6, 7, false);
        for (int y = 1; y < 5; y++) {
            pillared.getBlocks().put(new IrisBlockVector(0, y - 3, 0), B.getState("minecraft:cobblestone"));
        }
        doReturn(pillared).when(data).load(IrisObject.class, "cell", false);
        try {
            for (long seed = 0; seed < 5; seed++) {
                Dug dug = dig("dungeon", DUNGEON, SampleLand.flat(), seed, 0);
                for (DungeonRoom room : dug.map.rooms().stream().filter(room -> room.object() != null).toList()) {
                    LayoutBounds inside = room.walls().grown(-1);
                    int full = 0;
                    for (int x = inside.minX(); x <= inside.maxX(); x++) {
                        for (int z = inside.minZ(); z <= inside.maxZ(); z++) {
                            full += dug.world.isDug(x, room.floor() + 1, z) ? 0 : 1;
                        }
                    }
                    assertEquals(dug.name + " blocks standing in " + inside, 1, full);
                }
            }
        } finally {
            doReturn(cell).when(data).load(IrisObject.class, "cell", false);
        }
    }

    @Test
    public void aRoomWhoseObjectIsGoneIsDugPlain() {
        IrisObject cell = data.load(IrisObject.class, "cell", false);
        doReturn(null).when(data).load(IrisObject.class, "cell", false);
        try {
            for (long seed = 0; seed < 5; seed++) {
                assertEquals(List.of(), cutOff(dig("dungeon", DUNGEON, SampleLand.flat(), seed, 0)));
            }
        } finally {
            doReturn(cell).when(data).load(IrisObject.class, "cell", false);
        }
    }

    @Test
    public void whereNothingFitsNothingIsPlanned() {
        LayoutTerrain sea = new SampleLand((x, z) -> 40, 62);
        assertEquals(null, layout(CRYPT).plan(context(sea, 1, 0, 40)));
        assertEquals(null, layout(DUNGEON).plan(new LayoutContext(data, X, 70, Z, 16, 1, false, ProceduralInputs.NONE, SampleLand.flat(), PIECES)));
    }

    /** Land with a cave room of the pack under some of its columns, from the bottom up to its ceiling. */
    private record CaveRoomLand(SampleLand land, LayoutBounds room, int ceiling) implements LayoutTerrain {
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
        public boolean isTaken(LayoutBounds columns, int minY, int maxY) {
            return minY <= ceiling && columns.intersects(room, 0);
        }
    }

    /** Land with lava in its caves up to a height. */
    private record HotLand(SampleLand land, int lavaSurface) implements LayoutTerrain {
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
    }
}
