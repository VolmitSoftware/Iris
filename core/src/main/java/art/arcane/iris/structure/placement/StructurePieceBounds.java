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

package art.arcane.iris.structure.placement;

import art.arcane.volmlib.util.collection.KList;

/** The inclusive block box around every piece of an assembled structure. */
record StructurePieceBounds(int minX, int minY, int minZ, int maxX, int maxY, int maxZ) {

    /** The box around the pieces, or null when there are none. */
    static StructurePieceBounds of(KList<PlacedStructurePiece> pieces) {
        if (pieces == null || pieces.isEmpty()) {
            return null;
        }
        int minX = Integer.MAX_VALUE;
        int minY = Integer.MAX_VALUE;
        int minZ = Integer.MAX_VALUE;
        int maxX = Integer.MIN_VALUE;
        int maxY = Integer.MIN_VALUE;
        int maxZ = Integer.MIN_VALUE;
        for (PlacedStructurePiece piece : pieces) {
            minX = Math.min(minX, piece.getMinX());
            minY = Math.min(minY, piece.getMinY());
            minZ = Math.min(minZ, piece.getMinZ());
            maxX = Math.max(maxX, piece.getMaxX());
            maxY = Math.max(maxY, piece.getMaxY());
            maxZ = Math.max(maxZ, piece.getMaxZ());
        }
        return new StructurePieceBounds(minX, minY, minZ, maxX, maxY, maxZ);
    }

    boolean fitsVertically(int worldMin, int worldMax) {
        return minY >= worldMin && maxY <= worldMax;
    }

    boolean fitsHorizontally(int originX, int originZ, int radius) {
        return minX >= originX - radius && maxX <= originX + radius
                && minZ >= originZ - radius && maxZ <= originZ + radius;
    }
}
