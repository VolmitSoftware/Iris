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

import art.arcane.iris.spi.IrisPlatforms;
import art.arcane.iris.structure.layout.DungeonSamples.Dug;
import art.arcane.volmlib.util.math.RNG;
import org.junit.AfterClass;
import org.junit.BeforeClass;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

import static art.arcane.iris.structure.layout.DungeonSamples.FURNITURE;
import static art.arcane.iris.structure.layout.DungeonSamples.LOOT;
import static art.arcane.iris.structure.layout.DungeonSamples.dig;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/** Rooms of every plan with ceilings, pillars and raised ends drawn from the seed, walked through and looked over. */
public class DungeonRoomsTest {
    private static final long SEEDS = 120;
    private static final List<Dug> DUNGEONS = new ArrayList<>();

    @BeforeClass
    public static void readPack() {
        DungeonSamples.bind();
        int fits = 0;
        for (long seed = 0; seed < SEEDS; seed++) {
            Dug dug = dig("rooms", random(seed), seed % 3 == 0 ? SampleLand.hills(seed) : SampleLand.flat(), seed, seed % 4 / 3D);
            if (dug != null) {
                DUNGEONS.add(dug);
                fits++;
            }
        }
        assertTrue("dungeons that fit " + fits, fits >= 0.9 * SEEDS);
    }

    @AfterClass
    public static void unbindPlatform() {
        DUNGEONS.clear();
        IrisPlatforms.unbind();
    }

    private static String room(RNG rng, DungeonRoomShape shape) {
        int width = 7 + rng.nextInt(16);
        int length = Math.max(7, width - 4 + rng.nextInt(10));
        StringBuilder room = new StringBuilder("{\"shape\":\"" + shape + "\",\"width\":" + width + ",\"length\":" + length + ",\"height\":" + (4 + rng.nextInt(9)));
        if (rng.nextInt(4) > 0) {
            room.append(",\"ceiling\":\"").append(DungeonCeiling.values()[rng.nextInt(DungeonCeiling.values().length)]).append('"');
        }
        if (rng.nextBoolean()) {
            room.append(",\"pillars\":").append(rng.nextInt(7));
        }
        if (rng.nextInt(3) == 0) {
            room.append(",\"dais\":").append(rng.nextInt(4));
        }
        if (rng.nextInt(5) == 0) {
            room.append(",\"rough\":true");
        }
        return room.append(",\"furniture\":[").append(FURNITURE).append("]}").toString();
    }

    private static String random(long seed) {
        RNG rng = new RNG(seed * 6_971L + 11);
        List<String> rooms = new ArrayList<>();
        for (DungeonRoomShape shape : DungeonRoomShape.values()) {
            rooms.add(room(rng, shape));
        }
        return "{\"count\":[7,10],\"levels\":[1,2],\"loops\":0.4,\"spacing\":[5,10],\"depth\":[16,22],\"cover\":" + DungeonSamples.COVER + ",\"lights\":1,\"entrance\":{\"way\":\"STAIRS\"},"
                + "\"corridors\":[{\"width\":" + (1 + rng.nextInt(4)) + ",\"height\":" + (3 + rng.nextInt(3)) + "}],\"chambers\":[" + String.join(",", rooms) + "],\"endChamber\":"
                + room(rng, DungeonRoomShape.values()[rng.nextInt(DungeonRoomShape.values().length)]) + ",\"contents\":[{\"area\":\"ROOMS\",\"furniture\":[" + LOOT
                + "]},{\"area\":\"ROOMS\",\"at\":\"MIDDLE\",\"count\":[0,2],\"objects\":[{\"place\":[\"tomb\"]}]},{\"area\":\"END\",\"at\":\"FAR_WALL\",\"objects\":[{\"place\":[\"tomb\"]}]}]}";
    }

    private static void assertNone(Function<Dug, List<String>> flaws) {
        List<String> found = new ArrayList<>();
        DUNGEONS.forEach(dug -> found.addAll(flaws.apply(dug)));
        assertEquals(found.size() + " flaws:\n" + String.join("\n", found.subList(0, Math.min(25, found.size()))), 0, found.size());
    }

    @Test
    public void everyRoomIsReachedOnFoot() {
        assertNone(DungeonSamples::cutOff);
    }

    @Test
    public void aMapLeadsToTheLastRoom() {
        for (Dug dug : DUNGEONS) {
            DungeonRoom end = dug.map().rooms().stream().filter(DungeonRoom::isEnd).findFirst().orElseThrow();
            assertTrue(dug.name(), end.walls().contains(dug.plan().goal().getX(), dug.plan().goal().getZ()));
            assertEquals(dug.name(), end.floor() + 1, dug.plan().goal().getY());
        }
    }

    @Test
    public void nothingHangsInTheAir() {
        assertNone(DungeonSamples::floating);
    }

    @Test
    public void everythingStaysInReachWithRockAbove() {
        DUNGEONS.forEach(DungeonSamples::assertInReach);
    }

    @Test
    public void wallsOpenOnlyAtDoors() {
        DUNGEONS.stream().filter(dug -> dug.set().decay == 0).forEach(dug -> dug.map().rooms().forEach(room -> DungeonSamples.assertOpensOnlyAtDoors(dug, room)));
    }

    /** Furniture of the far wall faces the way in from the back of a platform, however wide it is. */
    @Test
    public void theShrineStandsAtTheEndOfThePlatform() {
        for (DungeonRoomShape shape : List.of(DungeonRoomShape.RECTANGLE, DungeonRoomShape.HALL, DungeonRoomShape.OCTAGON, DungeonRoomShape.APSE)) {
            for (int seed = 0; seed < 12; seed++) {
                String end = "{\"shape\":\"" + shape + "\",\"width\":" + (13 + seed % 5) + ",\"length\":" + (15 + seed % 7) + ",\"height\":8,\"dais\":" + (1 + seed % 3)
                        + ",\"furniture\":[{\"at\":\"FAR_WALL\",\"blocks\":[{\"fixture\":{\"block\":\"minecraft:lodestone\"}}]}]}";
                Dug dug = dig("shrine " + shape, "{\"count\":3,\"spacing\":6,\"depth\":18,\"entrance\":{\"way\":\"STAIRS\"},\"endChamber\":" + end + "}", SampleLand.flat(), seed, 0);
                if (dug == null) {
                    continue;
                }
                DungeonRoom room = dug.map().rooms().stream().filter(DungeonRoom::isEnd).findFirst().orElseThrow();
                List<Long> shrines = dug.world().written.keySet().stream().filter(at -> dug.world().written.get(at.longValue()).startsWith("minecraft:lodestone")).toList();
                assertEquals(dug.name(), 1, shrines.size());
                int x = DugWorld.x(shrines.getFirst());
                int z = DugWorld.z(shrines.getFirst());
                DungeonFloor plan = room.plan(dug.set());
                assertTrue(dug.name() + " beside the middle", plan.isInLine(x, z));
                assertTrue(dug.name() + " before the back wall", !plan.isOpen(x + room.ahead().stepX(), z + room.ahead().stepZ()));
            }
        }
    }

    /** The rock around a rough room holds torches and lamps like a wall the dungeon built. */
    @Test
    public void roomsCutFromRockGetTheirLights() {
        String lights = "{\"at\":\"HIGH_ON_WALL\",\"blocks\":[{\"fixture\":{\"block\":\"minecraft:wall_torch\"}}]},"
                + "{\"at\":\"CEILING\",\"blocks\":[{\"fixture\":{\"block\":\"minecraft:lantern\"}}]}";
        for (DungeonRoomShape shape : List.of(DungeonRoomShape.RECTANGLE, DungeonRoomShape.CAVERN)) {
            String room = "{\"rough\":true,\"shape\":\"" + shape + "\",\"width\":[9,13],\"length\":[9,13],\"height\":[4,6],\"furniture\":[" + lights + "]}";
            for (int seed = 0; seed < 12; seed++) {
                Dug dug = dig("mine " + shape, "{\"count\":4,\"spacing\":6,\"depth\":18,\"entrance\":{\"way\":\"STAIRS\"},\"chambers\":[" + room + "],\"endChamber\":" + room + "}", SampleLand.flat(), seed, 0);
                if (dug == null) {
                    continue;
                }
                for (DungeonRoom rough : dug.map().rooms()) {
                    for (String light : List.of("minecraft:wall_torch", "minecraft:lantern")) {
                        assertTrue(dug.name() + " has no " + light + " in the room at " + rough.walls(), dug.world().written.keySet().stream()
                                .anyMatch(at -> dug.world().written.get(at.longValue()).startsWith(light) && rough.walls().contains(DugWorld.x(at), DugWorld.z(at))));
                    }
                }
                assertEquals(dug.name(), List.of(), DungeonSamples.floating(dug));
            }
        }
    }

    @Test
    public void everyShapeAndTheEndRoomAreBuilt() {
        for (DungeonRoomShape shape : DungeonRoomShape.values()) {
            assertTrue(shape + " is never built", DUNGEONS.stream().flatMap(dug -> dug.map().rooms().stream()).anyMatch(room -> room.design().getShape() == shape));
        }
        DUNGEONS.forEach(dug -> assertEquals(dug.name(), 1, dug.map().rooms().stream().filter(DungeonRoom::isEnd).count()));
    }
}
