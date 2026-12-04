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

import art.arcane.iris.pack.value.IrisDirection;
import art.arcane.iris.structure.jigsaw.IrisJigsawConnector;
import art.arcane.iris.structure.jigsaw.JigsawJoint;

/** A placed piece's connector that still waits for a piece to attach, in world coordinates and facing. */
record JigsawOpenConnector(PlacedStructurePiece sourcePiece, IrisJigsawConnector sourceConnector,
                           int wx, int wy, int wz, IrisDirection facing, IrisDirection top,
                           String pool, String name,
                           String targetName, String channel, JigsawJoint joint, int depth,
                           int pieceDepth, int placementPriority) {

    /** The block in front of the connector, where the attaching piece's connector must sit. */
    int targetX() {
        return wx + facing.x();
    }

    int targetY() {
        return wy + facing.y();
    }

    int targetZ() {
        return wz + facing.z();
    }

    String location() {
        return wx + "," + wy + "," + wz + " facing " + facing;
    }
}
