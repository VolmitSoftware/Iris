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

package art.arcane.iris.generation.procedural.built;

import art.arcane.iris.generation.procedural.BlockFace;

/**
 * A small turret with a pointed cap of its own that stands on the brim of a round roof.
 *
 * @param firstY where its stem starts
 * @param height how many blocks of its stem are under the cap
 * @param stout  whether its stem is three blocks wide without the corners, instead of one
 */
record BrimTurret(int x, int firstY, int z, int height, boolean stout) {
    private static final BlockFace[] SIDES = {BlockFace.NORTH, BlockFace.EAST, BlockFace.SOUTH, BlockFace.WEST};

    /** Whether all of it is inside the area with nothing in its way. */
    boolean fits(BuildBox area, RoofDrawing.Taken taken) {
        int reach = stout ? 2 : 1;
        boolean fits = area.contains(x - reach, area.minY(), z - reach) && area.contains(x + reach, area.minY(), z + reach);
        for (int besideX = x - reach; besideX <= x + reach; besideX++) {
            for (int besideZ = z - reach; besideZ <= z + reach; besideZ++) {
                for (int y = firstY; y <= top(); y++) {
                    fits &= !taken.at(besideX, y, besideZ);
                }
            }
        }
        return fits;
    }

    /** @return the height of its highest block */
    int draw(Mason mason, boolean hasPost) {
        int cap = firstY + height;
        for (int y = firstY; y < cap; y++) {
            mason.full(x, y, z, BuildRole.UPPER);
            for (BlockFace side : SIDES) {
                if (stout) {
                    mason.full(x + side.stepX(), y, z + side.stepZ(), BuildRole.UPPER);
                }
            }
        }
        for (int y = cap; y < top(); y++) {
            mason.full(x, y, z, BuildRole.ROOF);
        }
        if (stout) {
            drawWideCap(mason, cap);
        } else {
            drawEaves(mason, cap);
        }
        mason.put(x, top(), z, BuildRole.ROOF, BlockShape.of(BlockForm.WALL));
        if (hasPost) {
            mason.put(x, top() + 1, z, BuildRole.FINIAL, BlockShape.facing(BlockForm.WALL, BlockFace.UP));
        }
        return hasPost ? top() + 1 : top();
    }

    private int top() {
        return firstY + height + (stout ? 5 : 2);
    }

    private void drawWideCap(Mason mason, int cap) {
        for (int acrossX = -2; acrossX <= 2; acrossX++) {
            for (int acrossZ = -2; acrossZ <= 2; acrossZ++) {
                int away = Math.abs(acrossX) + Math.abs(acrossZ);
                boolean isInner = Math.max(Math.abs(acrossX), Math.abs(acrossZ)) < 2;
                if (isInner && away > 0) {
                    mason.full(x + acrossX, cap, z + acrossZ, BuildRole.ROOF);
                    if (away == 1) {
                        mason.full(x + acrossX, cap + 1, z + acrossZ, BuildRole.ROOF);
                    } else {
                        mason.slab(x + acrossX, cap + 1, z + acrossZ, BuildRole.ROOF);
                    }
                } else if (away == 2 || away == 3) {
                    mason.slab(x + acrossX, cap, z + acrossZ, BuildRole.ROOF);
                }
            }
        }
        drawEaves(mason, cap + 2);
    }

    /** Stairs around its middle that lead up to it. */
    private void drawEaves(Mason mason, int y) {
        for (BlockFace side : SIDES) {
            mason.stairs(x + side.stepX(), y, z + side.stepZ(), BuildRole.ROOF, side.opposite());
        }
    }
}
