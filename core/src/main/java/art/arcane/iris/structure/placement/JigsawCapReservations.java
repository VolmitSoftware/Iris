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

import art.arcane.iris.pack.value.IrisPosition;
import art.arcane.iris.structure.graph.JigsawPoolSelection;
import art.arcane.iris.structure.jigsaw.IrisJigsawConnector;
import art.arcane.iris.structure.jigsaw.IrisJigsawPiece;
import art.arcane.iris.structure.jigsaw.IrisJigsawPieceEntry;
import art.arcane.iris.structure.jigsaw.IrisJigsawPool;
import art.arcane.iris.structure.jigsaw.JigsawJoint;
import art.arcane.iris.structure.object.IrisObject;
import art.arcane.iris.structure.object.IrisObjectRotation;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Keeps capped planar assemblies closable: a candidate may attach only when every connector it would leave open
 * can still reserve a terminal cap from its pool's fallback without colliding with the pieces or with the other
 * reserved caps.
 */
final class JigsawCapReservations {
    private final JigsawAssemblyContent content;
    private final JigsawPieceGeometry geometry;
    private final JigsawEntrySelector selector;
    private final JigsawAssemblyBounds bounds;
    private final JigsawAssemblyState state;
    private final int maxDepth;

    JigsawCapReservations(JigsawAssemblyContent content, JigsawPieceGeometry geometry, JigsawEntrySelector selector,
                          JigsawAssemblyBounds bounds, JigsawAssemblyState state, int maxDepth) {
        this.content = content;
        this.geometry = geometry;
        this.selector = selector;
        this.bounds = bounds;
        this.state = state;
        this.maxDepth = maxDepth;
    }

    boolean remainViable(JigsawCandidateAttachment attachment, String candidatePieceKey, String selectedTheme) {
        List<JigsawOpenConnector> unresolved = connectorsLeftOpenBy(attachment);
        List<PlacedStructurePiece> occupied = new ArrayList<>(state.placed().size() + unresolved.size() + 1);
        occupied.addAll(state.placed());
        occupied.add(attachment.piece());
        Map<String, Integer> reservedCounts = new HashMap<>(state.placementCounts());
        JigsawAssemblyState.incrementPlacement(reservedCounts, candidatePieceKey);
        for (JigsawOpenConnector open : unresolved) {
            CapReservation reservation = reserveTerminalCap(open, occupied, reservedCounts, selectedTheme);
            if (reservation == null) {
                return false;
            }
            occupied.add(reservation.piece());
            JigsawAssemblyState.incrementPlacement(reservedCounts, reservation.pieceKey());
        }
        return true;
    }

    private List<JigsawOpenConnector> connectorsLeftOpenBy(JigsawCandidateAttachment attachment) {
        List<JigsawOpenConnector> unresolved = new ArrayList<>();
        for (PlacedStructurePiece placedPiece : state.placed()) {
            Map<IrisJigsawConnector, JigsawOpenConnector> definitions = state.openConnectorsOf(placedPiece);
            if (definitions == null) {
                continue;
            }
            for (IrisJigsawConnector connector : placedPiece.getPiece().getConnectors()) {
                JigsawOpenConnector open = definitions.get(connector);
                if (open == null
                        || state.isConsumed(placedPiece, connector)
                        || attachment.consumes(placedPiece, connector)) {
                    continue;
                }
                unresolved.add(open);
            }
        }
        PlacedStructurePiece candidate = attachment.piece();
        JigsawOpenConnector source = attachment.source();
        if (candidate.getPiece().resolvedRules().isTerminal() || source.depth() >= maxDepth) {
            return unresolved;
        }
        for (IrisJigsawConnector connector : candidate.getPiece().getConnectors()) {
            if (JigsawKeys.normalize(connector.getPool()).isEmpty() || attachment.consumes(candidate, connector)) {
                continue;
            }
            unresolved.add(geometry.openConnector(
                    candidate, candidate.getObject(), connector, source.depth() + 1, source.pieceDepth() + 1));
        }
        return unresolved;
    }

    private CapReservation reserveTerminalCap(JigsawOpenConnector source, List<PlacedStructurePiece> occupied,
                                              Map<String, Integer> placementCounts, String selectedTheme) {
        IrisJigsawPool fallback = fallbackPool(source);
        if (fallback == null || fallback.getPieces() == null) {
            return null;
        }
        int ruleDepth = Math.min(source.pieceDepth(), maxDepth);
        for (IrisJigsawPieceEntry entry : selector.eligibleEntries(
                fallback, selectedTheme, ruleDepth, placementCounts, false, true)) {
            if (entry.isEmpty() || entry.getChance() <= 0D) {
                continue;
            }
            String pieceKey = JigsawKeys.normalize(entry.getPiece());
            PlacedStructurePiece reservation = placeCap(source, pieceKey, occupied);
            if (reservation != null) {
                return new CapReservation(pieceKey, reservation);
            }
        }
        return null;
    }

    private IrisJigsawPool fallbackPool(JigsawOpenConnector source) {
        IrisJigsawPool sourcePool = content.pool(source.pool());
        if (sourcePool == null) {
            return null;
        }
        String fallbackKey = JigsawPoolSelection.directFallbackKey(sourcePool);
        return fallbackKey.isEmpty() ? null : content.pool(fallbackKey);
    }

    /** The cap piece placed against the source in the first orientation that fits, or null. */
    private PlacedStructurePiece placeCap(JigsawOpenConnector source, String pieceKey,
                                          List<PlacedStructurePiece> occupied) {
        IrisJigsawPiece piece = content.piece(pieceKey);
        if (piece == null || piece.getConnectors() == null) {
            return null;
        }
        IrisObject object = content.object(JigsawKeys.normalize(piece.getObject()));
        if (object == null) {
            return null;
        }
        for (IrisJigsawConnector connector : JigsawAssemblyState.orderedConnectors(piece.getConnectors(), null)) {
            if (!Objects.equals(source.channel(), connector.getChannel())
                    || !Objects.equals(source.targetName(), connector.getName())) {
                continue;
            }
            for (int yDegrees : JigsawRotations.inOrder(piece.isRotatable())) {
                IrisObjectRotation rotation = IrisObjectRotation.of(0, yDegrees, 0);
                if (rotation.rotate(connector.getDirection()) != source.facing().reverse()
                        || source.joint() == JigsawJoint.ALIGNED
                        && rotation.rotate(connector.getTop()) != source.top()) {
                    continue;
                }
                IrisPosition offset = geometry.connectorOffset(object, connector, rotation);
                PlacedStructurePiece reservation = geometry.build(piece, object,
                        source.targetX() - offset.getX(),
                        source.targetY() - offset.getY(),
                        source.targetZ() - offset.getZ(),
                        rotation);
                if (bounds.fits(reservation, occupied)) {
                    return reservation;
                }
            }
        }
        return null;
    }

    private record CapReservation(String pieceKey, PlacedStructurePiece piece) {
    }
}
