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

import art.arcane.iris.structure.graph.StructureGraphResolver;
import art.arcane.iris.structure.jigsaw.IrisJigsawConnector;
import art.arcane.iris.structure.jigsaw.IrisJigsawPiece;
import art.arcane.iris.structure.jigsaw.IrisJigsawPool;
import art.arcane.iris.structure.object.IrisObject;

/**
 * The pools, pieces and objects one structure's assembly reads, and the failures it raises when the content is
 * broken. Every failure names the structure.
 */
final class JigsawAssemblyContent {
    private final StructureGraphResolver resolver;
    private final String structureKey;

    JigsawAssemblyContent(StructureGraphResolver resolver, String structureKey) {
        this.resolver = resolver;
        this.structureKey = structureKey;
    }

    IrisJigsawPool pool(String poolKey) {
        return resolver.loadPool(poolKey);
    }

    IrisJigsawPiece piece(String pieceKey) {
        return resolver.loadPiece(pieceKey);
    }

    IrisObject object(String objectKey) {
        return resolver.loadObject(objectKey);
    }

    /** The piece a pool entry names, failing when the entry names none or a missing one. */
    IrisJigsawPiece requireEntryPiece(String pieceKey) {
        if (pieceKey.isEmpty()) {
            throw failure("pool contains a weighted entry without a piece key");
        }
        IrisJigsawPiece piece = resolver.loadPiece(pieceKey);
        if (piece == null) {
            throw failure("pool references missing piece '" + pieceKey + "'");
        }
        return piece;
    }

    /** The object a piece places, failing when the piece names none or a missing one. */
    IrisObject requirePieceObject(String pieceKey, IrisJigsawPiece piece) {
        String objectKey = JigsawKeys.normalize(piece.getObject());
        if (objectKey.isEmpty()) {
            throw failure("piece '" + pieceKey + "' has no object key");
        }
        IrisObject object = resolver.loadObject(objectKey);
        if (object == null) {
            throw failure("piece '" + pieceKey + "' references missing object '" + objectKey + "'");
        }
        return object;
    }

    void requireConnector(IrisJigsawConnector connector, String pieceKey) {
        if (connector == null || connector.getPosition() == null || connector.getDirection() == null
                || connector.getTop() == null || connector.getName() == null
                || connector.getTargetName() == null || connector.getChannel() == null
                || connector.getJoint() == null || connector.getFinalState() == null
                || connector.getFinalState().isBlank()) {
            throw failure("piece '" + pieceKey + "' contains a malformed connector");
        }
    }

    IllegalStateException failure(String detail) {
        return new IllegalStateException("Structure '" + structureKey + "' assembly failed: " + detail);
    }
}
