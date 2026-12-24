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

import java.util.ArrayList;
import java.util.List;

/**
 * The walls a stretch of roof stands on, corners included.
 *
 * @param firstY        the height of the first roof block on top of the walls
 * @param ridgeEastWest whether the ridge runs from side to side
 * @param openNorth     whether the north end runs into another roof or wall, so it has no edge there
 * @param leansTo       the side a shed roof climbs toward when a wall stands there; null when it is free on every side
 */
record RoofWing(int minX, int minZ, int maxX, int maxZ, int firstY, boolean ridgeEastWest, PlanShape shape, boolean openNorth, boolean openSouth,
                BlockFace leansTo) {
    static RoofWing square(int minX, int minZ, int maxX, int maxZ, int firstY, boolean ridgeEastWest, boolean openNorth, boolean openSouth) {
        return new RoofWing(minX, minZ, maxX, maxZ, firstY, ridgeEastWest, PlanShape.SQUARE, openNorth, openSouth, null);
    }

    /** The wing cut into pieces along its length that are about as long as they are wide. */
    List<RoofWing> squares() {
        int width = maxX - minX + 1;
        int depth = maxZ - minZ + 1;
        int count = Math.max(1, Math.round(Math.max(width, depth) / (float) Math.min(width, depth)));
        List<RoofWing> squares = new ArrayList<>();
        for (int index = 0; index < count; index++) {
            int from = index * Math.max(width, depth) / count;
            int to = (index + 1) * Math.max(width, depth) / count - 1;
            squares.add(width >= depth ? new RoofWing(minX + from, minZ, minX + to, maxZ, firstY, ridgeEastWest, shape, false, false, leansTo)
                    : new RoofWing(minX, minZ + from, maxX, minZ + to, firstY, ridgeEastWest, shape, false, false, leansTo));
        }
        return squares;
    }

    boolean covers(int x, int z) {
        return x >= minX && x <= maxX && z >= minZ && z <= maxZ && (shape == PlanShape.SQUARE || inward(x, z, 0) >= 0);
    }

    /** How far inward of the roof's edge a column is when the roof reaches past the walls. */
    double inward(int x, int z, int reach) {
        return shape.inward(x - (minX + maxX) / 2D, z - (minZ + maxZ) / 2D, (maxX - minX + 1) / 2D + reach);
    }
}
