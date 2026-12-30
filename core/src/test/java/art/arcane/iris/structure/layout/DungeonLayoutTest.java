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
import art.arcane.iris.generation.procedural.ProceduralInputs;
import art.arcane.iris.spi.IrisPlatforms;
import art.arcane.iris.structure.layout.DungeonLink.Kind;
import art.arcane.iris.structure.layout.DungeonLink.Step;
import art.arcane.iris.structure.layout.DugWorld.Spot;
import art.arcane.iris.structure.layout.DungeonSamples.Dug;
import art.arcane.iris.structure.object.IrisObject;
import art.arcane.iris.structure.object.ObjectDetails;
import art.arcane.volmlib.util.math.RNG;
import org.junit.AfterClass;
import org.junit.BeforeClass;
import org.junit.Test;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.doReturn;

import static art.arcane.iris.structure.layout.DungeonSamples.COVER;
import static art.arcane.iris.structure.layout.DungeonSamples.FURNITURE;
import static art.arcane.iris.structure.layout.DungeonSamples.LOOT;
import static art.arcane.iris.structure.layout.DungeonSamples.PIECES;
import static art.arcane.iris.structure.layout.DungeonSamples.X;
import static art.arcane.iris.structure.layout.DungeonSamples.Z;
import static art.arcane.iris.structure.layout.DungeonSamples.context;
import static art.arcane.iris.structure.layout.DungeonSamples.cutOff;
import static art.arcane.iris.structure.layout.DungeonSamples.data;
import static art.arcane.iris.structure.layout.DungeonSamples.dig;
import static art.arcane.iris.structure.layout.DungeonSamples.layout;
import static art.arcane.iris.structure.layout.DungeonSamples.shell;

/** Digs crypts, dungeons, mines and ones with settings drawn from the seed into made-up land, and walks through them. */
public class DungeonLayoutTest {
    private static final String CRYPT = """
            {"count":6,"branches":0.35,"loops":0.2,"spacing":[6,9],"depth":13,"cover":3,"entrance":{"way":"STAIRS","top":[{"place":["hut"]}]},
             "corridors":[{"width":3,"height":4,"supports":4}],
             "chambers":[{"weight":3,"width":[7,9],"length":[7,11],"height":[4,5],"furniture":[%s]},{"shape":"CROSS","width":11,"length":11,"height":5,"max":1}],
             "endChamber":{"shape":"HALL","width":11,"length":15,"height":6},
             "contents":[{"area":"ROOMS","at":"WALL","objects":[{"place":["tomb"]}],"count":[[0,1],[1,3]]},{"area":"ROOMS","furniture":[%s]},
              {"area":"END","at":"FAR_WALL","objects":[{"place":["tomb"]}]}]}""".formatted(FURNITURE, LOOT);
    private static final String DUNGEON = """
            {"count":[16,20],"levels":3,"branches":0.4,"loops":0.3,"spacing":[7,12],"depth":[15,18],"cover":3,"entrance":{"way":"STAIRS"},
             "corridors":[{"width":3,"height":4,"supports":5,"doors":0.5}],
             "chambers":[{"weight":3,"width":[5,7],"length":[5,7],"height":4,"furniture":[%s]},{"shape":"ROUND","width":[9,13],"length":[9,13],"height":6},
              {"shape":"HALL","width":11,"length":[13,17],"height":6,"max":2},{"shape":"CROSS","width":13,"length":13,"height":6,"max":2}],
             "rooms":[{"place":["cell"],"min":2,"max":3,"zone":[0.2,1]}],
             "contents":[{"area":"ROOMS","furniture":[%s]},{"area":"CORRIDORS","furniture":[{"at":"WALL","chance":0.5,"blocks":[{"fixture":{"block":"minecraft:barrel"}}]}]}]}""".formatted(FURNITURE, LOOT);
    private static final String MINE = """
            {"count":[9,12],"levels":2,"branches":0.45,"loops":0.35,"spacing":[10,16],"depth":[18,24],"cover":3,"entrance":{"way":"SHAFT","top":[{"place":["hut"]}]},
             "corridors":[{"style":"TUNNEL","width":3,"height":4,"supports":5,"rails":0.8}],
             "chambers":[{"rough":true,"width":[7,11],"length":[7,11],"height":[4,5],"furniture":[%s]}],"endChamber":{"rough":true,"width":13,"length":15,"height":7},
             "contents":[{"area":"ROOMS","furniture":[%s]}]}""".formatted(FURNITURE, LOOT);
    private static final Map<String, String> KINDS = Map.of("crypt", CRYPT, "dungeon", DUNGEON, "mine", MINE);

    private static final long SEEDS = 10;
    private static final Map<Double, List<Dug>> DUNGEONS = new HashMap<>();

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
                + "},\"corridors\":[{\"style\":\"" + (tunnel ? "TUNNEL" : "VAULT") + "\",\"width\":" + width + ",\"height\":" + height + ",\"supports\":" + rng.nextInt(7)
                + ",\"doors\":" + rng.nextDouble() + ",\"rails\":" + rng.nextDouble() + "}],\"chambers\":[" + shapes + "],\"endChamber\":{\"shape\":\""
                + DungeonRoomShape.values()[rng.nextInt(4)] + "\",\"width\":[7,15],\"length\":[7,21],\"height\":[4,9],\"furniture\":[" + FURNITURE + "]},"
                + "\"contents\":[{\"area\":\"ROOMS\",\"furniture\":[" + LOOT + "]},{\"area\":\"END\",\"furniture\":[" + LOOT + "]},{\"area\":\"CORRIDORS\",\"furniture\":["
                + LOOT + "]},{\"area\":\"ROOMS\",\"at\":\"CORNER\",\"count\":[0,2],\"objects\":[{\"place\":[\"tomb\"]}]}]}";
    }

    @BeforeClass
    public static void readPack() {
        DungeonSamples.bind();
    }

    @AfterClass
    public static void unbindPlatform() {
        DUNGEONS.clear();
        IrisPlatforms.unbind();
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

                assertEquals(first.name(), first.plan().pieces().toString(), second.plan().pieces().toString());
                assertEquals(first.name(), first.world().written, second.world().written);
                assertNotEquals(first.name(), first.world().written, other.world().written);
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

    @Test
    public void everythingStaysInReachWithRockAbove() {
        dungeons(1).forEach(DungeonSamples::assertInReach);
    }

    @Test
    public void roomsAndCorridorsKeepApart() {
        dungeons(0).forEach(dug -> {
            List<DungeonRoom> rooms = dug.map().rooms();
            for (int one = 0; one < rooms.size(); one++) {
                for (DungeonRoom other : rooms.subList(one + 1, rooms.size())) {
                    assertFalse(dug.name() + " " + rooms.get(one).box() + " in " + other.box(), rooms.get(one).box().intersects(other.box(), 1));
                }
                DungeonSamples.assertOpensOnlyAtDoors(dug, rooms.get(one));
            }
        });
    }

    @Test
    public void thereAreLoopsAndSideBranches() {
        dungeons(0).forEach(dug -> {
            long ways = dug.map().links().stream().filter(link -> link.kind() == Kind.WAY).count();
            assertEquals(dug.name() + " joins every room once", dug.map().rooms().size() - 1, ways);
        });
        int loops = 0;
        int rooms = 0;
        int branches = 0;
        for (long seed = 0; seed < 20; seed++) {
            DungeonMap map = dig("dungeon", DUNGEON, SampleLand.flat(), seed, 0).map();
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
            assertTrue(dug.map().links().stream().noneMatch(link -> link.kind() == Kind.LOOP));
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
    public void chunksThatGenerateInAnyOrderDigTheSameDungeon() {
        LayoutTerrain land = SampleLand.flat();
        int opened = 0;
        for (String kind : List.of("mine", "crypt", "sealed")) {
            String layout = kind.equals("sealed") ? CRYPT.replace("\"way\":\"STAIRS\"", "\"way\":\"NONE\",\"caveReach\":16") : KINDS.get(kind);
            for (long seed = 0; seed < SEEDS; seed++) {
                LayoutPlan plan = layout(layout).plan(context(land, seed, 0.3, kind.equals("sealed") ? 40 : 70));
                assertNotNull(plan);
                DugWorld.Caves caves = (x, y, z) -> y > 4 && y < 62 && Math.floorMod(x + 2 * z + y / 4, 29) < 7 ? y < 30 ? "minecraft:water" : "" : null;
                DugWorld whole = new DugWorld(land, caves).build(data, "test", plan);

                DugWorld parts = new DugWorld(land, caves).buildByChunk(data, "test", plan, new Random(seed));

                assertEquals(kind + " seed " + seed, whole.written, parts.written);
                assertEquals(kind + " seed " + seed, whole.dug, parts.dug);
                opened += whole.dug.longStream().anyMatch(at -> !plan.bounds().contains(DugWorld.x(at), DugWorld.z(at))) ? 1 : 0;
                assertTrue(whole.written.keySet().longStream().allMatch(at -> plan.built().contains(DugWorld.x(at), DugWorld.z(at))));
            }
        }
        assertTrue("ways out past the columns of the site " + opened, opened > 0);
    }

    @Test
    public void itStaysOutOfLavaAndBedrock() {
        for (long seed = 0; seed < 20; seed++) {
            LayoutTerrain land = new HotLand(SampleLand.flat(), 38);
            Dug dug = dig("dungeon", DUNGEON, land, seed, 0.3);
            assertNotNull(dug);
            assertTrue(dug.name() + " lowest " + dug.plan().minY(), dug.plan().minY() > 38);
            assertTrue("fewer levels fit", dug.map().rooms().stream().mapToInt(DungeonRoom::floor).distinct().count() < 3);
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
                assertEquals("rock is left beside it, " + dug.name(), 0, dugIn(room.grown(2), dug));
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
            int ceiling = open.plan().minY() - 1;
            without += lowestDugIn(room, open) <= ceiling + 2 ? 1 : 0;
            Dug dug = dig("dungeon", DUNGEON, new CaveRoomLand(SampleLand.flat(), room, ceiling), seed, 0);
            if (dug != null) {
                with++;
                assertTrue(dug.name(), lowestDugIn(room.grown(2), dug) > ceiling + 2);
            }
        }
        assertTrue("dug close to it otherwise " + without, without > 3);
        assertTrue("dungeons that find another way " + with, with > 6);
    }

    private static int lowestDugIn(LayoutBounds columns, Dug dug) {
        int lowest = Integer.MAX_VALUE;
        for (long at : dug.world().dug) {
            if (columns.contains(DugWorld.x(at), DugWorld.z(at))) {
                lowest = Math.min(lowest, DugWorld.y(at));
            }
        }
        return lowest;
    }

    private static int dugIn(LayoutBounds columns, Dug dug) {
        int blocks = 0;
        for (long at : dug.world().dug) {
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
            Step first = dug.map().entrance().steps().getFirst();
            assertFalse(dug.name(), land.isWater(first.x(), first.z()));
            for (long at : dug.world().dug) {
                if (land.isWater(DugWorld.x(at), DugWorld.z(at))) {
                    under++;
                    assertTrue(dug.name() + " y " + DugWorld.y(at), DugWorld.y(at) <= 56 - COVER);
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
            for (DungeonRoom room : dug.map().rooms()) {
                long chests = dug.world().written.long2ObjectEntrySet().stream().filter(entry -> entry.getValue().startsWith("minecraft:chest")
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
            List<DungeonRoom> cells = dug.map().rooms().stream().filter(room -> room.object() != null).toList();

            assertTrue(dug.name() + " has " + cells.size(), cells.size() >= 2 && cells.size() <= 3);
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
                for (DungeonRoom room : dug.map().rooms().stream().filter(room -> room.object() != null).toList()) {
                    LayoutBounds inside = room.walls().grown(-1);
                    int full = 0;
                    for (int x = inside.minX(); x <= inside.maxX(); x++) {
                        for (int z = inside.minZ(); z <= inside.maxZ(); z++) {
                            full += dug.world().isDug(x, room.floor() + 1, z) ? 0 : 1;
                        }
                    }
                    assertEquals(dug.name() + " blocks standing in " + inside, 1, full);
                }
            }
        } finally {
            doReturn(cell).when(data).load(IrisObject.class, "cell", false);
        }
    }

    @Test
    public void aCellBehindBarsIsEmptied() {
        IrisObject cell = data.load(IrisObject.class, "cell", false);
        IrisObject barred = shell(9, 6, 7, false);
        for (int z = 1; z < 6; z++) {
            for (int y = 1; y < 5; y++) {
                barred.getBlocks().put(new IrisBlockVector(2, y - 3, z - 3), B.getState("minecraft:iron_bars"));
            }
        }
        doReturn(barred).when(data).load(IrisObject.class, "cell", false);
        try {
            for (long seed = 0; seed < 5; seed++) {
                Dug dug = dig("dungeon", DUNGEON, SampleLand.flat(), seed, 0);
                for (DungeonRoom room : dug.map().rooms().stream().filter(room -> room.object() != null).toList()) {
                    LayoutBounds inside = room.walls().grown(-1);
                    int open = 0;
                    for (int x = inside.minX(); x <= inside.maxX(); x++) {
                        for (int z = inside.minZ(); z <= inside.maxZ(); z++) {
                            open += dug.world().isDug(x, room.floor() + 1, z) ? 1 : 0;
                        }
                    }
                    assertTrue(dug.name() + " only " + open + " open columns in " + inside, open >= 30);
                }
            }
        } finally {
            doReturn(cell).when(data).load(IrisObject.class, "cell", false);
        }
    }

    @Test
    public void aPitInARoomOfThePackStaysOpen() {
        IrisObject shaft = new IrisObject(9, 12, 7);
        List<IrisBlockVector> cleared = new ArrayList<>();
        for (int x = 0; x < 9; x++) {
            for (int y = 0; y < 12; y++) {
                for (int z = 0; z < 7; z++) {
                    boolean edge = x == 0 || x == 8 || y == 0 || y == 11 || z == 0 || z == 6;
                    boolean ledge = y == 6 && z > 3;
                    if (edge || ledge) {
                        shaft.getBlocks().put(new IrisBlockVector(x - 4, y - 6, z - 3), B.getState("minecraft:cobblestone"));
                    } else if (z <= 3 || y > 6) {
                        cleared.add(new IrisBlockVector(x - 4, y - 6, z - 3));
                    }
                }
            }
        }
        doReturn(shaft).when(data).load(IrisObject.class, "shaft", false);
        int seen = 0;
        for (long seed = 0; seed < 6; seed++) {
            shaft.setDetails(new ObjectDetails(new IrisBlockVector(0, -6, 0), Map.of(), seed % 2 == 0 ? cleared : List.of(), List.of(), true));
            Dug dug = dig("shaft", CRYPT.replace("\"endChamber\"", "\"rooms\":[{\"place\":[\"shaft\"],\"sink\":7,\"min\":2,\"weight\":9}],\"endChamber\""), SampleLand.flat(), seed, 0.5);
            for (DungeonRoom room : dug.map().rooms().stream().filter(room -> room.object() != null).toList()) {
                int pit = 0;
                for (int x = room.walls().minX() + 1; x < room.walls().maxX(); x++) {
                    for (int z = room.walls().minZ() + 1; z < room.walls().maxZ(); z++) {
                        pit += dug.world().block(x, room.floor(), z).isEmpty() ? 1 : 0;
                    }
                }
                assertEquals(dug.name() + " open blocks at the height of the floor of " + room.box(), 21, pit);
                seen++;
            }
        }
        assertTrue("rooms with a pit " + seen, seen >= 6);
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

    @Test
    public void authoredBranchesConnectToTheNamedRoomAndCanBeWalked() {
        String route = """
                {"count":5,"loops":0,"depth":16,"route":[
                {"id":"stairs"},{"id":"guard","chamber":{"shape":"CROSS","width":13,"length":13}},
                {"id":"library"},{"id":"cell","from":"guard"},{"id":"vault","from":"library","chamber":{"shape":"HALL"}}]}
                """;
        for (long seed = 0; seed < 8; seed++) {
            Dug dug = dig("route", route, SampleLand.flat(), seed, 0);
            assertNotNull("seed " + seed, dug);
            assertEquals(List.of(), cutOff(dug));
            var rooms = dug.map().rooms();
            assertEquals(5, rooms.size());
            assertTrue(rooms.getLast().isEnd());
            assertTrue(dug.map().links().stream().anyMatch(link -> link.from() == rooms.get(1) && link.to() == rooms.get(3)));
            assertTrue(dug.map().links().stream().anyMatch(link -> link.from() == rooms.get(2) && link.to() == rooms.get(4)));
        }
        String cycle = route.replace("\"from\":\"guard\"", "\"from\":\"vault\"");
        assertEquals(null, dig("cycle", cycle, SampleLand.flat(), 3, 0));
        assertEquals(null, layout(route).plan(new LayoutContext(data, X, 70, Z, 8, 1, false, ProceduralInputs.NONE, SampleLand.flat(), PIECES)));
    }

    @Test
    public void onlyOptionalLeavesOfAnAuthoredRouteCanBeHidden() {
        String route = """
                {"count":5,"loops":0,"depth":16,"route":[
                {"id":"stairs","chamber":{"secret":1}},{"id":"guard","chamber":{"secret":1}},
                {"id":"library","chamber":{"secret":1}},{"id":"cell","from":"guard","chamber":{"secret":1}},
                {"id":"vault","from":"library","chamber":{"secret":1}}]}
                """;
        for (long seed = 0; seed < 8; seed++) {
            Dug dug = dig("hidden", route, SampleLand.flat(), seed, 0);
            assertNotNull("seed " + seed, dug);
            var rooms = dug.map().rooms();
            assertEquals(List.of(rooms.get(3)), rooms.stream().filter(DungeonRoom::isSecret).toList());
            assertTrue(DungeonSamples.isWalledUp(dug, rooms.get(3)));
            assertEquals(List.of(), cutOff(dug));
        }
    }

    @Test public void siteFieldsCanBeOverriddenForOneDistrict() {
        var climate = new IrisLayoutField().setName("humidity").setLow(.5);
        var wealth = new IrisLayoutField().setName("wealth").setLow(.7);
        var poor = new IrisLayoutField().setName("wealth").setLow(.1);
        var wind = new IrisLayoutField().setName("wind").setSeed(13).setNoise(
                new art.arcane.iris.generation.noise.IrisGeneratorStyle(art.arcane.iris.generation.noise.NoiseStyle.SIMPLEX));
        var a = IrisLayoutField.apply(List.of(wind), ProceduralInputs.NONE, null, 201, 310);
        assertEquals(a, IrisLayoutField.apply(List.of(wind), ProceduralInputs.NONE, null, 201, 310));
        assertNotEquals(a, IrisLayoutField.apply(List.of(wind), ProceduralInputs.NONE, null, 801, 10));
        var site = IrisLayoutField.apply(List.of(climate, wealth), ProceduralInputs.NONE, data, 0, 0);
        var district = IrisLayoutField.apply(List.of(poor), site, data, 0, 0);
        assertEquals(Map.of("wealth", .7, "humidity", .5), site.params());
        assertEquals(Map.of("wealth", .1, "humidity", .5), district.params());
    }
}
