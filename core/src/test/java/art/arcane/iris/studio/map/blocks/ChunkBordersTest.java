/*
 * Iris is a World Generator for Minecraft Bukkit Servers
 * Copyright (c) 2022 Arcane Arts (Volmit Software)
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
package art.arcane.iris.studio.map.blocks;

import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import art.arcane.volmlib.util.hunk.Hunk;
import it.unimi.dsi.fastutil.ints.Int2ByteMap;
import it.unimi.dsi.fastutil.ints.IntSet;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.function.UnaryOperator;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

public class ChunkBordersTest {
    private static final int HEIGHT = 12;
    private static final int GROUND_Y = 5;
    private static final int NO_FLUID = -1;
    private static final NativeBlockState STONE = block("minecraft:stone", false);
    private static final NativeBlockState WATER = block("minecraft:water", true);

    @Test
    public void groundBesideAHoleDugAcrossTheChunksEdgeShowsItsSideIntoTheHole() {
        Hunk<NativeBlockState> dug = groundUpTo(GROUND_Y);
        dug.set(0, GROUND_Y, 7, null);
        dug.set(0, GROUND_Y - 1, 7, null);

        List<String> faces = facesOf(groundUpTo(GROUND_Y), dug, ChunkBorders.EAST);

        assertEquals(List.of("15,4,7 minecraft:stone", "15,5,7 minecraft:stone"), faces);
    }

    @Test
    public void groundBesideGroundOfTheSameHeightShowsNoSide() {
        assertTrue(facesOf(groundUpTo(GROUND_Y), groundUpTo(GROUND_Y), ChunkBorders.EAST).isEmpty());
    }

    @Test
    public void waterShowsItsSideAgainstAHoleAcrossTheEdgeButNotAgainstWater() {
        Hunk<NativeBlockState> pond = groundUpTo(GROUND_Y);
        pond.set(15, GROUND_Y, 7, WATER);
        Hunk<NativeBlockState> pondBeside = groundUpTo(GROUND_Y);
        pondBeside.set(0, GROUND_Y, 7, WATER);
        Hunk<NativeBlockState> holeBeside = groundUpTo(GROUND_Y);
        holeBeside.set(0, GROUND_Y, 7, null);

        assertTrue(facesOf(pond, pondBeside, ChunkBorders.EAST).isEmpty());
        assertEquals(List.of("15,5,7 minecraft:water"), facesOf(pond, holeBeside, ChunkBorders.EAST));
    }

    @Test
    public void eachSideMeetsTheOppositeSideOfTheChunkBesideIt() {
        Hunk<NativeBlockState> dug = groundUpTo(GROUND_Y);
        dug.set(3, GROUND_Y, 15, null);

        List<String> faces = facesOf(groundUpTo(GROUND_Y), dug, ChunkBorders.NORTH);

        assertEquals(List.of("3,5,0 minecraft:stone"), faces);
    }

    @Test
    public void aHollowUnderAnOverhangOpenOnlyAcrossTheEdgeIsReachedThroughTheChunkBesideIt() {
        int top = 7;
        Hunk<NativeBlockState> overhang = groundUpTo(top);
        for (int x = 0; x <= 1; x++) {
            overhang.set(x, 4, 7, null);
            overhang.set(x, 5, 7, null);
        }
        Hunk<NativeBlockState> shaft = groundUpTo(top);
        for (int y = 4; y <= top; y++) {
            shaft.set(15, y, 7, null);
        }
        ChunkBorders shaftBorders = VisibleBlocks.of(shaft, (x, z) -> top, NO_FLUID, UnaryOperator.identity()).borders();
        VisibleBlocks closed = VisibleBlocks.of(overhang, (x, z) -> top, NO_FLUID, UnaryOperator.identity());

        Int2ByteMap reached = closed.borders().reachedFrom(shaftBorders, ChunkBorders.WEST);
        VisibleBlocks opened = VisibleBlocks.of(ChunkCells.of(overhang, (x, z) -> top, NO_FLUID, UnaryOperator.identity(), reached), reached);

        assertEquals(IntSet.of(VisibleBlocks.positionOf(0, 4, 7), VisibleBlocks.positionOf(0, 5, 7)), reached.keySet());
        assertFalse(shows(closed, VisibleBlocks.positionOf(2, 4, 7)));
        assertTrue(shows(opened, VisibleBlocks.positionOf(2, 4, 7)));
        assertTrue(shows(opened, VisibleBlocks.positionOf(1, 3, 7)));
        assertTrue(opened.borders().reachedFrom(shaftBorders, ChunkBorders.WEST).isEmpty());
    }

    private static boolean shows(VisibleBlocks visible, int position) {
        for (int at = 0; at < visible.count(); at++) {
            if (visible.positions()[at] == position && visible.faces()[at] != 0) {
                return true;
            }
        }
        return false;
    }

    // The faces the first chunk shows on its side against the second, which lies on that side; the terrain's height
    // beside each is the ground's, which knows nothing dug.
    private static List<String> facesOf(Hunk<NativeBlockState> chunk, Hunk<NativeBlockState> beside, int side) {
        ChunkBorders borders = VisibleBlocks.of(chunk, (x, z) -> GROUND_Y, NO_FLUID, UnaryOperator.identity()).borders();
        ChunkBorders besideBorders = VisibleBlocks.of(beside, (x, z) -> GROUND_Y, NO_FLUID, UnaryOperator.identity()).borders();
        List<String> faces = new ArrayList<>();
        borders.facesAgainst(besideBorders, side, (x, y, z, block, faceSide, light) -> {
            assertEquals(side, faceSide);
            faces.add(x + "," + y + "," + z + " " + block);
        });
        return faces;
    }

    private static Hunk<NativeBlockState> groundUpTo(int topY) {
        Hunk<NativeBlockState> chunk = Hunk.newArrayHunk(16, HEIGHT, 16);
        for (int y = 0; y <= topY; y++) {
            for (int z = 0; z < 16; z++) {
                for (int x = 0; x < 16; x++) {
                    chunk.set(x, y, z, STONE);
                }
            }
        }
        return chunk;
    }

    private static NativeBlockState block(String key, boolean fluid) {
        NativeBlockState block = mock(NativeBlockState.class);
        when(block.key()).thenReturn(key);
        when(block.isOccluding()).thenReturn(!fluid);
        when(block.isSolid()).thenReturn(!fluid);
        when(block.isFluid()).thenReturn(fluid);
        return block;
    }
}