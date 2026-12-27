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

import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.generation.subterrain.SubterrainCell;
import art.arcane.iris.generation.terrain.IrisDimension;
import art.arcane.volmlib.util.math.RNG;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.withSettings;

public class EngineLayoutTerrainTest {
    private static final int MIN_HEIGHT = -64;
    private static final int STEP = 3;
    private static final SubterrainCell ROOM = new SubterrainCell(SubterrainCell.Kind.AIR, "", null);

    @Test
    public void everyColumnIsSampledOnceAndKeepsItsHeights() {
        Engine engine = engine();
        IrisDimension dimension = mock(IrisDimension.class, withSettings().stubOnly());
        when(dimension.getFluidHeight()).thenReturn(127);
        when(engine.getDimension()).thenReturn(dimension);
        LongOpenHashSet sampled = new LongOpenHashSet();
        when(engine.getHeight(anyInt(), anyInt(), anyBoolean())).thenAnswer(call -> {
            assertTrue("sampled twice", sampled.add(GroundWorks.key(call.getArgument(0), call.getArgument(1))));
            return height(call.getArgument(0), call.getArgument(1));
        });
        RNG rng = new RNG(11);
        LayoutTerrain terrain = new EngineLayoutTerrain(engine);

        for (int question = 0; question < 20_000; question++) {
            int x = rng.nextInt(120) - 60;
            int z = rng.nextInt(120) - 60;
            assertEquals(height(x, z) + MIN_HEIGHT, terrain.ground(x, z));
            assertEquals(height(x, z) < 127 ? 127 + MIN_HEIGHT : LayoutTerrain.DRY, terrain.waterSurface(x, z));
        }
    }

    private static int height(int x, int z) {
        return 120 + Math.floorMod(31 * x + 17 * z, 23);
    }

    /** Rooms are told chunk by chunk, and a box is taken exactly where one of the blocks it looks at lies in one. */
    @Test
    public void aBoxIsTakenWhereOneOfItsBlocksLiesInARoom() {
        RNG rng = new RNG(5);
        LayoutTerrain terrain = new EngineLayoutTerrain(engine());
        int taken = 0;
        for (int box = 0; box < 2_000; box++) {
            int x = rng.nextInt(200) - 100;
            int z = rng.nextInt(200) - 100;
            int y = rng.nextInt(80) - 50;
            LayoutBounds columns = new LayoutBounds(x, z, x + rng.nextInt(20), z + rng.nextInt(20));
            int maxY = y + rng.nextInt(12);

            boolean expected = false;
            for (int atX = columns.minX(); atX < columns.maxX() + STEP; atX += STEP) {
                for (int atZ = columns.minZ(); atZ < columns.maxZ() + STEP; atZ += STEP) {
                    for (int atY = y; atY < maxY + STEP; atY += STEP) {
                        expected |= isRoom(Math.min(atX, columns.maxX()), Math.min(atY, maxY), Math.min(atZ, columns.maxZ()));
                    }
                }
            }
            assertEquals(columns + " " + y + ".." + maxY, expected, terrain.isTaken(columns, y, maxY));
            taken += expected ? 1 : 0;
        }
        assertTrue("taken " + taken, taken > 100 && taken < 1_900);
    }

    private static boolean isRoom(int x, int y, int z) {
        return hasRoom(x >> 4, z >> 4) && Math.abs((x & 15) - 8) < 5 && Math.abs((z & 15) - 8) < 6 && y > -30 && y < -10;
    }

    private static boolean hasRoom(int chunkX, int chunkZ) {
        return Math.floorMod(chunkX * 5 + chunkZ * 3, 4) == 0;
    }

    private static Engine engine() {
        Engine engine = mock(Engine.class, withSettings().stubOnly());
        when(engine.getMinHeight()).thenReturn(MIN_HEIGHT);
        when(engine.subterrainAbsentInChunk(anyInt(), anyInt())).thenAnswer(call -> !hasRoom(call.getArgument(0), call.getArgument(1)));
        when(engine.getSubterrainCell(anyInt(), anyInt(), anyInt())).thenAnswer(call ->
                isRoom(call.getArgument(0), call.<Integer>getArgument(1) + MIN_HEIGHT, call.getArgument(2)) ? ROOM : SubterrainCell.OUTSIDE);
        return engine;
    }
}
