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

import java.util.Arrays;

/** The heights of a field: level, or following the land by at most one block per block, so that it can be walked and worked. */
final class FieldGround {
    private final LayoutBounds bounds;
    private final int[] heights;

    private FieldGround(LayoutBounds bounds, int[] heights) {
        this.bounds = bounds;
        this.heights = heights;
    }

    static FieldGround level(LayoutBounds bounds, int y) {
        int[] heights = new int[bounds.width() * bounds.depth()];
        Arrays.fill(heights, y);
        return new FieldGround(bounds, heights);
    }

    /**
     * Follows the land from the height of the plot at the way to it.
     *
     * @param cut how far a column may be moved, in blocks
     * @return null where the land is steeper than that allows
     */
    static FieldGround along(TownPlot plot, LayoutTerrain terrain, int cut) {
        LayoutBounds bounds = plot.bounds();
        int[] land = new int[bounds.width() * bounds.depth()];
        int[] highest = new int[land.length];
        int[] lowest = new int[land.length];
        for (int index = 0; index < land.length; index++) {
            land[index] = terrain.ground(bounds.minX() + index / bounds.depth(), bounds.minZ() + index % bounds.depth());
            highest[index] = land[index];
            lowest[index] = -land[index];
        }
        spread(highest, bounds.depth());
        spread(lowest, bounds.depth());
        for (int index = 0; index < land.length; index++) {
            int away = Math.abs(bounds.minX() + index / bounds.depth() - plot.doorX()) + Math.abs(bounds.minZ() + index % bounds.depth() - plot.doorZ()) - 1;
            int height = Math.clamp(Math.floorDiv(highest[index] - lowest[index], 2), plot.y() - away, plot.y() + away);
            if (Math.abs(height - land[index]) > cut) {
                return null;
            }
            highest[index] = height;
        }
        return new FieldGround(bounds, highest);
    }

    /** Lowers every column until none is more than one over the ones beside it. */
    private static void spread(int[] heights, int depth) {
        for (int index = 0; index < heights.length; index++) {
            if (index >= depth) {
                heights[index] = Math.min(heights[index], heights[index - depth] + 1);
            }
            if (index % depth > 0) {
                heights[index] = Math.min(heights[index], heights[index - 1] + 1);
            }
        }
        for (int index = heights.length - 1; index >= 0; index--) {
            if (index + depth < heights.length) {
                heights[index] = Math.min(heights[index], heights[index + depth] + 1);
            }
            if (index % depth < depth - 1) {
                heights[index] = Math.min(heights[index], heights[index + 1] + 1);
            }
        }
    }

    int at(int x, int z) {
        return heights[(x - bounds.minX()) * bounds.depth() + z - bounds.minZ()];
    }

    /** Whether the column and all around it that belong to the field are of one height, so that water stays where it is. */
    boolean isLevel(int x, int z) {
        for (int beside = 0; beside < 9; beside++) {
            int besideX = x + beside / 3 - 1;
            int besideZ = z + beside % 3 - 1;
            if (bounds.contains(besideX, besideZ) && at(besideX, besideZ) != at(x, z)) {
                return false;
            }
        }
        return true;
    }
}
