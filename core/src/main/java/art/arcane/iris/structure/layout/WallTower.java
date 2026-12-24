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

/**
 * One tower of a wall.
 *
 * @param x      its middle, on the line of the wall or beside a gate
 * @param radius from its middle to its outermost blocks, without the middle
 * @param rise   how much higher than the walk its top is meant to be
 * @param inward the side of it that faces into the site
 */
record WallTower(int x, int z, int radius, int rise, boolean round, BlockFace inward) {
    private static final double ROUNDING = 0.35D;

    boolean contains(int columnX, int columnZ) {
        int awayX = columnX - x;
        int awayZ = columnZ - z;
        return round ? awayX * awayX + awayZ * awayZ <= (radius + ROUNDING) * (radius + ROUNDING) : Math.max(Math.abs(awayX), Math.abs(awayZ)) <= radius;
    }

    /** Whether the column is one of its outermost. */
    boolean isRing(int columnX, int columnZ) {
        return contains(columnX, columnZ) && (!contains(columnX + 1, columnZ) || !contains(columnX - 1, columnZ)
                || !contains(columnX, columnZ + 1) || !contains(columnX, columnZ - 1));
    }

    /** Whether the column lies right against it from outside. */
    boolean isBeside(int columnX, int columnZ) {
        if (!round) {
            return away(columnX, columnZ) == radius + 1;
        }
        return !contains(columnX, columnZ) && (contains(columnX + 1, columnZ) || contains(columnX - 1, columnZ)
                || contains(columnX, columnZ + 1) || contains(columnX, columnZ - 1));
    }

    /** How far the column is from the middle, the way the tower is round or square. */
    double away(int columnX, int columnZ) {
        return round ? Math.hypot(columnX - x, columnZ - z) : Math.max(Math.abs(columnX - x), Math.abs(columnZ - z));
    }

    /** The side of the middle the column is on. */
    BlockFace side(int columnX, int columnZ) {
        int awayX = columnX - x;
        int awayZ = columnZ - z;
        return Math.abs(awayX) > Math.abs(awayZ) ? awayX > 0 ? BlockFace.EAST : BlockFace.WEST : awayZ > 0 ? BlockFace.SOUTH : BlockFace.NORTH;
    }

    LayoutBounds plot() {
        return new LayoutBounds(x - radius, z - radius, x + radius, z + radius);
    }
}
