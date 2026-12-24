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

import art.arcane.iris.generation.procedural.part.PartNoise;
import art.arcane.iris.spi.IrisPlatforms;
import art.arcane.iris.structure.layout.DungeonSamples.Dug;
import art.arcane.iris.structure.layout.DugWorld.Spot;
import art.arcane.volmlib.util.math.RNG;
import org.junit.AfterClass;
import org.junit.BeforeClass;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.function.Function;

import static art.arcane.iris.structure.layout.DungeonSamples.FURNITURE;
import static art.arcane.iris.structure.layout.DungeonSamples.LOOT;
import static art.arcane.iris.structure.layout.DungeonSamples.dig;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/** Rooms of every shape with a sunken middle: pools, flooded halls, pits and rooms one steps down into, half of them in rock full of caves. */
public class DungeonBasinTest {
    private static final long SEEDS = 120;
    private static final List<Dug> DUNGEONS = new ArrayList<>();

    @BeforeClass
    public static void readPack() {
        DungeonSamples.bind();
        int fits = 0;
        for (long seed = 0; seed < SEEDS; seed++) {
            long caves = seed;
            SampleLand land = seed % 3 == 0 ? SampleLand.hills(seed) : SampleLand.flat();
            Dug dug = dig(hasCaves(seed) ? "caves" : "basins", random(seed), land,
                    (x, y, z) -> hasCaves(caves) && y < land.ground(x, z) - 8 && PartNoise.patches(x, y, z, 6, caves) > 0.62D ? "" : null, seed, seed % 4 / 3D);
            if (dug != null) {
                DUNGEONS.add(dug);
                fits++;
            }
        }
        assertTrue("dungeons that fit " + fits, fits >= 0.9 * SEEDS);
    }

    private static boolean hasCaves(long seed) {
        return seed % 8 < 4;
    }

    @AfterClass
    public static void unbindPlatform() {
        DUNGEONS.clear();
        IrisPlatforms.unbind();
    }

    private static String room(RNG rng, DungeonRoomShape shape) {
        int size = 9 + rng.nextInt(13);
        List<String> basin = new ArrayList<>();
        basin.add("\"depth\":[" + (1 + rng.nextInt(4)) + "," + (4 + rng.nextInt(13)) + "]");
        basin.add("\"edge\":" + (1 + rng.nextInt(3)));
        basin.add("\"bridge\":" + (rng.nextInt(3) > 0));
        basin.add("\"islands\":" + (rng.nextBoolean() ? rng.nextDouble() : 0));
        if (rng.nextBoolean()) {
            basin.add("\"fluid\":\"minecraft:" + (rng.nextInt(3) > 0 ? "water" : "lava") + "\"");
        }
        String ceiling = rng.nextBoolean() ? ",\"ceiling\":\"" + DungeonCeiling.values()[rng.nextInt(DungeonCeiling.values().length)] + "\"" : "";
        return "{\"shape\":\"" + shape + "\",\"width\":[" + size + "," + (size + 4) + "],\"length\":[" + size + "," + (size + 6) + "],\"height\":[5,9]" + ceiling
                + (rng.nextBoolean() ? ",\"pillars\":" + rng.nextInt(6) : "") + (rng.nextInt(3) == 0 ? ",\"dais\":" + rng.nextInt(4) : "") + (rng.nextInt(4) == 0 ? ",\"rough\":true" : "")
                + ",\"basin\":{" + String.join(",", basin) + "},\"furniture\":[" + FURNITURE + "]}";
    }

    private static String random(long seed) {
        RNG rng = new RNG(seed * 7_127L + 5);
        List<String> rooms = new ArrayList<>();
        for (DungeonRoomShape shape : DungeonRoomShape.values()) {
            rooms.add(room(rng, shape));
        }
        return "{\"count\":[6,10],\"levels\":[1,2],\"loops\":0.4,\"spacing\":[5,10],\"depth\":[18,26],\"cover\":" + DungeonSamples.COVER + ",\"lights\":1,\"entrance\":{\"way\":\"STAIRS\"},"
                + "\"corridors\":[{\"width\":" + (1 + rng.nextInt(4)) + ",\"height\":" + (3 + rng.nextInt(2)) + "}],\"chambers\":[" + String.join(",", rooms) + "],\"endChamber\":"
                + room(rng, DungeonRoomShape.values()[rng.nextInt(DungeonRoomShape.values().length)]) + ",\"contents\":[{\"area\":\"ROOMS\",\"furniture\":[" + LOOT
                + "]},{\"area\":\"ROOMS\",\"at\":\"MIDDLE\",\"count\":[0,2],\"objects\":[{\"place\":[\"tomb\"]}]}]}";
    }

    private static void assertNone(Function<Dug, List<String>> flaws) {
        List<String> found = new ArrayList<>();
        DUNGEONS.forEach(dug -> found.addAll(flaws.apply(dug)));
        assertEquals(found.size() + " flaws:\n" + String.join("\n", found.subList(0, Math.min(25, found.size()))), 0, found.size());
    }

    /** What the rooms with a basin have in common, by what it is. */
    private static List<String> kinds() {
        List<String> kinds = new ArrayList<>();
        for (Dug dug : DUNGEONS) {
            for (DungeonRoom room : dug.map().rooms()) {
                Basin basin = room.isBuilt() ? room.plan(dug.set()).basin() : null;
                if (basin == null) {
                    continue;
                }
                kinds.add("shape " + room.design().getShape());
                kinds.add(basin.fluid() != null ? "pool" : basin.isStepped() ? "stepped" : basin.ladder() == null ? "stairs" : "ladder");
                List<int[]> columns = DungeonSamples.columns(room.plan(dug.set()).inside());
                if (columns.stream().anyMatch(column -> basin.isCrossing(column[0], column[1]))) {
                    kinds.add("bridge");
                }
                if (columns.stream().anyMatch(column -> basin.isIn(column[0], column[1]) && basin.depth(column[0], column[1]) == 0)) {
                    kinds.add("islands");
                }
            }
        }
        return kinds;
    }

    @Test
    public void everyRoomIsReachedOnFoot() {
        assertNone(DungeonSamples::cutOff);
    }

    @Test
    public void noFluidRunsOut() {
        assertNone(DungeonSamples::leaks);
    }

    @Test
    public void nothingHangsInTheAir() {
        assertNone(dug -> dug.name().startsWith("basins") ? DungeonSamples.floating(dug) : List.of());
    }

    @Test
    public void everythingStaysInReachWithRockAbove() {
        DUNGEONS.forEach(DungeonSamples::assertInReach);
    }

    @Test
    public void wallsOpenOnlyAtDoors() {
        DUNGEONS.stream().filter(dug -> dug.set().decay == 0).forEach(dug -> dug.map().rooms().forEach(room -> DungeonSamples.assertOpensOnlyAtDoors(dug, room)));
    }

    @Test
    public void everyKindIsDugInEveryShape() {
        List<String> kinds = kinds();
        assertTrue("ladders", kinds.contains("ladder"));
        for (String kind : List.of("pool", "stepped", "stairs", "bridge", "islands")) {
            assertTrue(kind + " " + Collections.frequency(kinds, kind), Collections.frequency(kinds, kind) > 10);
        }
        for (DungeonRoomShape shape : DungeonRoomShape.values()) {
            assertEquals(shape + " with a basin", shape != DungeonRoomShape.LABYRINTH, kinds.contains("shape " + shape));
        }
    }

    @Test
    public void whoFallsIntoAPitClimbsOut() {
        assertNone(dug -> {
            Set<Spot> walked = dug.walked();
            List<String> stuck = new ArrayList<>();
            for (DungeonRoom room : dug.map().rooms()) {
                Basin basin = room.isBuilt() ? room.plan(dug.set()).basin() : null;
                if (basin == null || basin.fluid() != null) {
                    continue;
                }
                int floor = 0;
                int reached = 0;
                for (int[] column : DungeonSamples.columns(room.plan(dug.set()).inside())) {
                    int height = 2 * (room.floor() - basin.depth(column[0], column[1])) + 2;
                    if (basin.depth(column[0], column[1]) > 0 && dug.world().isStandable(column[0], height, column[1])) {
                        floor++;
                        reached += walked.contains(new Spot(column[0], height, column[1])) ? 1 : 0;
                    }
                }
                if (floor < 1 || floor - reached > DungeonFloor.NOOK) {
                    stuck.add(dug.name() + ": " + reached + " of " + floor + " at the bottom of the " + room.design().getShape() + " at " + room.box() + " " + (basin.isStepped() ? "steps" : basin.ladder() == null ? "stairs" : "ladder"));
                }
            }
            return stuck;
        });
    }
}
