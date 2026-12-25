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
import art.arcane.iris.structure.layout.DungeonLink.Kind;
import art.arcane.iris.structure.layout.DungeonLink.Part;
import art.arcane.iris.structure.layout.DungeonSamples.Dug;
import art.arcane.iris.structure.object.IrisObject;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

import static art.arcane.iris.structure.layout.DungeonSamples.assertInReach;
import static art.arcane.iris.structure.layout.DungeonSamples.cutOff;
import static art.arcane.iris.structure.layout.DungeonSamples.dig;
import static art.arcane.iris.structure.layout.PieceDoorTest.door;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.doReturn;

public class DungeonPassagesTest {
    private static final long SEEDS = 16;
    private static final int DROP = 6;
    private static final String PASSAGES = """
            "passages":[{"place":["hall"],"weight":3},{"place":["bend"]},{"place":["stairs"]}]""";
    private static final String TWO_LEVELS = """
            {"count":[8,9],"levels":2,"branches":0.4,"loops":0,"chambers":[{}],%s}""";

    @Before
    public void bind() {
        DungeonSamples.bind();
        doReturn(DungeonSamples.shell(5, 5, 9, false)).when(DungeonSamples.data).load(IrisObject.class, "hall", false);
        doReturn(DungeonSamples.shell(7, 5, 7, false)).when(DungeonSamples.data).load(IrisObject.class, "bend", false);
        doReturn(DungeonSamples.shell(9, 6, 9, false)).when(DungeonSamples.data).load(IrisObject.class, "chapel", false);
        doReturn(DungeonSamples.shell(7, 5, 7, false)).when(DungeonSamples.data).load(IrisObject.class, "fork", false);
        doReturn(DungeonSamples.shell(5, 5, 4, false)).when(DungeonSamples.data).load(IrisObject.class, "niche", false);
        doReturn(stairs()).when(DungeonSamples.data).load(IrisObject.class, "stairs", false);
        DungeonSamples.PIECES
                .with("hall", 5, 9, 5).doors("hall", door(DoorSide.SOUTH, 1, 1, 8, 3, 3), door(DoorSide.NORTH, 1, 1, 0, 3, 3))
                .with("bend", 7, 7, 5).doors("bend", door(DoorSide.SOUTH, 2, 1, 6, 3, 3), door(DoorSide.EAST, 6, 1, 2, 3, 3))
                .with("fork", 7, 7, 5).doors("fork", door(DoorSide.SOUTH, 2, 1, 6, 3, 3), door(DoorSide.EAST, 6, 1, 2, 3, 3), door(DoorSide.WEST, 0, 1, 2, 3, 3))
                .with("niche", 5, 4, 5).doors("niche", door(DoorSide.SOUTH, 1, 1, 3, 3, 3))
                .with("stairs", 5, 10, 11).doors("stairs", door(DoorSide.SOUTH, 1, 1, 9, 3, 3), door(DoorSide.NORTH, 1, 1 + DROP, 0, 3, 3))
                .with("chapel", 9, 9, 6).doors("chapel", door(DoorSide.SOUTH, 3, 1, 8, 3, 3), door(DoorSide.WEST, 0, 1, 3, 3, 3), door(DoorSide.EAST, 8, 1, 4, 1, 2));
    }

    @After
    public void unbind() {
        IrisPlatforms.unbind();
    }

    @Test
    public void theSameSeedDigsTheSameDungeon() {
        for (long seed = 0; seed < 6; seed++) {
            Dug one = dug(seed, TWO_LEVELS.formatted(PASSAGES));
            Dug two = dug(seed, TWO_LEVELS.formatted(PASSAGES));
            assertEquals(one.plan().pieces(), two.plan().pieces());
            assertEquals(one.world().written, two.world().written);
        }
    }

    @Test
    public void roomsAreJoinedByPiecesDoorToDoor() {
        int handBuilt = 0;
        int ways = 0;
        for (long seed = 0; seed < SEEDS; seed++) {
            Dug dug = dug(seed, TWO_LEVELS.formatted(PASSAGES));
            for (DungeonLink link : dug.map().links()) {
                ways += link.kind() == Kind.WAY ? 1 : 0;
                handBuilt += link.parts().isEmpty() ? 0 : 1;
                assertJoined(dug, link);
            }
        }
        assertTrue(handBuilt + " of " + ways, handBuilt > 0.8 * ways);
    }

    @Test
    public void handBuiltStairsLeadToTheNextLevel() {
        int stairs = 0;
        for (long seed = 0; seed < SEEDS; seed++) {
            Dug dug = dug(seed, TWO_LEVELS.formatted(PASSAGES));
            List<Integer> floors = floors(dug);
            assertEquals(dug.name(), 2, floors.size());
            assertEquals("the levels lie as far apart as the stairs reach", 0, (floors.getLast() - floors.getFirst()) % DROP);
            stairs += dug.map().links().stream().anyMatch(link -> link.parts().stream().anyMatch(part -> part.piece().option().key().equals("stairs"))) ? 1 : 0;
        }
        assertTrue(stairs + " dungeons with hand-built stairs", stairs > SEEDS / 2);
    }

    @Test
    public void everyRoomIsReachedAndNothingOverlaps() {
        List<String> failures = new ArrayList<>();
        String fitted = """
                {"count":[8,9],"levels":2,"branches":0.4,"loops":0.4,"chambers":[{"max":4},{"max":2,"shape":"CAVERN"}],"rooms":[{"place":["chapel"],"weight":3},{"place":["cell"],"max":2}],%s}""";
        for (long seed = 0; seed < SEEDS; seed++) {
            for (String layout : new String[]{TWO_LEVELS, fitted}) {
                for (LayoutTerrain land : new LayoutTerrain[]{SampleLand.flat(), SampleLand.hills(seed)}) {
                    Dug dug = dig("passages", layout.formatted(PASSAGES), land, seed, 0);
                    if (dug != null) {
                        failures.addAll(cutOff(dug));
                        assertInReach(dug);
                        assertApart(dug);
                        dug.map().links().forEach(link -> assertJoined(dug, link));
                    }
                }
            }
        }
        assertEquals(String.join("\n", failures), 0, failures.size());
    }

    @Test
    public void aCorridorIsDugWhereNoPieceFits() {
        Dug dug = dug(3, TWO_LEVELS.formatted("\"passages\":[{\"place\":[\"hall\"],\"max\":2}]"));
        assertEquals(2, dug.map().links().stream().mapToInt(link -> link.parts().size()).sum());
        assertTrue(dug.map().rooms().size() >= 8);
        assertEquals(List.of(), cutOff(dug));
    }

    @Test
    public void aDoorOfAPieceNothingFollowsIsClosed() {
        int capped = 0;
        for (long seed = 0; seed < SEEDS; seed++) {
            Dug dug = dug(seed, TWO_LEVELS.formatted("\"passages\":[{\"place\":[\"fork\"]},{\"place\":[\"hall\"]}],\"caps\":[{\"place\":[\"niche\"]}]"));
            for (DungeonLink link : dug.map().links()) {
                for (Part part : link.parts()) {
                    for (int door = 0; door < part.piece().doors().size(); door++) {
                        int behind = door;
                        boolean cap = dug.map().caps().stream().anyMatch(niche -> niche.meets(0, part.piece(), behind));
                        assertEquals(dug.name(), door == part.in() || door == part.out() || cap, part.piece().isUsed(door));
                        capped += cap ? 1 : 0;
                    }
                }
            }
            assertApart(dug);
        }
        assertTrue(capped + " caps", capped > 5);
    }

    @Test
    public void branchesGoDownWhenAsked() {
        String layout = """
                {"count":[9,10],"levels":3,"branches":0.6,"loops":0,"chambers":[{}],"branchesDown":%s}""";
        int down = 0;
        for (long seed = 0; seed < SEEDS; seed++) {
            assertEquals("only the way to the end room", 2, stairsDown(dug(seed, layout.formatted("0"))));
            Dug dug = dug(seed, layout.formatted("1"));
            assertEquals("no branch digs a level of its own", 3, floors(dug).size());
            assertEquals(List.of(), cutOff(dug));
            down += stairsDown(dug) - 2;
        }
        assertTrue(down + " branches down", down > SEEDS);
    }

    private static long stairsDown(Dug dug) {
        return dug.map().links().stream().filter(link -> link.kind() == Kind.WAY && link.from().floor() > link.to().floor()).count();
    }

    private static List<Integer> floors(Dug dug) {
        return dug.map().rooms().stream().map(DungeonRoom::floor).distinct().sorted().toList();
    }

    /** One piece leads into the next, and the outer two into the rooms. */
    private static void assertJoined(Dug dug, DungeonLink link) {
        List<Part> parts = link.parts();
        for (int index = 1; index < parts.size(); index++) {
            assertTrue(dug.name(), parts.get(index).piece().meets(parts.get(index).in(), parts.get(index - 1).piece(), parts.get(index - 1).out()));
        }
        if (parts.isEmpty()) {
            return;
        }
        assertLeadsInto(dug, link, link.from(), parts.getFirst().piece(), parts.getFirst().in());
        assertLeadsInto(dug, link, link.to(), parts.getLast().piece(), parts.getLast().out());
    }

    private static void assertLeadsInto(Dug dug, DungeonLink link, DungeonRoom room, FittedPiece piece, int door) {
        PieceDoor listed = piece.doors().get(door);
        RoomDoor exit = room.doors().entrySet().stream().filter(entry -> entry.getValue() == link).findFirst().orElseThrow().getKey();
        assertEquals(listed.side().opposite(), exit.side());
        assertEquals(dug.name(), listed.y() - 1, room.floor(exit));
        if (room.fitted() != null) {
            assertTrue(dug.name(), piece.meets(door, room.fitted(), exit.index()));
        }
        LayoutBounds opening = listed.columns();
        for (int[] column : DungeonSamples.columns(listed.outward(listed.recess(piece.box().columns()) + 1))) {
            assertTrue(dug.name() + " leads into " + room.walls(), room.walls().contains(column[0], column[1]));
            assertTrue(dug.name() + " is walled up at " + column[0] + "," + column[1] + " behind " + opening, dug.world().isDug(column[0], listed.y(), column[1]));
        }
    }

    private static void assertApart(Dug dug) {
        List<LayoutBox> boxes = new ArrayList<>();
        dug.map().rooms().forEach(room -> boxes.add(new LayoutBox(room.walls(), room.box().minY(), room.box().maxY())));
        dug.map().caps().forEach(cap -> boxes.add(cap.box()));
        dug.map().links().forEach(link -> link.parts().forEach(part -> boxes.add(part.piece().box())));
        for (int one = 0; one < boxes.size(); one++) {
            for (int other = one + 1; other < boxes.size(); other++) {
                assertFalse(dug.name() + " " + boxes.get(one) + " overlaps " + boxes.get(other), boxes.get(one).intersects(boxes.get(other), 0));
            }
        }
    }

    private static Dug dug(long seed, String layout) {
        Dug dug = dig("passages", layout, SampleLand.flat(), seed, 0);
        assertNotNull("seed " + seed, dug);
        return dug;
    }

    /** One walks in high in the north and out low in the south. */
    private static IrisObject stairs() {
        IrisObject stairs = DungeonSamples.shell(5, 11, 10, false);
        for (int x = 1; x < 4; x++) {
            for (int z = 1; z < 2 + DROP; z++) {
                int top = z == 1 ? DROP : DROP + 2 - z;
                for (int y = 1; y < top; y++) {
                    put(stairs, x, y, z, "minecraft:cobblestone");
                }
                put(stairs, x, top, z, z == 1 ? "minecraft:cobblestone" : "minecraft:stone_stairs[facing=north,half=bottom,shape=straight,waterlogged=false]");
            }
        }
        return stairs;
    }

    private static void put(IrisObject object, int x, int y, int z, String block) {
        object.getBlocks().put(new IrisBlockVector(x - object.getW() / 2, y - object.getH() / 2, z - object.getD() / 2), B.getState(block));
    }
}
