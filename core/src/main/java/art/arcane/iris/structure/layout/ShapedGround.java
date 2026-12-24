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

import art.arcane.volmlib.util.mantle.runtime.Mantle;
import art.arcane.volmlib.util.mantle.runtime.MantleChunk;
import art.arcane.volmlib.util.matter.Matter;

import java.util.Arrays;

/** What structures did to the ground of one chunk, read from its {@link GroundFinish} marks. */
public final class ShapedGround {
    private static final int NATURAL = -1;
    private static final int BARE = -2;
    private static final int KEPT = -3;
    private static final ShapedGround NONE = new ShapedGround(null);

    private final int[] heights;

    private ShapedGround(int[] heights) {
        this.heights = heights;
    }

    public static ShapedGround of(Mantle<Matter> mantle, int chunkX, int chunkZ) {
        MantleChunk<Matter> chunk = mantle.useChunk(chunkX, chunkZ);
        try {
            int[][] heights = new int[1][];
            chunk.iterate(GroundFinish.class, (x, y, z, finish) -> {
                if (finish == null) {
                    return;
                }
                if (heights[0] == null) {
                    heights[0] = new int[256];
                    Arrays.fill(heights[0], NATURAL);
                }
                if (finish != GroundFinish.KEPT) {
                    heights[0][z << 4 | x] = finish == GroundFinish.PLANTED ? y : BARE;
                } else if (heights[0][z << 4 | x] == NATURAL) {
                    heights[0][z << 4 | x] = KEPT;
                }
            });
            return heights[0] == null ? NONE : new ShapedGround(heights[0]);
        } finally {
            chunk.release();
        }
    }

    public boolean isShaped(int localX, int localZ) {
        return heights != null && heights[localZ << 4 | localX] != NATURAL && heights[localZ << 4 | localX] != KEPT;
    }

    /** Whether nothing that hurts may grow on the column. */
    public boolean isKept(int localX, int localZ) {
        return heights != null && (heights[localZ << 4 | localX] == KEPT || heights[localZ << 4 | localX] >= 0);
    }

    /** Whether nothing may grow on the column. */
    public boolean isBare(int localX, int localZ) {
        return heights != null && heights[localZ << 4 | localX] == BARE;
    }

    /** The column's ground, counted from the bottom of the world, where {@code natural} is it unless a structure moved it. */
    public int height(int localX, int localZ, int natural) {
        return heights == null || heights[localZ << 4 | localX] < 0 ? natural : heights[localZ << 4 | localX];
    }
}
