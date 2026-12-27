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

import art.arcane.iris.generation.procedural.BlockFace;

/** The heights of a field, which follows the land by at most one block per block, so that it can be walked and worked. */
final class FieldGround {
    private static final BlockFace[] SIDES = {BlockFace.NORTH, BlockFace.EAST, BlockFace.SOUTH, BlockFace.WEST};
    /** How far around a column the land is averaged, in blocks. */
    private static final int SMOOTH = 2;
    private static final int SMOOTH_COLUMNS = (2 * SMOOTH + 1) * (2 * SMOOTH + 1);
    private static final int BUMP_PASSES = 4;

    private final LayoutBounds bounds;
    private final int[] heights;

    private FieldGround(LayoutBounds bounds, int[] heights) {
        this.bounds = bounds;
        this.heights = heights;
    }

    /**
     * The land of a plot, from its height at the way to it.
     *
     * @param cut how far a column may be moved, in blocks
     * @return null where the land is steeper than that allows
     */
    static FieldGround along(TownPlot plot, LayoutTerrain terrain, int cut) {
        return along(plot.bounds(), plot.y(), (x, z) -> Math.abs(x - plot.doorX()) + Math.abs(z - plot.doorZ()) - 1, terrain, cut);
    }

    /** The land behind the house of a plot, from its height along the house. */
    static FieldGround behind(TownPlot plot, LayoutBounds bounds, LayoutTerrain terrain, int cut) {
        LayoutBounds house = plot.bounds();
        return along(bounds, plot.y(), (x, z) -> Math.max(0, Math.max(house.minX() - x, x - house.maxX()))
                + Math.max(0, Math.max(house.minZ() - z, z - house.maxZ())) - 1, terrain, cut);
    }

    private static FieldGround along(LayoutBounds bounds, int y, Distance from, LayoutTerrain terrain, int cut) {
        double[] even = evened(bounds, terrain);
        int[] highest = new int[bounds.width() * bounds.depth()];
        int[] lowest = new int[highest.length];
        for (int index = 0; index < highest.length; index++) {
            highest[index] = (int) Math.round(even[index]);
            lowest[index] = -highest[index];
        }
        spread(highest, bounds.depth());
        spread(lowest, bounds.depth());
        for (int index = 0; index < highest.length; index++) {
            int x = bounds.minX() + index / bounds.depth();
            int z = bounds.minZ() + index % bounds.depth();
            int away = from.to(x, z);
            int height = Math.clamp(Math.floorDiv(highest[index] - lowest[index], 2), y - away, y + away);
            if (Math.abs(height - terrain.ground(x, z)) > cut) {
                return null;
            }
            highest[index] = height;
        }
        FieldGround ground = new FieldGround(bounds, highest);
        ground.removeBumps();
        return ground;
    }

    /** The land with its bumps and dips averaged out. */
    private static double[] evened(LayoutBounds bounds, LayoutTerrain terrain) {
        LayoutBounds wide = bounds.grown(SMOOTH);
        double[] land = new double[wide.width() * wide.depth()];
        for (int index = 0; index < land.length; index++) {
            land[index] = terrain.ground(wide.minX() + index / wide.depth(), wide.minZ() + index % wide.depth());
        }
        double[] even = new double[bounds.width() * bounds.depth()];
        for (int index = 0; index < even.length; index++) {
            int middle = (index / bounds.depth() + SMOOTH) * wide.depth() + index % bounds.depth() + SMOOTH;
            double sum = 0;
            for (int near = 0; near < SMOOTH_COLUMNS; near++) {
                sum += land[middle + (near / (2 * SMOOTH + 1) - SMOOTH) * wide.depth() + near % (2 * SMOOTH + 1) - SMOOTH];
            }
            even[index] = sum / SMOOTH_COLUMNS;
        }
        return even;
    }

    /** Brings every column that stands over or lies under all beside it to the nearest of them. */
    private void removeBumps() {
        boolean moved = true;
        for (int pass = 0; pass < BUMP_PASSES && moved; pass++) {
            moved = false;
            for (int x = bounds.minX(); x <= bounds.maxX(); x++) {
                for (int z = bounds.minZ(); z <= bounds.maxZ(); z++) {
                    int lowest = Integer.MAX_VALUE;
                    int highest = Integer.MIN_VALUE;
                    for (BlockFace side : SIDES) {
                        if (bounds.contains(x + side.stepX(), z + side.stepZ())) {
                            lowest = Math.min(lowest, at(x + side.stepX(), z + side.stepZ()));
                            highest = Math.max(highest, at(x + side.stepX(), z + side.stepZ()));
                        }
                    }
                    int even = highest < lowest ? at(x, z) : Math.clamp(at(x, z), lowest, highest);
                    moved |= even != at(x, z);
                    heights[(x - bounds.minX()) * bounds.depth() + z - bounds.minZ()] = even;
                }
            }
        }
    }

    /** How many columns it is from where a field has a set height. */
    private interface Distance {
        int to(int x, int z);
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

    LayoutBounds bounds() {
        return bounds;
    }

    int at(int x, int z) {
        return heights[(x - bounds.minX()) * bounds.depth() + z - bounds.minZ()];
    }

    /** Whether the column and all around it belong to the field and are of one height, so that water stays where it is. */
    boolean isLevel(int x, int z) {
        for (int beside = 0; beside < 9; beside++) {
            int besideX = x + beside / 3 - 1;
            int besideZ = z + beside % 3 - 1;
            if (!bounds.contains(besideX, besideZ) || at(besideX, besideZ) != at(x, z)) {
                return false;
            }
        }
        return true;
    }
}
