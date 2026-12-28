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

import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import it.unimi.dsi.fastutil.longs.LongCollection;
import org.jetbrains.annotations.Nullable;

/** Land whose gorges, deep hollows and ground outside the heights of the placement count as land a town does not belong on. Not safe to share between threads. */
final class OpenLand implements LayoutTerrain {
    /** Blocks between two columns that are looked at. */
    private static final int CELL = 8;
    /** How far away the higher ground on both sides of a gorge may lie, in cells. */
    private static final int REACH = 5;
    /** How far below it the gorge lies at least, in blocks and for every block between them. */
    private static final int DEPTH = 12;
    private static final double STEEP = 0.8D;
    /** How many cells beyond the reach are remembered as well. */
    private static final int MARGIN = 4;
    private static final byte NO = 1;
    private static final byte YES = 2;
    private static final int[][] ACROSS = {{1, 0}, {0, 1}, {1, 1}, {1, -1}};

    private final LayoutTerrain land;
    private final LayoutBounds reach;
    private final int west;
    private final int north;
    private final int width;
    private final int depth;
    /** Whether every cell lies in a gorge, and whether it lies in one or right beside one; 0 until somebody asks. */
    private final byte[] sunken;
    private final byte[] rims;

    /** @param reach the columns that may be looked at */
    OpenLand(LayoutTerrain land, LayoutBounds reach) {
        this.land = land;
        this.reach = reach;
        this.west = Math.floorDiv(reach.minX(), CELL) - MARGIN;
        this.north = Math.floorDiv(reach.minZ(), CELL) - MARGIN;
        this.width = Math.floorDiv(reach.maxX(), CELL) + MARGIN - west + 1;
        this.depth = Math.floorDiv(reach.maxZ(), CELL) + MARGIN - north + 1;
        this.sunken = new byte[width * depth];
        this.rims = new byte[width * depth];
    }

    @Override
    public boolean suits(int x, int z) {
        return land.suits(x, z) && !isRim(Math.floorDiv(x, CELL), Math.floorDiv(z, CELL));
    }

    @Override
    public LayoutRefusal objection(LayoutBounds columns) {
        return !land.suits(columns) ? land.objection(columns)
                : land.allows(land.ground(columns.minX(), columns.minZ())) ? LayoutRefusal.TOO_STEEP : LayoutRefusal.OUTSIDE_WORLD;
    }

    private interface Cell {
        boolean is(int cellX, int cellZ);
    }

    private boolean remembered(byte[] known, int cellX, int cellZ, Cell question) {
        if (cellX < west || cellZ < north || cellX >= west + width || cellZ >= north + depth) {
            return question.is(cellX, cellZ);
        }
        int index = (cellX - west) * depth + cellZ - north;
        if (known[index] == 0) {
            known[index] = question.is(cellX, cellZ) ? YES : NO;
        }
        return known[index] == YES;
    }

    /** Whether a cell lies in a gorge or right beside one. */
    private boolean isRim(int cellX, int cellZ) {
        return remembered(rims, cellX, cellZ, this::isBesideSunken);
    }

    private boolean isBesideSunken(int cellX, int cellZ) {
        for (int aside = -1; aside <= 1; aside++) {
            for (int along = -1; along <= 1; along++) {
                if (remembered(sunken, cellX + aside, cellZ + along, this::isSunken)) {
                    return true;
                }
            }
        }
        return false;
    }

    private boolean isSunken(int cellX, int cellZ) {
        if (isOutside(cellX * CELL + CELL / 2, cellZ * CELL + CELL / 2)) {
            return true;
        }
        int ground = height(cellX, cellZ);
        for (int[] across : ACROSS) {
            if (rises(cellX, cellZ, across[0], across[1], ground) && rises(cellX, cellZ, -across[0], -across[1], ground)) {
                return true;
            }
        }
        return false;
    }

    /** Whether the dry ground at the column lies outside the heights of the placement. */
    private boolean isOutside(int x, int z) {
        return reach.contains(x, z) && !land.isWater(x, z) && !land.allows(land.ground(x, z));
    }

    private boolean rises(int cellX, int cellZ, int stepX, int stepZ, int ground) {
        double length = CELL * Distance.of(stepX, stepZ);
        for (int step = 1; step <= REACH; step++) {
            if (height(cellX + step * stepX, cellZ + step * stepZ) - ground >= Math.max(DEPTH, STEEP * step * length)) {
                return true;
            }
        }
        return false;
    }

    /** The ground or the water in the middle of a cell; lower than any out of reach. */
    private int height(int cellX, int cellZ) {
        int x = cellX * CELL + CELL / 2;
        int z = cellZ * CELL + CELL / 2;
        return reach.contains(x, z) ? Math.max(land.ground(x, z), land.waterSurface(x, z)) : Integer.MIN_VALUE / 2;
    }

    @Override
    public int ground(int x, int z) {
        return land.ground(x, z);
    }

    @Override
    public int waterSurface(int x, int z) {
        return land.waterSurface(x, z);
    }

    @Override
    public int minY() {
        return land.minY();
    }

    @Override
    public int maxY() {
        return land.maxY();
    }

    @Override
    public int lavaSurface() {
        return land.lavaSurface();
    }

    @Override
    public int hole(int x, int y, int z) {
        return land.hole(x, y, z);
    }

    @Override
    public boolean isMouth(int x, int z) {
        return land.isMouth(x, z);
    }

    @Override
    public @Nullable NativeBlockState carved(int x, int y, int z) {
        return land.carved(x, y, z);
    }

    @Override
    public void expectCaves(LongCollection columns) {
        land.expectCaves(columns);
    }

    @Override
    public boolean isTaken(LayoutBounds columns, int minY, int maxY) {
        return land.isTaken(columns, minY, maxY);
    }
}
