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

package art.arcane.iris.generation.procedural.built;

import art.arcane.iris.generation.procedural.BlockFace;
import art.arcane.iris.generation.procedural.GameLikeBlocks;
import art.arcane.iris.generation.procedural.ObjectBuilder;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.spi.IrisPlatforms;
import art.arcane.iris.testsupport.AtlasRegistries;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import com.google.gson.Gson;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.io.IOException;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** Asks for the cut blocks of families as the game names them, over a platform that has only those blocks. */
public class BlockFormsTest {
    private static final Set<String> GAME = Set.of(
            "stone_bricks", "stone_brick_stairs", "stone_brick_slab", "stone_brick_wall", "mossy_stone_bricks", "mossy_stone_brick_stairs",
            "cracked_stone_bricks", "cobblestone", "cobblestone_stairs", "stone_stairs", "stone_slab", "stone_button", "stone_pressure_plate",
            "oak_planks", "oak_log", "stripped_oak_log", "oak_stairs", "oak_slab", "oak_fence", "oak_fence_gate", "oak_door", "oak_trapdoor",
            "spruce_planks", "spruce_log", "spruce_stairs", "spruce_door", "deepslate", "deepslate_tiles", "deepslate_tile_stairs",
            "cobbled_deepslate", "quartz_block", "quartz_stairs", "sandstone", "cut_sandstone", "sandstone_stairs", "cut_sandstone_slab",
            "purpur_block", "purpur_pillar", "purpur_stairs", "copper_block", "cut_copper_stairs", "glass", "glass_pane", "red_stained_glass",
            "red_stained_glass_pane", "iron_block", "iron_bars", "white_concrete", "nether_bricks", "nether_brick_fence", "prismarine",
            "prismarine_stairs", "prismarine_wall", "prismarine_bricks", "brick_wall", "brick_stairs", "dark_prismarine", "dark_prismarine_stairs",
            "quartz_bricks", "gilded_blackstone", "blackstone_stairs", "packed_mud", "mud_bricks", "mud_brick_slab", "waxed_oxidized_cut_copper",
            "copper_door", "waxed_oxidized_copper_door", "cracked_polished_blackstone_bricks", "polished_blackstone_brick_stairs",
            "end_stone", "end_stone_bricks", "end_stone_brick_stairs", "red_wool", "red_wool_slab", "red_carpet", "moss_block", "moss_carpet");

    private ObjectBuilder blocks;

    @Before
    public void bindPlatform() {
        new GameLikeBlocks(GAME).bind();
        blocks = new ObjectBuilder(mock(IrisData.class));
    }

    @After
    public void unbindPlatform() {
        IrisPlatforms.unbind();
    }

    @Test
    public void aFamilyIsFoundByHowTheGameNamesIt() {
        assertMember("stone_bricks", BlockForm.STAIRS, "stone_brick_stairs");
        assertMember("mossy_stone_bricks", BlockForm.STAIRS, "mossy_stone_brick_stairs");
        assertMember("deepslate_tiles", BlockForm.STAIRS, "deepslate_tile_stairs");
        assertMember("oak_planks", BlockForm.DOOR, "oak_door");
        assertMember("stripped_oak_log", BlockForm.STAIRS, "oak_stairs");
        assertMember("quartz_block", BlockForm.STAIRS, "quartz_stairs");
        assertMember("purpur_pillar", BlockForm.STAIRS, "purpur_stairs");
        assertMember("copper_block", BlockForm.STAIRS, "cut_copper_stairs");
        assertMember("red_stained_glass", BlockForm.PANE, "red_stained_glass_pane");
        assertMember("iron_block", BlockForm.PANE, "iron_bars");
        assertMember("dark_prismarine", BlockForm.STAIRS, "dark_prismarine_stairs");
    }

    @Test
    public void aFamilyWithoutTheMemberGivesTheClosestThing() {
        assertMember("cracked_stone_bricks", BlockForm.STAIRS, "stone_brick_stairs");
        assertMember("oak_planks", BlockForm.WALL, "oak_fence");
        assertMember("stone_bricks", BlockForm.FENCE, "stone_brick_wall");
        assertMember("nether_bricks", BlockForm.WALL, "nether_brick_fence");
        assertMember("stone_bricks", BlockForm.DOOR, "oak_door");
        assertMember("white_concrete", BlockForm.STAIRS, "white_concrete");
    }

    @Test
    public void aBlockThatIsAlreadyCutStaysAsItIs() {
        assertMember("oak_fence", BlockForm.FENCE, "oak_fence");
        assertMember("iron_bars", BlockForm.PANE, "iron_bars");
        assertMember("oak_fence", BlockForm.FULL, "oak_fence");
    }

    @Test
    public void onlyBlocksWithAShapeOrASideHaveToTurnByQuarters() {
        new GameLikeBlocks().bind();
        for (String key : List.of("oak_stairs", "oak_slab[type=bottom]", "stone_brick_wall", "glass_pane", "small_amethyst_bud[facing=up]", "vine[north=true]",
                "glow_lichen[down=true]", "pointed_dripstone[vertical_direction=down]", "wall_torch[facing=east]", "chest", "furnace[facing=west]",
                "rail[shape=north_south]", "red_mushroom_block[down=true,east=false,north=true,south=true,up=true,west=true]")) {
            assertTrue(key, BlockForms.hasShape(state(key)));
        }
        for (String key : List.of("stone", "oak_log[axis=x]", "oak_leaves[distance=1,persistent=true]", "oak_slab[type=double]", "sea_lantern", "glass",
                "poppy", "water", "red_mushroom_block[down=true,east=true,north=true,south=true,up=true,west=true]")) {
            assertFalse(key, BlockForms.hasShape(state(key)));
        }
    }

    @Test
    public void aMaterialCanNameItsOwnCutBlocks() {
        MaterialForms forms = new Gson().fromJson("{\"door\":\"minecraft:spruce_door\"}", MaterialForms.class);

        assertEquals("minecraft:spruce_door", BlockForms.nameOf(BlockForms.shaped(blocks, state("oak_planks"), BlockShape.of(BlockForm.DOOR), forms)));
        assertEquals("minecraft:oak_stairs", BlockForms.nameOf(BlockForms.shaped(blocks, state("oak_planks"), BlockShape.of(BlockForm.STAIRS), forms)));
    }

    @Test
    public void cutBlocksAreTurnedAndPutOnTheirHalf() {
        String stairs = BlockForms.shaped(blocks, state("oak_planks"), BlockShape.facing(BlockForm.STAIRS, BlockFace.WEST).onUpperHalf(), null).key();
        String slab = BlockForms.shaped(blocks, state("oak_planks"), BlockShape.of(BlockForm.SLAB).onUpperHalf(), null).key();
        String door = BlockForms.shaped(blocks, state("oak_planks"), BlockShape.facing(BlockForm.DOOR, BlockFace.EAST).onUpperHalf(), null).key();
        String beam = BlockForms.shaped(blocks, state("oak_log"), BlockShape.facing(BlockForm.FULL, BlockFace.EAST), null).key();

        assertTrue(stairs, stairs.contains("facing=west") && stairs.contains("half=top"));
        assertTrue(slab, slab.contains("type=top"));
        assertTrue(door, door.contains("facing=east") && door.contains("half=upper"));
        assertEquals("minecraft:oak_log[axis=x]", beam);
    }

    @Test
    public void wearFindsRelativesThatKeepTheCutAndDirection() {
        NativeBlockState stairs = BlockForms.shaped(blocks, state("stone_bricks"), BlockShape.facing(BlockForm.STAIRS, BlockFace.EAST), null);
        String mossy = BlockForms.worn(stairs, BlockForms.Weathering.MOSSY).key();

        assertTrue(mossy, mossy.startsWith("minecraft:mossy_stone_brick_stairs[") && mossy.contains("facing=east"));
        assertEquals("minecraft:cracked_stone_bricks", BlockForms.worn(state("stone_bricks"), BlockForms.Weathering.CRACKED).key());
        assertEquals("minecraft:cobbled_deepslate", BlockForms.worn(state("deepslate"), BlockForms.Weathering.COBBLED).key());
        assertEquals("minecraft:oak_planks", BlockForms.worn(state("oak_planks"), BlockForms.Weathering.MOSSY).key());
        assertEquals("minecraft:mossy_stone_bricks", BlockForms.worn(state("mossy_stone_bricks"), BlockForms.Weathering.MOSSY).key());
    }

    @Test
    public void onlyWholeBlocksFillTheirSpace() {
        assertTrue(BlockForms.fillsBlock(state("stone_bricks")));
        assertTrue(BlockForms.fillsBlock(state("glass")));
        assertFalse(BlockForms.fillsBlock(state("oak_stairs")));
        assertFalse(BlockForms.fillsBlock(state("glass_pane")));
        assertFalse(BlockForms.fillsBlock(state("oak_slab")));
    }

    /** A platform without the game's shapes takes everything solid for a whole block. */
    @Test
    public void flatGrowthFillsNothingEvenWhereThePlatformCallsItSolid() {
        for (String name : List.of("vine", "glow_lichen", "sculk_vein", "resin_clump")) {
            NativeBlockState solid = mock(NativeBlockState.class);
            when(solid.materialKey()).thenReturn("minecraft:" + name);
            when(solid.isOccluding()).thenReturn(true);
            assertFalse(name, BlockForms.fillsBlock(solid));
        }
    }

    /** Words that tell what was done to a block's surface, not what it is made of. */
    private static final Set<String> FINISHES = Set.of("stripped", "cracked", "chiseled", "polished", "smooth", "cut", "mossy", "waxed");
    /** Words for how a full block is laid, which the names of its cut blocks may leave out or add. */
    private static final Set<String> LAID = Set.of("planks", "block", "log", "wood", "stem", "hyphae", "pillar", "brick", "tile");
    /** Blocks the game cuts under another name. */
    private static final Map<String, String> NAMED_OTHERWISE = Map.of("gilded_blackstone", "blackstone", "packed_mud", "mud_bricks");

    private static Set<String> madeOf(String name, String ending) {
        String full = name.endsWith(ending) ? name.substring(0, name.length() - ending.length()) : name;
        return Arrays.stream(full.split("_")).map(word -> word.equals("bricks") || word.equals("tiles") ? word.substring(0, word.length() - 1) : word)
                .filter(word -> !FINISHES.contains(word) && !LAID.contains(word)).collect(Collectors.toSet());
    }

    @Test
    public void noFormComesFromAnotherFamily() throws IOException {
        for (Map.Entry<String, Set<String>> version : AtlasRegistries.read().entrySet()) {
            new GameLikeBlocks(version.getValue()).bind();
            for (String name : version.getValue()) {
                String material = NAMED_OTHERWISE.getOrDefault(name, name);
                for (BlockForm form : BlockForm.values()) {
                    String member = BlockForms.nameOf(BlockForms.member(state(name), form));
                    if (!member.equals("minecraft:" + name) && !member.equals(form.common())) {
                        // The game names a carpet by its color alone.
                        String cloth = member.endsWith("_carpet") ? material.replace("_wool", "") : material;
                        String ending = form.instead() != null && !member.endsWith(form.ending()) ? form.instead().ending() : form.ending();
                        assertEquals(version.getKey() + " " + name + " as " + form + " is " + member,
                                cutEnding(cloth).isEmpty() ? madeOf(cloth, "") : madeOf(cloth, cutEnding(cloth)),
                                madeOf(member.substring(member.indexOf(':') + 1), member.endsWith("_bars") ? "_bars" : ending));
                    }
                }
                for (BlockForms.Weathering weathering : BlockForms.Weathering.values()) {
                    String worn = BlockForms.nameOf(BlockForms.worn(state(name), weathering));
                    String plain = worn.substring(worn.indexOf(':') + 1).replace("cobblestone", "stone").replace("cobbled_", "");
                    assertEquals(version.getKey() + " " + name + " " + weathering + " is " + worn,
                            madeOf(name.replace("cobblestone", "stone").replace("cobbled_", ""), ""), madeOf(plain, ""));
                }
            }
        }
    }

    private static String cutEnding(String name) {
        return Arrays.stream(BlockForm.values()).map(BlockForm::ending).filter(ending -> !ending.isEmpty() && name.endsWith(ending))
                .max(Comparator.comparingInt(String::length)).orElse("");
    }

    @Test
    public void aFamilyNamedOtherwiseIsStillFound() {
        assertMember("quartz_bricks", BlockForm.STAIRS, "quartz_stairs");
        assertMember("gilded_blackstone", BlockForm.STAIRS, "blackstone_stairs");
        assertMember("packed_mud", BlockForm.SLAB, "mud_brick_slab");
        assertMember("prismarine_bricks", BlockForm.WALL, "prismarine_wall");
        assertMember("waxed_oxidized_cut_copper", BlockForm.DOOR, "waxed_oxidized_copper_door");
        assertMember("cracked_polished_blackstone_bricks", BlockForm.STAIRS, "polished_blackstone_brick_stairs");
        assertMember("end_stone_bricks", BlockForm.STAIRS, "end_stone_brick_stairs");
        assertEquals("minecraft:end_stone_bricks", BlockForms.worn(state("end_stone_bricks"), BlockForms.Weathering.MOSSY).key());
        assertEquals("minecraft:end_stone", BlockForms.worn(state("end_stone"), BlockForms.Weathering.COBBLED).key());
    }

    @Test
    public void woolIsCutToItsCarpetAndWhatHasNoneToASlab() {
        assertMember("red_wool", BlockForm.CARPET, "red_carpet");
        assertMember("moss_block", BlockForm.CARPET, "moss_carpet");
        assertMember("oak_planks", BlockForm.CARPET, "oak_slab");
        assertMember("red_wool", BlockForm.SLAB, "red_wool_slab");
    }

    private void assertMember(String material, BlockForm form, String expected) {
        assertEquals(material + " as " + form, "minecraft:" + expected, BlockForms.nameOf(BlockForms.member(state(material), form)));
    }

    private NativeBlockState state(String name) {
        return IrisPlatforms.get().registries().blockOrNull("minecraft:" + name);
    }
}
