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

import art.arcane.iris.structure.jigsaw.IrisJigsawConnector;

import java.util.List;

/** A candidate piece attaching to an open connector by one of its connectors, and the closures it makes. */
record JigsawCandidateAttachment(JigsawOpenConnector source, PlacedStructurePiece piece,
                                 IrisJigsawConnector connector, List<JigsawConnectorClosure> closures) {

    /** Whether placing the candidate consumes the connector of the piece. */
    boolean consumes(PlacedStructurePiece owner, IrisJigsawConnector ownerConnector) {
        if (owner == source.sourcePiece() && ownerConnector == source.sourceConnector()
                || owner == piece && ownerConnector == connector
                || owner == piece && piece.getPiece().resolvedRules().isTerminal()) {
            return true;
        }
        for (JigsawConnectorClosure closure : closures) {
            if (owner == closure.existingPiece() && ownerConnector == closure.existingConnector()
                    || owner == piece && ownerConnector == closure.candidateConnector()) {
                return true;
            }
        }
        return false;
    }
}
