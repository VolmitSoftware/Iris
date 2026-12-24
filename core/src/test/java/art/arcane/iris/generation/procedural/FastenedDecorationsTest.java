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

import org.junit.AfterClass;
import org.junit.BeforeClass;
import org.junit.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

import static org.junit.Assert.assertEquals;

/** What the game drops without a whole side to hold on to only goes where it has one. */
public class FastenedDecorationsTest {
    private static final String LICHEN = "minecraft:glow_lichen[down=false,east=false,north=false,south=false,up=false,west=false]";
    private static final String VINE = "minecraft:vine[east=false,north=false,south=false,up=false,west=false]";
    private static final String BUD = "minecraft:large_amethyst_bud[facing=up]";
    private static final List<String> FASTENED = List.of(LICHEN, VINE, BUD, "minecraft:amethyst_cluster[facing=up]",
            "minecraft:sculk_vein[down=false,east=false,north=false,south=false,up=false,west=false]", "minecraft:wall_torch", "minecraft:ladder",
            "minecraft:stone_button[face=wall]", "minecraft:lever[face=wall,facing=north]", "minecraft:oak_wall_sign[facing=north]",
            "minecraft:shelf_mushroom[age=1,facing=north]", "minecraft:bell[attachment=single_wall,facing=north]");
    private static final Set<String> ALL_SIDES = Set.of("east", "north", "south", "west");
    private static final Set<String> NONE = Set.of();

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
    public void sidesHaveToBeWhole() {
        for (String fastened : FASTENED) {
            assertEquals(fastened, ALL_SIDES, around("minecraft:stone", "SIDE", fastened));
            assertEquals(fastened, ALL_SIDES, around("minecraft:stone_slab[type=double]", "SIDE", fastened));
            assertEquals(fastened, NONE, around("minecraft:stone_slab[type=bottom]", "SIDE", fastened));
            assertEquals(fastened, NONE, around("minecraft:stone_slab[type=top]", "SIDE", fastened));
            assertEquals(fastened, NONE, around("minecraft:oak_fence", "SIDE", fastened));
        }
        assertEquals("a cobweb hangs anywhere", ALL_SIDES, around("minecraft:stone_slab[type=bottom]", "SIDE", "minecraft:cobweb"));
    }

    @Test
    public void theBackOfAStairIsWhole() {
        for (String fastened : FASTENED) {
            for (String side : ALL_SIDES) {
                assertEquals(fastened, Set.of(side), around(stair(side, "bottom", "straight"), "SIDE", fastened));
                assertEquals(fastened, Set.of(side), around(stair(side, "top", "straight"), "SIDE", fastened));
            }
        }
        assertEquals("the outside of a corner has no whole side", NONE, around(stair("north", "bottom", "outer_left"), "SIDE", BUD));
        assertEquals(Set.of("north", "west"), around(stair("north", "bottom", "inner_left"), "SIDE", BUD));
        assertEquals(Set.of("north", "east"), around(stair("north", "bottom", "inner_right"), "SIDE", BUD));
    }

    @Test
    public void topsAndBottomsHaveToBeWhole() {
        for (String lying : List.of("minecraft:stone_slab[type=bottom]", stair("north", "bottom", "straight"))) {
            for (String fastened : List.of("minecraft:lantern", "minecraft:torch", BUD)) {
                assertEquals(lying, NONE, around(lying, "TOP", fastened));
                assertEquals(lying, NONE, around(lying, "ABOVE", fastened));
            }
            assertEquals(lying, Set.of("down"), around(lying, "BOTTOM", "minecraft:lantern"));
            assertEquals(lying, Set.of("down"), around(lying, "BELOW", LICHEN));
            assertEquals("a chest stands on anything", Set.of("up"), around(lying, "TOP", "minecraft:chest"));
        }
        for (String upper : List.of("minecraft:stone_slab[type=top]", stair("north", "top", "straight"))) {
            assertEquals(upper, Set.of("up"), around(upper, "TOP", "minecraft:lantern"));
            assertEquals(upper, NONE, around(upper, "BOTTOM", "minecraft:lantern"));
            assertEquals(upper, NONE, around(upper, "BELOW", "minecraft:hanging_roots"));
        }
    }

    @Test
    public void lanternsAndTorchesAlsoStandOnPosts() {
        for (String post : List.of("minecraft:oak_fence", "minecraft:stone_brick_wall", "minecraft:iron_chain[axis=y]", "minecraft:iron_bars")) {
            assertEquals(post, Set.of("up"), around(post, "TOP", "minecraft:lantern"));
            assertEquals(post, Set.of("up"), around(post, "TOP", "minecraft:torch"));
            assertEquals(post, Set.of("down"), around(post, "BOTTOM", "minecraft:lantern"));
            assertEquals(post, NONE, around(post, "TOP", BUD));
        }
        assertEquals("a chain that lies is no post", NONE, around("minecraft:iron_chain[axis=y]", "BOTTOM", "minecraft:lantern", 0));
    }

    @Test
    public void onlyClimbingPlantsHoldOnToLeaves() {
        assertEquals(ALL_SIDES, around("minecraft:oak_leaves", "SIDE", LICHEN));
        assertEquals(ALL_SIDES, around("minecraft:oak_leaves", "SIDE", VINE));
        assertEquals(Set.of("down"), around("minecraft:oak_leaves", "BELOW", "minecraft:pale_hanging_moss[tip=true]"));
        assertEquals(NONE, around("minecraft:oak_leaves", "SIDE", BUD));
        assertEquals(NONE, around("minecraft:oak_leaves", "SIDE", "minecraft:wall_torch"));
    }

    @Test
    public void lightsAndTheLikeAreWholeToo() {
        for (String whole : List.of("minecraft:glowstone", "minecraft:sea_lantern", "minecraft:jack_o_lantern", "minecraft:redstone_block",
                "minecraft:waxed_copper_bulb", "minecraft:copper_grate", "minecraft:glass")) {
            assertEquals(whole, ALL_SIDES, around(whole, "SIDE", BUD));
        }
    }

    /** A spot that is left out counts for nothing: neither toward {@code max} nor in what the others get. */
    @Test
    public void spotsLeftOutChangeNothingElse() {
        String two = "{\"materials\":[{\"role\":\"rock\",\"block\":\"minecraft:stone\"},{\"role\":\"cut\",\"block\":\"minecraft:stone_slab[type=bottom]\"}],"
                + "\"parts\":[{\"role\":\"rock\",\"blocks\":[{\"up\":9}]},{\"role\":\"cut\",\"blocks\":[{\"right\":5,\"up\":9}]}],"
                + "\"decorations\":[{\"at\":\"SIDE\",\"chance\":1,\"max\":4,\"block\":\"" + BUD + "\"}]}";
        for (int seed = 0; seed < 8; seed++) {
            Map<String, String> blocks = BakedBlocks.of(fixture.written(two.replace("\"materials\"", "\"seed\":" + seed + ",\"materials\"")).previewVariant(0).orElseThrow());
            assertEquals(4, blocks.values().stream().filter(state -> state.contains("amethyst")).count());
        }
    }

    private static String stair(String facing, String half, String shape) {
        return "minecraft:stone_stairs[facing=" + facing + ",half=" + half + ",shape=" + shape + "]";
    }

    /** The sides of a lone block well above the ground that a decoration went to. */
    private static Set<String> around(String block, String at, String decoration) {
        return around(block, at, decoration, 90);
    }

    /** @param pitch 0 lays a block that has an axis on its side */
    private static Set<String> around(String block, String at, String decoration, int pitch) {
        Map<String, String> blocks = BakedBlocks.of(fixture.written("{\"materials\":[{\"role\":\"rock\",\"block\":\"" + block + "\"}],\"parts\":[{\"offset\":{\"y\":9},\"stem\":{\"length\":1,\"pitch\":" + pitch + "}}],"
                + "\"decorations\":[{\"at\":\"" + at + "\",\"chance\":1,\"block\":\"" + decoration + "\"}]}").previewVariant(0).orElseThrow());
        Set<String> sides = new TreeSet<>();
        for (BlockFace face : BlockFace.values()) {
            if (blocks.containsKey(BakedBlocks.at(face.stepX(), 9 + face.stepY(), face.stepZ()))) {
                sides.add(face.key());
            }
        }
        assertEquals(blocks.toString(), blocks.size() - 1, sides.size());
        return sides;
    }
}
