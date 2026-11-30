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

import java.util.List;

/**
 * The top of each cell's column of a map tile, row by row over the tile's grid of {@code (size + 2)²} cells.
 *
 * @param names        the block keys the grids index
 * @param ground       each cell's ground block, the terrain's top, or {@link #NO_BLOCK} where the column holds none
 * @param cover        the block standing on each cell's ground, such as grass, or {@link #NO_BLOCK}
 * @param raisedCounts how many solid blocks stand above each cell's ground, such as a tree's wood and leaves
 * @param raisedY      the height of each raised block, cell after cell and each cell's highest first
 * @param raised       each raised block, in the order of {@code raisedY}
 * @param voxels       the blocks seen in the tile's own pixels, a block a pixel, or null for a tile at another scale
 * @param runs         the runs of solid blocks of the area each cell stands for, in a coarser tile; else null
 */
public record TileBlocks(List<String> names, short[] ground, short[] cover, short[] raisedCounts, short[] raisedY, short[] raised,
                         Voxels voxels, Runs runs) {
    public static final short NO_BLOCK = -1;

    /**
     * The ground of a coarser tile in 3D: for each cell, the runs of solid blocks of the area it stands for, highest
     * first, the last being the ground, which reaches down out of sight.
     *
     * @param counts      how many runs each cell has
     * @param bottoms     the lowest height of each run, cell after cell
     * @param tops        the highest height of each run
     * @param blocks      the index in the tile's block names of the block most of each run's top shows
     * @param covers      the index of the plant most often standing on each run's top, or {@link #NO_BLOCK}
     * @param coverShares how much of each run's top plants stand on, 0 to 255 for all of it
     * @param lights      the sky's light on each run's top, in sixteenths of a level, 0 to 240
     * @param occlusions  how many opaque cells stand around each corner of each run's top, in sixty-fourths, 0 to 192
     */
    public record Runs(short[] counts, short[] bottoms, short[] tops, short[] blocks, short[] covers, byte[] coverShares, byte[] lights,
                       byte[] occlusions) {
        public int count() {
            return tops.length;
        }
    }

    /**
     * The blocks that can be seen from the open air in a tile a block a pixel, with the sides of each that face it.
     *
     * @param x      each block's pixel from the tile's west edge
     * @param z      each block's pixel from the tile's north edge
     * @param y      each block's height above the dimension's bottom
     * @param blocks the index of each block in the tile's block names
     * @param faces  the sides of each block that face the open air, a bit each: down, up, north, south, west, east
     * @param lights the sky's light each block shows on faces that stand inside it, such as a plant's, 0 to 15
     * @param shades the shade of each face {@code faces} names, block after block and side after side: the light of the
     *               cell it faces in the lowest 4 bits, then for each corner, 2 bits each, how many of the 3 cells around
     *               it are opaque
     */
    public record Voxels(byte[] x, byte[] z, short[] y, short[] blocks, byte[] faces, byte[] lights, short[] shades) {
        public int count() {
            return x.length;
        }
    }
}
