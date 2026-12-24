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

package art.arcane.iris.generation.procedural;

import art.arcane.iris.structure.object.IrisObject;
import org.junit.AfterClass;
import org.junit.BeforeClass;
import org.junit.Test;

import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;

/** Strands hold on the way the game lets them, and only their last block is a tip. */
public class HangingVinesTest {
    /** A wall of three blocks well above the ground, with a ledge over the column to the east of it. */
    private static final String WALL = "{\"up\":8},{\"up\":7},{\"up\":6},{\"right\":1,\"up\":8}";
    /** The ledge and the block it hangs on by, with nothing beside the column under it. */
    private static final String LEDGE = "{\"up\":8},{\"right\":1,\"up\":8}";
    private static final String POST = IntStream.rangeClosed(0, 8).mapToObj(up -> ",{\"right\":-1,\"up\":" + up + "}").collect(Collectors.joining());
    /** The wall alone, whose top block is the only one that gets a strand. */
    private static final String SIDE_WALL = "{\"up\":8,\"role\":\"top\"},{\"up\":7},{\"up\":6}";
    private static final String BELOW = "\"at\":\"BELOW\"";
    private static final String SIDE = "\"at\":\"SIDE\",\"on\":[\"top\"]";
    private static final String STONE = "minecraft:stone_bricks";
    private static final String VINE = "minecraft:vine[east=false,north=false,south=false,up=false,west=false]";
    private static final String LICHEN = "minecraft:glow_lichen[down=false,east=false,north=false,south=false,up=false,west=false]";
    private static ProceduralFixture fixture;

    @BeforeClass
    public static void bind() throws Exception {
        fixture = ProceduralFixture.bind();
    }

    @AfterClass
    public static void unbind() {
        ProceduralFixture.unbind();
    }

    @Test
    public void aStrandKeepsTheSideItHangsFrom() {
        assertEquals(Map.of(0, "up west", -1, "west", -2, "west", -3, "west"), strand(WALL + POST, VINE, 4));
    }

    @Test
    public void aStrandWithNothingBesideItEndsAtOnce() {
        assertEquals(Map.of(0, "up"), strand(LEDGE + POST, VINE, 4));
    }

    @Test
    public void aSingleVineOnlyHoldsOnAbove() {
        assertEquals(Map.of(0, "up"), strand(WALL + POST, VINE, 1));
    }

    @Test
    public void lichenEndsWithTheWall() {
        assertEquals(Map.of(0, "up west", -1, "west"), strand(WALL + POST, LICHEN, 4));
    }

    @Test
    public void vinesHangFromLeavesToo() {
        assertEquals(Map.of(0, "up west", -1, "west", -2, "west"), strand(WALL + POST, BELOW, VINE, 3, "minecraft:oak_leaves"));
    }

    @Test
    public void onlyTheEndOfAGrowingPlantIsItsTip() {
        assertEquals(List.of("weeping_vines_plant", "weeping_vines_plant", "weeping_vines"), blocks(LEDGE + POST, BELOW, "minecraft:weeping_vines", 3));
        assertEquals(List.of("twisting_vines_plant", "twisting_vines"), blocks(LEDGE + POST, BELOW, "minecraft:twisting_vines", 2));
        assertEquals(List.of("cave_vines_plant[berries=true]", "cave_vines[berries=true]"), blocks(LEDGE + POST, BELOW, "minecraft:cave_vines[berries=true]", 2));
        assertEquals(List.of("pale_hanging_moss[tip=false]", "pale_hanging_moss[tip=true]"), blocks(LEDGE + POST, BELOW, "minecraft:pale_hanging_moss[tip=true]", 2));
        assertEquals(List.of("weeping_vines"), blocks(LEDGE + POST, BELOW, "minecraft:weeping_vines", 1));
    }

    @Test
    public void aStrandCutShortEndsInItsTipToo() {
        assertEquals(List.of("weeping_vines_plant", "weeping_vines"), blocks(LEDGE + POST + ",{\"right\":1,\"up\":5,\"role\":\"top\"}", BELOW + ",\"on\":[\"wall\"]", "minecraft:weeping_vines", 5));
    }

    @Test
    public void vinesHangOnFromTheSideOfAWall() {
        assertEquals(Map.of(1, "west", 0, "west", -1, "west", -2, "west", -3, "west"), strand(SIDE_WALL + POST, SIDE, VINE, 5, STONE));
        assertEquals(Map.of(1, "west"), strand(SIDE_WALL + POST, SIDE, VINE, 1, STONE));
    }

    @Test
    public void whatHoldsOnToTheWallEndsWithIt() {
        assertEquals(Map.of(1, "west", 0, "west", -1, "west"), strand(SIDE_WALL + POST, SIDE, LICHEN, 5, STONE));
        assertEquals(Collections.nCopies(3, "ladder[facing=east,waterlogged=false]"), blocks(SIDE_WALL + POST, SIDE, "minecraft:ladder[facing=north]", 5));
    }

    @Test
    public void otherStrandsHangFromTheirFirstBlock() {
        assertEquals(List.of("weeping_vines_plant", "weeping_vines_plant", "weeping_vines_plant", "weeping_vines"), blocks(SIDE_WALL + POST, SIDE, "minecraft:weeping_vines", 4));
    }

    private static Map<Integer, String> strand(String blocks, String vine, int length) {
        return strand(blocks, BELOW, vine, length, STONE);
    }

    /** The faces each block of the strand holds on by, by its height below the ledge. */
    private static Map<Integer, String> strand(String blocks, String spot, String vine, int length, String wall) {
        Map<Integer, String> faces = new TreeMap<>();
        hung(blocks, spot, vine, length, wall).forEach((height, state) -> faces.put(height, faces(state)));
        return faces;
    }

    /** The blocks of the strand from its top down. */
    private static List<String> blocks(String blocks, String spot, String vine, int length) {
        return new TreeMap<>(hung(blocks, spot, vine, length, STONE)).descendingMap().values().stream().map(state -> state.substring("minecraft:".length())).toList();
    }

    /** What hangs in the column east of the wall, by its height below the ledge. */
    private static Map<Integer, String> hung(String blocks, String spot, String vine, int length, String wall) {
        IrisObject object = fixture.written("{\"materials\":[{\"role\":\"wall\",\"block\":\"" + wall + "\"},{\"role\":\"top\",\"block\":\"" + wall + "\"}],"
                + "\"parts\":[{\"role\":\"wall\",\"blocks\":[" + blocks + "]}],"
                + "\"decorations\":[{" + spot + ",\"chance\":1,\"length\":" + length + ",\"block\":\"" + vine + "\"}]}").previewVariant(0).orElseThrow();
        int[] top = {Integer.MAX_VALUE, Integer.MIN_VALUE};
        object.getBlocks().forEach((position, state) -> {
            if (state.materialKey().equals(wall)) {
                top[0] = Math.min(top[0], position.getBlockX());
                top[1] = Math.max(top[1], position.getBlockY());
            }
        });
        Map<Integer, String> hung = new TreeMap<>();
        object.getBlocks().forEach((position, state) -> {
            if (!state.materialKey().equals(wall) && position.getBlockX() == top[0] + 2 && position.getBlockZ() == 0) {
                hung.put(position.getBlockY() - top[1] + 1, state.key());
            }
        });
        assertFalse("nothing hangs beside the wall", hung.isEmpty());
        return hung;
    }

    private static String faces(String state) {
        StringBuilder faces = new StringBuilder();
        for (String face : new String[]{"up", "down", "north", "east", "south", "west"}) {
            if (state.contains(face + "=true")) {
                faces.append(faces.isEmpty() ? "" : " ").append(face);
            }
        }
        return faces.toString();
    }
}
