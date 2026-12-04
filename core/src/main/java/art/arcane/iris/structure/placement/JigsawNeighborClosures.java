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
import art.arcane.iris.pack.value.IrisPosition;
import art.arcane.iris.structure.jigsaw.IrisJigsawConnector;
import art.arcane.iris.structure.jigsaw.JigsawJoint;

import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Matches connectors between neighboring pieces: an open connector that already faces a compatible connector of
 * a placed piece closes against it, and a candidate piece that touches placed pieces must close every pooled
 * connector pair it creates.
 */
final class JigsawNeighborClosures {
    private final JigsawPieceGeometry geometry;
    private final JigsawAssemblyContent content;
    private final JigsawAssemblyState state;

    JigsawNeighborClosures(JigsawPieceGeometry geometry, JigsawAssemblyContent content, JigsawAssemblyState state) {
        this.geometry = geometry;
        this.content = content;
        this.state = state;
    }

    /** Consumes the first unconsumed placed connector the source faces and matches, if there is one. */
    boolean closeAgainstPlacedNeighbor(JigsawOpenConnector source) {
        IrisPosition target = new IrisPosition(source.targetX(), source.targetY(), source.targetZ());
        for (PlacedStructurePiece candidatePiece : state.placed()) {
            if (candidatePiece == source.sourcePiece() || candidatePiece.getPiece().getConnectors() == null) {
                continue;
            }
            for (IrisJigsawConnector candidate : candidatePiece.getPiece().getConnectors()) {
                if (state.isConsumed(candidatePiece, candidate)
                        || !placedConnectorMatches(source, candidatePiece, candidate, target)) {
                    continue;
                }
                state.consume(candidatePiece, candidate);
                return true;
            }
        }
        return false;
    }

    /**
     * The connector pairs placing the candidate would close, or null when it would leave a facing pooled pair
     * unmatched. Without neighbor closures nothing beyond the attaching pair is required.
     */
    List<JigsawConnectorClosure> requiredClosures(JigsawOpenConnector attachmentSource,
                                                  PlacedStructurePiece candidatePiece,
                                                  IrisJigsawConnector attachmentConnector,
                                                  boolean neighborClosures) {
        if (!neighborClosures) {
            return List.of();
        }
        ClosurePlan plan = new ClosurePlan();
        plan.matchCandidate(attachmentConnector);
        plan.matchExisting(attachmentSource.sourcePiece(), attachmentSource.sourceConnector());
        if (!closePlacedConnectorsFacing(candidatePiece, plan)) {
            return null;
        }
        if (candidatePiece.getPiece().resolvedRules().isTerminal()) {
            return plan.closures;
        }
        return closeCandidateConnectorsFacingPlaced(candidatePiece, plan) ? plan.closures : null;
    }

    private boolean closePlacedConnectorsFacing(PlacedStructurePiece candidatePiece, ClosurePlan plan) {
        for (PlacedStructurePiece existingPiece : state.placed()) {
            for (IrisJigsawConnector existingConnector : existingPiece.getPiece().getConnectors()) {
                if (JigsawKeys.normalize(existingConnector.getPool()).isEmpty()
                        || state.isConsumed(existingPiece, existingConnector)
                        || plan.isExistingMatched(existingPiece, existingConnector)) {
                    continue;
                }
                IrisPosition target = geometry.connectorTarget(existingPiece, existingConnector);
                if (!JigsawPieceGeometry.contains(candidatePiece, target)) {
                    continue;
                }
                IrisJigsawConnector matchingCandidate = matchingConnector(
                        existingPiece, existingConnector, candidatePiece, plan.matchedCandidate);
                if (matchingCandidate == null) {
                    return false;
                }
                plan.matchCandidate(matchingCandidate);
                plan.matchExisting(existingPiece, existingConnector);
                plan.closures.add(new JigsawConnectorClosure(existingPiece, existingConnector, matchingCandidate));
            }
        }
        return true;
    }

    private boolean closeCandidateConnectorsFacingPlaced(PlacedStructurePiece candidatePiece, ClosurePlan plan) {
        for (IrisJigsawConnector candidateConnector : candidatePiece.getPiece().getConnectors()) {
            if (plan.matchedCandidate.contains(candidateConnector)
                    || JigsawKeys.normalize(candidateConnector.getPool()).isEmpty()) {
                continue;
            }
            IrisPosition target = geometry.connectorTarget(candidatePiece, candidateConnector);
            PlacedStructurePiece occupied = placedPieceContaining(target);
            if (occupied == null) {
                continue;
            }
            IrisJigsawConnector matchingExisting = matchingConnector(
                    candidatePiece, candidateConnector, occupied, plan.matchedExistingOf(occupied));
            if (matchingExisting == null || state.isConsumed(occupied, matchingExisting)) {
                return false;
            }
            plan.matchCandidate(candidateConnector);
            plan.matchExisting(occupied, matchingExisting);
            plan.closures.add(new JigsawConnectorClosure(occupied, matchingExisting, candidateConnector));
        }
        return true;
    }

    private IrisJigsawConnector matchingConnector(PlacedStructurePiece sourcePiece,
                                                  IrisJigsawConnector sourceConnector,
                                                  PlacedStructurePiece targetPiece,
                                                  Set<IrisJigsawConnector> unavailable) {
        IrisPosition target = geometry.connectorTarget(sourcePiece, sourceConnector);
        IrisDirection sourceFacing = sourcePiece.getRotation().rotate(sourceConnector.getDirection());
        IrisDirection sourceTop = sourcePiece.getRotation().rotate(sourceConnector.getTop());
        for (IrisJigsawConnector candidate : targetPiece.getPiece().getConnectors()) {
            if (unavailable.contains(candidate)
                    || !Objects.equals(sourceConnector.getChannel(), candidate.getChannel())
                    || !Objects.equals(sourceConnector.getTargetName(), candidate.getName())) {
                continue;
            }
            IrisPosition candidatePosition = geometry.connectorPosition(targetPiece, candidate);
            if (!target.equals(candidatePosition)
                    || targetPiece.getRotation().rotate(candidate.getDirection()) != sourceFacing.reverse()) {
                continue;
            }
            if (sourceConnector.getJoint() != JigsawJoint.ALIGNED
                    || targetPiece.getRotation().rotate(candidate.getTop()) == sourceTop) {
                return candidate;
            }
        }
        return null;
    }

    private boolean placedConnectorMatches(JigsawOpenConnector source, PlacedStructurePiece candidatePiece,
                                           IrisJigsawConnector candidate, IrisPosition target) {
        content.requireConnector(candidate, candidatePiece.getObject().getLoadKey());
        if (!Objects.equals(source.channel(), candidate.getChannel())
                || !Objects.equals(source.targetName(), candidate.getName())) {
            return false;
        }
        if (!geometry.connectorPosition(candidatePiece, candidate).equals(target)) {
            return false;
        }
        if (candidatePiece.getRotation().rotate(candidate.getDirection()) != source.facing().reverse()) {
            return false;
        }
        return source.joint() != JigsawJoint.ALIGNED
                || candidatePiece.getRotation().rotate(candidate.getTop()) == source.top();
    }

    private PlacedStructurePiece placedPieceContaining(IrisPosition position) {
        for (PlacedStructurePiece piece : state.placed()) {
            if (JigsawPieceGeometry.contains(piece, position)) {
                return piece;
            }
        }
        return null;
    }

    /** The closures a candidate placement would make, and the connectors they already pair on each side. */
    private static final class ClosurePlan {
        private final List<JigsawConnectorClosure> closures = new ArrayList<>();
        private final Set<IrisJigsawConnector> matchedCandidate = identitySet();
        private final Map<PlacedStructurePiece, Set<IrisJigsawConnector>> matchedExisting = new IdentityHashMap<>();

        private void matchCandidate(IrisJigsawConnector connector) {
            matchedCandidate.add(connector);
        }

        private void matchExisting(PlacedStructurePiece piece, IrisJigsawConnector connector) {
            matchedExisting.computeIfAbsent(piece, ignored -> identitySet()).add(connector);
        }

        private boolean isExistingMatched(PlacedStructurePiece piece, IrisJigsawConnector connector) {
            Set<IrisJigsawConnector> connectors = matchedExisting.get(piece);
            return connectors != null && connectors.contains(connector);
        }

        private Set<IrisJigsawConnector> matchedExistingOf(PlacedStructurePiece piece) {
            return matchedExisting.getOrDefault(piece, Set.of());
        }

        private static Set<IrisJigsawConnector> identitySet() {
            return Collections.newSetFromMap(new IdentityHashMap<>());
        }
    }
}
