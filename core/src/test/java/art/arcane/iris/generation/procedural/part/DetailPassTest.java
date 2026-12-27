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

package art.arcane.iris.generation.procedural.part;

import art.arcane.iris.generation.procedural.BlockFace;
import art.arcane.iris.generation.procedural.GameLikeBlocks;
import art.arcane.iris.generation.procedural.ObjectBuilder;
import art.arcane.iris.generation.procedural.ProceduralBlocks;
import art.arcane.iris.generation.procedural.built.BlockForm;
import art.arcane.iris.generation.procedural.built.BlockShape;
import art.arcane.iris.generation.procedural.built.BuildBlock;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.spi.IrisPlatforms;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import com.google.gson.Gson;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.mockito.Mockito.mock;

public class DetailPassTest {
    private static final PartCanvas.Cell CELL = new PartCanvas.Cell(0, 0, PartCanvas.Axis.NONE, 0);

    private final PartCanvas canvas = new PartCanvas();
    private final Long2ObjectMap<NativeBlockState> painted = new Long2ObjectOpenHashMap<>();
    private ObjectBuilder blocks;

    @Before
    public void bindPlatform() {
        new GameLikeBlocks().bind();
        blocks = new ObjectBuilder(mock(IrisData.class));
        canvas.role("main");
    }

    @After
    public void unbindPlatform() {
        IrisPlatforms.unbind();
    }

    @Test
    public void fencesJoinFencesAndWholeBlocksButNotWalls() {
        build(0, 0, 0, "minecraft:oak_fence");
        build(1, 0, 0, "minecraft:oak_fence");
        build(-1, 0, 0, "minecraft:stone_block");
        build(0, 0, 1, "minecraft:stone_brick_wall");
        finish("[]");

        assertProperties(0, 0, 0, "east", "true", "west", "true", "south", "false", "north", "false");
        assertProperties(1, 0, 0, "west", "true", "east", "false");
    }

    @Test
    public void nothingJoinsMelonsAndPumpkins() {
        build(0, 0, 0, "minecraft:oak_fence");
        build(1, 0, 0, "minecraft:melon");
        build(-1, 0, 0, "minecraft:carved_pumpkin");
        finish("[]");

        assertProperties(0, 0, 0, "east", "false", "west", "false");
    }

    @Test
    public void wallsGrowTallUnderWallsAndKeepAPostOnlyWhereTheyEndOrTurn() {
        for (int x = 0; x < 3; x++) {
            build(x, 0, 0, "minecraft:stone_brick_wall");
        }
        build(1, 1, 0, "minecraft:stone_block");
        finish("[]");

        assertProperties(0, 0, 0, "up", "true", "east", "low", "west", "none");
        assertProperties(1, 0, 0, "up", "false", "east", "tall", "west", "tall", "north", "none");
    }

    @Test
    public void aWallUnderASlabKeepsItsPost() {
        for (int x = 0; x < 3; x++) {
            build(x, 0, 0, "minecraft:stone_brick_wall");
        }
        finish("[]");
        assertProperties(1, 0, 0, "up", "false", "east", "low", "west", "low");

        build(1, 1, 0, "minecraft:oak_fence");
        finish("[]");
        assertProperties(1, 0, 0, "up", "true");
    }

    @Test
    public void panesJoinWallsAndTheBlocksBesideThem() {
        build(0, 0, 0, "minecraft:glass_pane");
        build(1, 0, 0, "minecraft:stone_brick_wall");
        build(-1, 0, 0, "minecraft:stone_block");
        finish("[]");

        assertProperties(0, 0, 0, "east", "true", "west", "true", "north", "false", "south", "false");
        assertProperties(1, 0, 0, "west", "low");
    }

    @Test
    public void stairsTurnTheCornersOfARoof() {
        stairs(0, 0, BlockFace.NORTH);
        stairs(1, 0, BlockFace.NORTH);
        stairs(2, 0, BlockFace.WEST);
        stairs(2, -1, BlockFace.WEST);
        finish("[]");

        assertProperties(0, 0, 0, "shape", "straight");
        assertProperties(2, 0, 0, "shape", "outer_right");
        assertProperties(2, 0, -1, "shape", "straight");
    }

    @Test
    public void smoothMaterialsHaveTheirStepsRounded() {
        for (int x = 0; x < 3; x++) {
            for (int z = 0; z < 3; z++) {
                grow(x, 0, z, "minecraft:stone_block");
            }
        }
        grow(1, 1, 1, "minecraft:stone_block");
        finish("[{\"role\":\"main\",\"smooth\":true}]");

        assertEquals("minecraft:stone_slab", name(1, 1, 1));
        assertEquals("minecraft:stone_stairs", name(1, 0, 2));
        assertProperties(1, 0, 2, "facing", "north", "half", "bottom", "shape", "straight");
        assertProperties(0, 0, 2, "facing", "north", "shape", "outer_right");
        assertEquals("minecraft:stone_block", name(1, 0, 1));
    }

    @Test
    public void blocksThatWereNotBuiltStayAsPainted() {
        grow(0, 0, 0, "minecraft:oak_fence");
        grow(1, 0, 0, "minecraft:oak_fence");
        Map<Long, NativeBlockState> before = Map.copyOf(painted);
        finish("[{\"role\":\"main\"}]");

        assertEquals(before, painted);
    }

    private void stairs(int x, int z, BlockFace facing) {
        build(x, 0, z, "minecraft:oak_stairs[facing=" + facing.key() + "]");
    }

    private void build(int x, int y, int z, String block) {
        grow(x, y, z, block);
        canvas.build(PartCanvas.key(x, y, z), BuildBlock.of("main", BlockShape.of(BlockForm.FULL)));
    }

    private void grow(int x, int y, int z, String block) {
        canvas.place(x, y, z, PartMode.ADD, CELL);
        painted.put(PartCanvas.key(x, y, z), IrisPlatforms.get().registries().blockOrNull(block));
    }

    private void finish(String materials) {
        DetailPass.apply(canvas, painted, List.of(new Gson().fromJson(materials, ProceduralMaterial[].class)), blocks);
    }

    private String name(int x, int y, int z) {
        return painted.get(PartCanvas.key(x, y, z)).materialKey();
    }

    private void assertProperties(int x, int y, int z, String... expected) {
        NativeBlockState state = painted.get(PartCanvas.key(x, y, z));
        for (int index = 0; index < expected.length; index += 2) {
            assertEquals(state.key() + " " + expected[index], expected[index + 1], ProceduralBlocks.propertyValue(state, expected[index]));
        }
    }
}
