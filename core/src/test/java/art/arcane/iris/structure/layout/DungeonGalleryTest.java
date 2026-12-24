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
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/** Rooms of every shape with a walk halfway up their walls, some of them with a pit, a pool or a raised end, a third of them in rock full of caves. */
public class DungeonGalleryTest {
    private static final long SEEDS = 120;
    private static final List<Dug> DUNGEONS = new ArrayList<>();

    /** A room with a walk, in the dungeon it belongs to. */
    private record Walk(Dug dug, DungeonRoom room, DungeonFloor plan, Gallery gallery) {
        private int height() {
            return 2 * (room.floor() + gallery.up()) + 2;
        }

        private String name() {
            return dug.name() + ": " + room.design().getShape() + " " + room.design().getCeiling() + " at " + room.box() + " walk " + gallery.width() + " wide " + gallery.up() + " up " + (gallery.flight() == null ? gallery.ladder() : gallery.flight());
        }
    }

    @BeforeClass
    public static void readPack() {
        DungeonSamples.bind();
        for (long seed = 0; seed < SEEDS; seed++) {
            long caves = seed;
            SampleLand land = SampleLand.flat();
            Dug dug = dig(hasCaves(seed) ? "caves" : "galleries", random(seed), land,
                    (x, y, z) -> hasCaves(caves) && y < land.ground(x, z) - 8 && PartNoise.patches(x, y, z, 6, caves) > 0.62D ? "" : null, seed, seed % 4 / 3D);
            if (dug != null) {
                DUNGEONS.add(dug);
            }
        }
        assertTrue("dungeons that fit " + DUNGEONS.size(), DUNGEONS.size() >= 0.9 * SEEDS);
    }

    private static boolean hasCaves(long seed) {
        return seed % 6 < 2;
    }

    @AfterClass
    public static void unbindPlatform() {
        DUNGEONS.clear();
        IrisPlatforms.unbind();
    }

    private static String room(RNG rng, DungeonRoomShape shape) {
        int size = 9 + rng.nextInt(12);
        String ceiling = rng.nextBoolean() ? ",\"ceiling\":\"" + DungeonCeiling.values()[rng.nextInt(DungeonCeiling.values().length)] + "\"" : "";
        String basin = rng.nextInt(3) > 0 ? "" : ",\"basin\":{\"depth\":[2,9]" + (rng.nextBoolean() ? ",\"fluid\":\"minecraft:water\"" : "") + ",\"islands\":0.3}";
        return "{\"gallery\":true,\"shape\":\"" + shape + "\",\"width\":[" + size + "," + (size + 4) + "],\"length\":[" + size + "," + (size + 8) + "],\"height\":[8,12]" + ceiling + basin
                + (rng.nextBoolean() ? ",\"pillars\":" + rng.nextInt(6) : "") + (rng.nextInt(3) == 0 ? ",\"dais\":" + rng.nextInt(4) : "") + (rng.nextInt(5) == 0 ? ",\"rough\":true" : "")
                + ",\"furniture\":[" + FURNITURE + "]}";
    }

    private static String random(long seed) {
        RNG rng = new RNG(seed * 9_173L + 3);
        List<String> rooms = new ArrayList<>();
        for (DungeonRoomShape shape : DungeonRoomShape.values()) {
            rooms.add(room(rng, shape));
        }
        return "{\"count\":[6,10],\"levels\":1,\"loops\":0.4,\"spacing\":[5,10],\"depth\":[18,26],\"cover\":" + DungeonSamples.COVER + ",\"lights\":1,\"entrance\":{\"way\":\"STAIRS\"},"
                + "\"corridors\":[{\"width\":" + (1 + rng.nextInt(3)) + ",\"height\":" + (3 + rng.nextInt(3)) + "}],\"chambers\":[" + String.join(",", rooms) + "],\"endChamber\":"
                + room(rng, DungeonRoomShape.values()[rng.nextInt(DungeonRoomShape.values().length)]) + ",\"contents\":[{\"area\":\"ROOMS\",\"furniture\":[" + LOOT
                + "]},{\"area\":\"ROOMS\",\"at\":\"MIDDLE\",\"count\":[0,2],\"objects\":[{\"place\":[\"tomb\"]}]}]}";
    }

    private static List<Walk> walks() {
        List<Walk> walks = new ArrayList<>();
        for (Dug dug : DUNGEONS) {
            for (DungeonRoom room : dug.map().rooms()) {
                DungeonFloor plan = room.isBuilt() ? room.plan(dug.set()) : null;
                if (plan != null && plan.gallery() != null) {
                    walks.add(new Walk(dug, room, plan, plan.gallery()));
                }
            }
        }
        return walks;
    }

    private static void assertNone(List<String> found) {
        assertEquals(found.size() + " flaws:\n" + String.join("\n", found.subList(0, Math.min(25, found.size()))), 0, found.size());
    }

    private static void assertNone(Function<Dug, List<String>> flaws) {
        assertNone(DUNGEONS.stream().flatMap(dug -> flaws.apply(dug).stream()).toList());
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
        assertNone(dug -> dug.name().startsWith("galleries") ? DungeonSamples.floating(dug) : List.of());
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
    public void oneClimbsToTheWalkAndGoesAllAlongIt() {
        List<String> flaws = new ArrayList<>();
        for (Walk walk : walks()) {
            Set<Spot> walked = walk.dug.walked();
            int[] count = new int[2];
            walk.plan.each((x, z) -> {
                if (walk.gallery.isDeck(x, z) && !walk.gallery.isRim(x, z) && walk.dug.world().isStandable(x, walk.height(), z)) {
                    count[0]++;
                    count[1] += walked.contains(new Spot(x, walk.height(), z)) ? 1 : 0;
                }
            });
            if (count[1] == 0 || count[0] - count[1] > DungeonFloor.NOOK) {
                flaws.add(count[1] + " of " + count[0] + " on the walk, " + walk.name());
            }
        }
        assertNone(flaws);
    }

    @Test
    public void aRailingRunsAlongIt() {
        List<String> flaws = new ArrayList<>();
        for (Walk walk : walks().stream().filter(walk -> walk.dug.set().decay == 0).toList()) {
            int deck = walk.room.floor() + walk.gallery.up();
            walk.plan.each((x, z) -> {
                for (BlockFace side : DungeonFloor.SIDES) {
                    int overX = x + side.stepX();
                    int overZ = z + side.stepZ();
                    boolean drops = walk.plan.isOpen(overX, overZ) && !walk.dug.world().isStandable(overX, walk.height(), overZ) && walk.dug.world().block(overX, deck + 1, overZ).isEmpty();
                    if (walk.gallery.isDeck(x, z) && walk.dug.world().isStandable(x, walk.height(), z) && drops) {
                        flaws.add("one falls from " + x + "," + deck + "," + z + ", " + walk.name());
                    }
                }
            });
        }
        assertNone(flaws);
    }

    @Test
    public void everyShapeThatTakesOneHasOne() {
        List<DungeonRoomShape> shapes = walks().stream().map(walk -> walk.room.design().getShape()).toList();
        for (DungeonRoomShape shape : DungeonRoomShape.values()) {
            boolean never = shape == DungeonRoomShape.LABYRINTH || shape == DungeonRoomShape.CAVERN;
            assertTrue(shape + " " + Collections.frequency(shapes, shape), never ? !shapes.contains(shape) : Collections.frequency(shapes, shape) > 15);
        }
        long stairs = walks().stream().filter(walk -> walk.gallery.flight() != null).count();
        assertTrue("stairs " + stairs + " ladders " + (walks().size() - stairs), stairs > 100 && walks().size() > stairs);
        assertTrue("with a basin", walks().stream().filter(walk -> walk.plan.basin() != null).count() > 30);
        assertTrue("with a raised end", walks().stream().filter(walk -> walk.plan.dais() > 0).count() > 30);
    }

    @Test
    public void lowRoomsHaveNone() {
        Dug dug = dig("low", "{\"count\":4,\"levels\":1,\"depth\":[18,26],\"entrance\":{\"way\":\"STAIRS\"},\"corridors\":[{}],\"chambers\":[{\"gallery\":true,\"width\":13,\"length\":13,\"height\":7}],"
                + "\"endChamber\":{\"width\":11,\"length\":11,\"height\":9}}", SampleLand.flat(), 3, 0);
        dug.map().rooms().forEach(room -> assertNull(room.plan(dug.set()).gallery()));
    }
}
