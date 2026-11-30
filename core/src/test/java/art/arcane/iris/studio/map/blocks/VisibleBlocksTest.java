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
import org.junit.Test;

import java.util.HashMap;
import java.util.Map;
import java.util.function.UnaryOperator;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

public class VisibleBlocksTest {
    private static final int HEIGHT = 12;
    private static final int GROUND_Y = 3;
    private static final int NO_FLUID = -1;
    private static final int DOWN = 1;
    private static final int UP = 1 << 1;
    private static final int NORTH = 1 << 2;
    private static final int SOUTH = 1 << 3;
    private static final int WEST = 1 << 4;
    private static final int EAST = 1 << 5;
    private static final NativeBlockState STONE = block("minecraft:stone", true, false);
    private static final NativeBlockState LOG = block("minecraft:oak_log", true, false);
    private static final NativeBlockState LEAVES = block("minecraft:oak_leaves", false, false);
    private static final NativeBlockState WATER = block("minecraft:water", false, true);
    private static final NativeBlockState KELP = block("minecraft:kelp_plant", false, false);

    @Test
    public void flatGroundShowsOnlyTheTopOfItsHighestLayer() {
        Map<Long, Integer> seen = facesByPlace(VisibleBlocks.of(groundUpTo(GROUND_Y), (x, z) -> GROUND_Y, NO_FLUID, UnaryOperator.identity()));

        assertEquals(16 * 16, seen.size());
        assertEquals(UP, (int) seen.get(place(7, GROUND_Y, 7)));
    }

    @Test
    public void aTreeShowsTheSidesOfItsWoodAndEveryLeafFaceThatTouchesTheOpenAir() {
        Hunk<NativeBlockState> chunk = groundUpTo(GROUND_Y);
        chunk.set(5, 4, 5, LOG);
        chunk.set(5, 5, 5, LOG);
        chunk.set(5, 6, 5, LEAVES);
        chunk.set(6, 6, 5, LEAVES);

        Map<Long, Integer> seen = facesByPlace(VisibleBlocks.of(chunk, (x, z) -> GROUND_Y, NO_FLUID, UnaryOperator.identity()));

        assertEquals(NORTH | SOUTH | WEST | EAST, (int) seen.get(place(5, 4, 5)));
        // The leaf on the trunk shows its side on the other leaf, as leaves are seen through.
        assertEquals(UP | NORTH | SOUTH | WEST | EAST, (int) seen.get(place(5, 6, 5)));
        assertEquals(DOWN | UP | NORTH | SOUTH | WEST | EAST, (int) seen.get(place(6, 6, 5)));
        assertFalse(seen.containsKey(place(5, GROUND_Y, 5)));
    }

    @Test
    public void aCaveClosedToTheSkyIsNotSeen() {
        Hunk<NativeBlockState> chunk = groundUpTo(GROUND_Y);
        chunk.set(8, 1, 8, null);

        Map<Long, Integer> seen = facesByPlace(VisibleBlocks.of(chunk, (x, z) -> GROUND_Y, NO_FLUID, UnaryOperator.identity()));

        assertFalse(seen.containsKey(place(8, 0, 8)));
        assertFalse(seen.containsKey(place(8, 2, 8)));
    }

    @Test
    public void groundStandingAboveTheTerrainBesideTheChunkShowsItsSideThere() {
        Hunk<NativeBlockState> chunk = groundUpTo(GROUND_Y);

        Map<Long, Integer> seen = facesByPlace(VisibleBlocks.of(chunk, (x, z) -> x < 0 ? GROUND_Y - 2 : GROUND_Y, NO_FLUID, UnaryOperator.identity()));

        assertEquals(UP | WEST, (int) seen.get(place(0, GROUND_Y, 7)));
        assertEquals(WEST, (int) seen.get(place(0, GROUND_Y - 1, 7)));
        assertFalse(seen.containsKey(place(0, GROUND_Y - 2, 7)));
    }

    @Test
    public void theFloorOfALakeShowsThroughItsWaterWhichShowsOnlyItsSurface() {
        Hunk<NativeBlockState> chunk = groundUpTo(GROUND_Y);
        for (int z = 0; z < 16; z++) {
            for (int x = 0; x < 16; x++) {
                chunk.set(x, GROUND_Y + 1, z, WATER);
            }
        }

        Map<Long, Integer> seen = facesByPlace(VisibleBlocks.of(chunk, (x, z) -> GROUND_Y, GROUND_Y + 1, UnaryOperator.identity()));

        assertEquals(UP, (int) seen.get(place(7, GROUND_Y, 7)));
        assertEquals(UP, (int) seen.get(place(7, GROUND_Y + 1, 7)));
        assertEquals(UP, (int) seen.get(place(0, GROUND_Y + 1, 7)));
    }

    @Test
    public void waterShowsNoSideAgainstAPlantThatGrowsInIt() {
        Hunk<NativeBlockState> chunk = groundUpTo(GROUND_Y);
        for (int z = 0; z < 16; z++) {
            for (int x = 0; x < 16; x++) {
                chunk.set(x, GROUND_Y + 1, z, WATER);
                chunk.set(x, GROUND_Y + 2, z, WATER);
            }
        }
        chunk.set(7, GROUND_Y + 1, 7, KELP);

        Map<Long, Integer> seen = facesByPlace(VisibleBlocks.of(chunk, (x, z) -> GROUND_Y, GROUND_Y + 2, UnaryOperator.identity()));

        assertEquals(0, (int) seen.get(place(6, GROUND_Y + 1, 7)));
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

    private static Map<Long, Integer> facesByPlace(VisibleBlocks visible) {
        Map<Long, Integer> faces = new HashMap<>();
        for (int at = 0; at < visible.count(); at++) {
            int position = visible.positions()[at];
            faces.put(place(position & 15, position >> VisibleBlocks.POSITION_Y_SHIFT, (position >> 4) & 15), visible.faces()[at] & 0xFF);
        }
        return faces;
    }

    private static long place(int x, int y, int z) {
        return ((long) y << 16) | (z << 8) | x;
    }

    private static NativeBlockState block(String key, boolean occluding, boolean fluid) {
        NativeBlockState block = mock(NativeBlockState.class);
        when(block.key()).thenReturn(key);
        when(block.isOccluding()).thenReturn(occluding);
        when(block.isSolid()).thenReturn(!fluid);
        when(block.isFluid()).thenReturn(fluid);
        return block;
    }
}