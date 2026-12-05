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

package art.arcane.iris.generation.chunk;

import art.arcane.volmlib.nativelib.terrain.NativeBiome;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import art.arcane.volmlib.util.hunk.Hunk;

/**
 * One chunk's block and biome buffer, written by the studio generators and read back by the platform that hands it
 * to the server.
 */
public interface TerrainChunk {
    NativeBiome getBiome(int x, int y, int z);

    void setBiome(int x, int y, int z, NativeBiome biome);

    int getMinHeight();

    int getMaxHeight();

    void setBlock(int x, int y, int z, NativeBlockState blockData);

    void setRegion(int minimumX, int minimumY, int minimumZ, int maximumX, int maximumY, int maximumZ, NativeBlockState blockData);

    NativeBlockState getBlockData(int x, int y, int z);

    /**
     * The blocks as a hunk the engine generates into, indexed from the bottom of the chunk.
     */
    Hunk<NativeBlockState> blockHunk();

    /**
     * Sets the biome of the whole column, bottom to top.
     */
    default void fillBiomeColumn(int x, int z, NativeBiome biome) {
        for (int y = getMinHeight(); y < getMaxHeight(); y++) {
            setBiome(x, y, z, biome);
        }
    }
}
