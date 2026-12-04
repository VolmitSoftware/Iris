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

import java.util.List;

/** The square around the assembly origin that every piece must stay within, and piece collisions. */
record JigsawAssemblyBounds(int originX, int originZ, int radius) {

    /** Whether the candidate stays within the radius without colliding with an occupied piece. */
    boolean fits(PlacedStructurePiece candidate, List<PlacedStructurePiece> occupied) {
        return withinRadius(candidate) && !collides(occupied, candidate);
    }

    private boolean withinRadius(PlacedStructurePiece piece) {
        return piece.getMinX() >= originX - radius && piece.getMaxX() <= originX + radius
                && piece.getMinZ() >= originZ - radius && piece.getMaxZ() <= originZ + radius;
    }

    private static boolean collides(List<PlacedStructurePiece> occupied, PlacedStructurePiece candidate) {
        if (!candidate.getPiece().isCollidable()) {
            return false;
        }
        for (PlacedStructurePiece piece : occupied) {
            if (piece.getPiece().isCollidable() && piece.intersects(candidate)) {
                return true;
            }
        }
        return false;
    }
}
