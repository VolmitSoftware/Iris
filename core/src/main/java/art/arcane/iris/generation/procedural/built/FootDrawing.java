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

/** Spreads the walls out where they meet the ground, hollow like the roots of a tree. */
final class FootDrawing {
    /** How hollow the foot is; 1 is a straight slope. */
    private static final double HOLLOW = 2;
    private static final double LEAST_STAIR = 0.3;
    private static final double LEAST_SLAB = 0.1;

    private final Mason mason;
    private final CurvedWalls.Free free;

    FootDrawing(Mason mason, CurvedWalls.Free free) {
        this.mason = mason;
        this.free = free;
    }

    /**
     * @param walls  the outline of the walls on the ground
     * @param blocks how far the foot reaches out
     */
    void draw(FloorGrid walls, int blocks) {
        walls.each((x, z, value) -> {
            double away = value == StoreyPlan.OPEN_AIR ? distance(walls, x, z, blocks) : blocks + 1;
            if (away < blocks + 1) {
                drawColumn(x, z, (blocks + 1) * Math.pow(1 - away / (blocks + 1), HOLLOW), CurvedWalls.toward(walls, x, z));
            }
        });
    }

    private static double distance(FloorGrid walls, int x, int z, int most) {
        double least = Double.MAX_VALUE;
        for (int stepX = -most; stepX <= most; stepX++) {
            for (int stepZ = -most; stepZ <= most; stepZ++) {
                if (walls.get(x + stepX, z + stepZ) != StoreyPlan.OPEN_AIR) {
                    least = Math.min(least, Math.hypot(stepX, stepZ));
                }
            }
        }
        return least;
    }

    private void drawColumn(int x, int z, double height, BlockFace wall) {
        int y = 0;
        while (y < Math.floor(height) && free.at(x, y, z)) {
            mason.full(x, y, z, BuildRole.FOUNDATION);
            y++;
        }
        double left = height - y;
        if (left >= LEAST_STAIR && free.at(x, y, z)) {
            mason.rounding(x, y, z, BuildRole.FOUNDATION, wall, false);
        } else if (left >= LEAST_SLAB && free.at(x, y, z)) {
            mason.slab(x, y, z, BuildRole.FOUNDATION);
        }
        if (mason.has(x, 0, z)) {
            mason.full(x, -1, z, BuildRole.FOUNDATION);
        }
    }
}
