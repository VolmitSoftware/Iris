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
import art.arcane.iris.spi.IrisPlatforms;
import art.arcane.iris.structure.layout.DungeonLink.Step;
import art.arcane.iris.structure.layout.DungeonSamples.Dug;
import art.arcane.iris.structure.object.IrisObject;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static art.arcane.iris.structure.layout.DungeonSamples.assertInReach;
import static art.arcane.iris.structure.layout.DungeonSamples.cutOff;
import static art.arcane.iris.structure.layout.DungeonSamples.dig;
import static art.arcane.iris.structure.layout.PieceDoorTest.door;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.doReturn;

public class DungeonDoorsTest {
    private static final long SEEDS = 24;
    /** Two storeys with a stair between them: two doors in the front, one in the back and one on the upper floor. */
    private static final int[] TOWER = {15, 12, 9};
    private static final String DOORED = """
            {"count":[7,9],"loops":0.4,"chambers":[{"max":4}],"rooms":[{"place":["tower"],"weight":4},{"place":["cellar"],"weight":2}]%s}""";

    @Before
    public void bind() {
        DungeonSamples.bind();
        IrisObject tower = tower();
        doReturn(tower).when(DungeonSamples.data).load(IrisObject.class, "tower", false);
        doReturn(DungeonSamples.shell(7, 6, 7, false)).when(DungeonSamples.data).load(IrisObject.class, "cellar", false);
        doReturn(DungeonSamples.shell(5, 5, 4, false)).when(DungeonSamples.data).load(IrisObject.class, "niche", false);
        DungeonSamples.PIECES.with("tower", TOWER[0], TOWER[2], TOWER[1]).doors("tower",
                        door(DoorSide.SOUTH, 2, 1, 8, 1, 3), door(DoorSide.SOUTH, 12, 1, 8, 1, 3), door(DoorSide.NORTH, 5, 1, 0, 1, 3), door(DoorSide.EAST, 14, 7, 4, 1, 3))
                .with("cellar", 7, 7, 6).doors("cellar", door(DoorSide.WEST, 0, 1, 2, 3, 3), door(DoorSide.EAST, 6, 1, 3, 1, 3))
                .with("niche", 5, 4, 5).doors("niche", door(DoorSide.EAST, 4, 1, 1, 1, 3));
    }

    @After
    public void unbind() {
        IrisPlatforms.unbind();
    }

    @Test
    public void theSameSeedDigsTheSameDungeon() {
        for (long seed = 0; seed < 6; seed++) {
            Dug one = dug(seed, "");
            Dug two = dug(seed, "");
            assertEquals(one.plan().pieces(), two.plan().pieces());
            assertEquals(one.world().written, two.world().written);
        }
    }

    @Test
    public void corridorsArriveAtListedDoorsAndTheWallsStayClosed() {
        int severalOnOneSide = 0;
        int upstairs = 0;
        for (long seed = 0; seed < SEEDS; seed++) {
            Dug dug = dug(seed, "");
            for (DungeonRoom room : fitted(dug)) {
                for (Map.Entry<RoomDoor, DungeonLink> used : room.doors().entrySet()) {
                    PieceDoor listed = used.getKey().listed();
                    DungeonLink link = used.getValue();
                    Step last = link.to() == room ? link.steps().getLast() : link.steps().getFirst();
                    int x = last.x() - listed.side().stepX();
                    int z = last.z() - listed.side().stepZ();
                    assertTrue(dug.name() + " " + last + " ends at " + listed, listed.columns().contains(x, z));
                    assertEquals("one walks in level", listed.y() - 1, last.floor());
                    assertEquals(dug.name(), "", dug.world().block(x, listed.y(), z));
                }
                List<RoomDoor> doors = List.copyOf(room.doors().keySet());
                severalOnOneSide += doors.stream().anyMatch(door -> doors.stream().anyMatch(other -> other != door && other.side() == door.side())) ? 1 : 0;
                upstairs += doors.stream().anyMatch(door -> door.listed().y() > room.box().minY() + 4) ? 1 : 0;
                assertClosed(dug, room.fitted());
            }
        }
        assertTrue(severalOnOneSide + " rooms with several doors on one side", severalOnOneSide > 3);
        assertTrue(upstairs + " rooms entered upstairs", upstairs > 3);
    }

    @Test
    public void everyRoomIsReachedThroughItsDoors() {
        List<String> failures = new ArrayList<>();
        int rooms = 0;
        for (long seed = 0; seed < SEEDS; seed++) {
            for (LayoutTerrain land : new LayoutTerrain[]{SampleLand.flat(), SampleLand.hills(seed)}) {
                Dug dug = dig("doors", DOORED.formatted(""), land, seed, 0);
                if (dug != null) {
                    rooms += fitted(dug).size();
                    failures.addAll(cutOff(dug));
                    assertInReach(dug);
                    assertApart(dug);
                }
            }
        }
        assertEquals(String.join("\n", failures), 0, failures.size());
        assertTrue(rooms + " rooms with doors", rooms > 100);
    }

    @Test
    public void aDoorNoCorridorLeadsToIsFilledOrCapped() {
        int capped = 0;
        for (long seed = 0; seed < SEEDS; seed++) {
            for (DungeonRoom room : fitted(dug(seed, ""))) {
                for (RoomDoor exit : room.exits()) {
                    assertEquals(room.doors().containsKey(exit), room.fitted().isUsed(exit.index()));
                }
            }
            Dug dug = dug(seed, ",\"caps\":[{\"place\":[\"niche\"]}]");
            assertApart(dug);
            assertEquals(List.of(), cutOff(dug));
            capped += dug.map().caps().size();
            for (FittedPiece cap : dug.map().caps()) {
                assertTrue(dug.name() + " has a cap that leads nowhere", fitted(dug).stream().anyMatch(room -> meets(cap, room.fitted())));
                assertClosed(dug, cap);
                assertTrue("one can look into it", dug.world().isDug(cap.x(), cap.y() + 1, cap.z()));
            }
        }
        assertTrue(capped + " caps", capped > 10);
    }

    @Test
    public void aCapStaysAsSavedBehindItsDoorway() {
        IrisObject wall = DungeonSamples.wall();
        doReturn(wall).when(DungeonSamples.data).load(IrisObject.class, "wall", false);
        DungeonSamples.PIECES.with("wall", 5, 3, 5).doors("wall", door(DoorSide.SOUTH, 2, 1, 2, 1, 3));
        int caps = 0;
        for (long seed = 0; seed < SEEDS; seed++) {
            Dug dug = dug(seed, ",\"caps\":[{\"place\":[\"wall\"]}]");
            for (FittedPiece cap : dug.map().caps()) {
                DungeonSamples.assertAsSaved(dug.name(), dug.world(), cap, wall);
                caps++;
            }
        }
        assertTrue(caps + " caps", caps > 10);
    }

    private static boolean meets(FittedPiece cap, FittedPiece room) {
        for (int door = 0; door < room.doors().size(); door++) {
            if (room.isUsed(door) && cap.meets(0, room, door)) {
                return true;
            }
        }
        return false;
    }

    /** The outside of an object is whole but for the doors in use. */
    private static void assertClosed(Dug dug, FittedPiece piece) {
        LayoutBounds walls = piece.box().columns();
        for (int[] column : DungeonSamples.columns(walls)) {
            if (walls.grown(-1).contains(column[0], column[1])) {
                continue;
            }
            for (int y = piece.box().minY(); y <= piece.box().maxY(); y++) {
                boolean door = false;
                for (int index = 0; index < piece.doors().size(); index++) {
                    PieceDoor listed = piece.doors().get(index);
                    door |= piece.isUsed(index) && listed.columns().contains(column[0], column[1]) && y >= listed.y() && y < listed.y() + listed.height();
                }
                assertEquals(dug.name() + " " + piece.option().key() + " at " + column[0] + "," + y + "," + column[1], !door, !dug.world().block(column[0], y, column[1]).isEmpty());
            }
        }
    }

    private static void assertApart(Dug dug) {
        List<LayoutBox> boxes = new ArrayList<>();
        dug.map().rooms().forEach(room -> boxes.add(room.box()));
        dug.map().caps().forEach(cap -> boxes.add(cap.box()));
        for (int one = 0; one < boxes.size(); one++) {
            for (int other = one + 1; other < boxes.size(); other++) {
                assertFalse(dug.name() + " " + boxes.get(one) + " overlaps " + boxes.get(other), boxes.get(one).intersects(boxes.get(other), 0));
            }
        }
    }

    private static List<DungeonRoom> fitted(Dug dug) {
        return dug.map().rooms().stream().filter(room -> room.fitted() != null).toList();
    }

    private static Dug dug(long seed, String more) {
        Dug dug = dig("doors", DOORED.formatted(more), SampleLand.flat(), seed, 0);
        assertNotNull("seed " + seed, dug);
        return dug;
    }

    /** The doorways are walled up in the object itself, so whatever is open was dug by the dungeon. */
    private static IrisObject tower() {
        IrisObject tower = DungeonSamples.shell(TOWER[0], TOWER[1], TOWER[2], false);
        for (int x = 1; x < 14; x++) {
            for (int z = 1; z < 8; z++) {
                if (z != 1 || x < 3) {
                    put(tower, x, 6, z, "minecraft:cobblestone");
                }
            }
        }
        for (int step = 0; step < 6; step++) {
            for (int under = 1; under <= step; under++) {
                put(tower, 8 - step, under, 1, "minecraft:cobblestone");
            }
            put(tower, 8 - step, step + 1, 1, "minecraft:stone_stairs[facing=west,half=bottom,shape=straight,waterlogged=false]");
        }
        return tower;
    }

    private static void put(IrisObject object, int x, int y, int z, String block) {
        object.getBlocks().put(new IrisBlockVector(x - object.getW() / 2, y - object.getH() / 2, z - object.getD() / 2), B.getState(block));
    }
}
