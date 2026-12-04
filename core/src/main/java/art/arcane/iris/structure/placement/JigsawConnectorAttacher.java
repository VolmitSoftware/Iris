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
import art.arcane.iris.structure.graph.JigsawPoolSelection;
import art.arcane.iris.structure.jigsaw.IrisJigsawBranchFailurePolicy;
import art.arcane.iris.structure.jigsaw.IrisJigsawConnector;
import art.arcane.iris.structure.jigsaw.IrisJigsawMode;
import art.arcane.iris.structure.jigsaw.IrisJigsawPiece;
import art.arcane.iris.structure.jigsaw.IrisJigsawPieceEntry;
import art.arcane.iris.structure.jigsaw.IrisJigsawPool;
import art.arcane.iris.structure.jigsaw.JigsawJoint;
import art.arcane.iris.structure.object.IrisObject;
import art.arcane.iris.structure.object.IrisObjectRotation;
import art.arcane.iris.structure.placement.JigsawAttachmentResult.Outcome;
import art.arcane.volmlib.util.math.RNG;

import java.util.List;
import java.util.Objects;
import java.util.function.Supplier;

/**
 * Resolves one open connector of an assembly: it closes the connector against a facing placed piece, attaches a
 * piece from the connector's pool, falls back to the pool's direct fallback, or terminates the branch, and
 * decides when an unresolved connector fails the whole assembly.
 */
final class JigsawConnectorAttacher {
    private final IrisStructure structure;
    private final JigsawAssemblyContent content;
    private final JigsawEntrySelector selector;
    private final JigsawPieceGeometry geometry;
    private final JigsawAssemblyBounds bounds;
    private final JigsawAssemblyState state;
    private final JigsawNeighborClosures closures;
    private final JigsawCapReservations capReservations;
    private final boolean planarNeighborClosures;
    private final boolean reservesCaps;

    JigsawConnectorAttacher(IrisStructure structure, JigsawAssemblyContent content, JigsawEntrySelector selector,
                            JigsawPieceGeometry geometry, JigsawAssemblyBounds bounds, JigsawAssemblyState state) {
        this.structure = structure;
        this.content = content;
        this.selector = selector;
        this.geometry = geometry;
        this.bounds = bounds;
        this.state = state;
        this.closures = new JigsawNeighborClosures(geometry, content, state);
        this.capReservations = new JigsawCapReservations(
                content, geometry, selector, bounds, state, structure.getMaxDepth());
        boolean planar = structure.resolvedMode() == IrisJigsawMode.PLANAR_JIGSAW;
        this.planarNeighborClosures = planar && !structure.isRequireCaps();
        this.reservesCaps = planar && structure.isRequireCaps();
    }

    /**
     * Resolves the connector. Uncapped planar structures first insist that a new piece closes every connector
     * pair it creates, and retry without that requirement before failing.
     */
    JigsawAttachmentResult attach(IrisJigsawPool pool, JigsawOpenConnector connector, String selectedTheme, RNG rng) {
        JigsawAttachmentResult agreed = attachOnce(
                pool, connector, selectedTheme, structure.isRequireCaps() || planarNeighborClosures, rng);
        if (agreed.outcome() != Outcome.FAILED || !planarNeighborClosures) {
            return agreed;
        }
        return attachOnce(pool, connector, selectedTheme, false, rng);
    }

    private JigsawAttachmentResult attachOnce(IrisJigsawPool pool, JigsawOpenConnector connector,
                                              String selectedTheme, boolean neighborClosures, RNG rng) {
        if (pool.getPieces() == null) {
            throw content.failure("connector pool '" + connector.pool() + "' has no piece list");
        }
        if (closures.closeAgainstPlacedNeighbor(connector)) {
            return JigsawAttachmentResult.success(Outcome.CLOSED);
        }
        int depth = connector.depth();
        boolean fallbackRequired = pool.requiresFallback(structure.isRequireCaps());
        if (depth < structure.getMaxDepth() && !pool.getPieces().isEmpty()) {
            Outcome primary = attachFromPool(new PoolAttempt(pool, false, !fallbackRequired, neighborClosures),
                    connector, selectedTheme, rng);
            if (primary != Outcome.NO_MATCH) {
                return JigsawAttachmentResult.success(primary);
            }
        } else if (pool.getPieces().isEmpty() && !fallbackRequired) {
            return JigsawAttachmentResult.success(Outcome.TERMINATED);
        }
        return attachFromFallback(pool, connector, selectedTheme, fallbackRequired, neighborClosures, rng);
    }

    private JigsawAttachmentResult attachFromFallback(IrisJigsawPool pool, JigsawOpenConnector connector,
                                                      String selectedTheme, boolean fallbackRequired,
                                                      boolean neighborClosures, RNG rng) {
        String fallbackKey = JigsawPoolSelection.directFallbackKey(pool);
        if (fallbackKey.isEmpty()) {
            return terminateOrFail(fallbackRequired, connector.depth(), () -> "Connector pool '" + connector.pool()
                    + "' could not place a piece and has no direct fallback at " + connector.location());
        }
        IrisJigsawPool fallback = requireFallbackPool(fallbackKey);
        if (fallback.getPieces().isEmpty()) {
            return fallbackRequired
                    ? JigsawAttachmentResult.failed(
                    "Required fallback pool '" + fallbackKey + "' has no physical terminal piece")
                    : JigsawAttachmentResult.success(Outcome.TERMINATED);
        }
        Outcome fallbackOutcome = attachFromPool(
                new PoolAttempt(fallback, fallbackRequired, !fallbackRequired, neighborClosures),
                connector, selectedTheme, rng);
        if (fallbackOutcome != Outcome.NO_MATCH) {
            return JigsawAttachmentResult.success(fallbackOutcome);
        }
        return terminateOrFail(fallbackRequired, connector.depth(), () -> "Direct fallback pool '" + fallbackKey
                + "' could not place" + (fallbackRequired ? " a required terminal piece" : " a compatible piece")
                + " at " + connector.location());
    }

    private IrisJigsawPool requireFallbackPool(String fallbackKey) {
        IrisJigsawPool fallback = content.pool(fallbackKey);
        if (fallback == null) {
            throw content.failure("references missing authored fallback pool '" + fallbackKey + "'");
        }
        if (fallback.getPieces() == null) {
            throw content.failure("authored fallback pool '" + fallbackKey + "' has no piece list");
        }
        return fallback;
    }

    private JigsawAttachmentResult terminateOrFail(boolean fallbackRequired, int depth,
                                                   Supplier<String> failureDetail) {
        boolean failsAssembly = fallbackRequired
                || depth < structure.getMaxDepth()
                && structure.resolvedBranchFailurePolicy() == IrisJigsawBranchFailurePolicy.FAIL_ASSEMBLY;
        return failsAssembly
                ? JigsawAttachmentResult.failed(failureDetail.get())
                : JigsawAttachmentResult.success(Outcome.TERMINATED);
    }

    /** Tries the pool's entries in weighted order and places the first piece that fits the connector. */
    private Outcome attachFromPool(PoolAttempt attempt, JigsawOpenConnector connector, String selectedTheme,
                                   RNG rng) {
        int ruleDepth = Math.min(connector.pieceDepth(), structure.getMaxDepth());
        if (connector.targetName() == null) {
            throw content.failure("open connector from pool '" + connector.pool() + "' has no target name");
        }
        for (IrisJigsawPieceEntry entry : selector.weightedOrder(attempt.pool(), selectedTheme, ruleDepth,
                state.placementCounts(), attempt.allowEmpty(), attempt.terminalOnly(), rng)) {
            if (entry.isEmpty()) {
                return Outcome.TERMINATED;
            }
            if (attachEntry(entry, attempt.neighborClosures(), connector, selectedTheme, rng)) {
                return Outcome.ATTACHED;
            }
        }
        return Outcome.NO_MATCH;
    }

    private boolean attachEntry(IrisJigsawPieceEntry entry, boolean neighborClosures, JigsawOpenConnector connector,
                                String selectedTheme, RNG rng) {
        String pieceKey = JigsawKeys.normalize(entry.getPiece());
        IrisJigsawPiece piece = content.requireEntryPiece(pieceKey);
        IrisObject object = content.requirePieceObject(pieceKey, piece);
        if (piece.getConnectors() == null) {
            throw content.failure("piece '" + pieceKey + "' has no connector list");
        }
        for (IrisJigsawConnector pieceConnector : piece.getConnectors()) {
            content.requireConnector(pieceConnector, pieceKey);
        }
        List<IrisJigsawConnector> candidateConnectors =
                JigsawAssemblyState.orderedConnectors(piece.getConnectors(), null);
        for (int yDegrees : JigsawRotations.shuffled(piece.isRotatable(), rng)) {
            IrisObjectRotation rotation = IrisObjectRotation.of(0, yDegrees, 0);
            for (IrisJigsawConnector candidateConnector : candidateConnectors) {
                if (!connectsTo(connector, candidateConnector, rotation)) {
                    continue;
                }
                JigsawCandidateAttachment attachment = candidateAttachment(
                        connector, piece, object, candidateConnector, rotation, neighborClosures);
                if (attachment == null
                        || reservesCaps && !capReservations.remainViable(attachment, pieceKey, selectedTheme)) {
                    continue;
                }
                placeAttachment(attachment, pieceKey, object);
                return true;
            }
        }
        return false;
    }

    private static boolean connectsTo(JigsawOpenConnector connector, IrisJigsawConnector candidateConnector,
                                      IrisObjectRotation rotation) {
        if (!Objects.equals(connector.channel(), candidateConnector.getChannel())
                || !candidateConnector.getName().equals(connector.targetName())) {
            return false;
        }
        IrisDirection rotatedFace = rotation.rotate(candidateConnector.getDirection());
        if (rotatedFace != connector.facing().reverse()) {
            return false;
        }
        return connector.joint() != JigsawJoint.ALIGNED
                || rotation.rotate(candidateConnector.getTop()) == connector.top();
    }

    /** The candidate placed against the connector, or null when it leaves the bounds, collides or cannot close. */
    private JigsawCandidateAttachment candidateAttachment(JigsawOpenConnector connector, IrisJigsawPiece piece,
                                                          IrisObject object, IrisJigsawConnector candidateConnector,
                                                          IrisObjectRotation rotation, boolean neighborClosures) {
        IrisPosition offset = geometry.connectorOffset(object, candidateConnector, rotation);
        PlacedStructurePiece candidate = geometry.build(piece, object,
                connector.targetX() - offset.getX(),
                connector.targetY() - offset.getY(),
                connector.targetZ() - offset.getZ(),
                rotation);
        if (!bounds.fits(candidate, state.placed())) {
            return null;
        }
        List<JigsawConnectorClosure> required = closures.requiredClosures(
                connector, candidate, candidateConnector, neighborClosures);
        return required == null ? null : new JigsawCandidateAttachment(connector, candidate, candidateConnector, required);
    }

    private void placeAttachment(JigsawCandidateAttachment attachment, String pieceKey, IrisObject object) {
        PlacedStructurePiece candidate = attachment.piece();
        JigsawOpenConnector connector = attachment.source();
        state.place(candidate, attachment.connector());
        for (JigsawConnectorClosure closure : attachment.closures()) {
            state.consume(closure.existingPiece(), closure.existingConnector());
            state.consume(candidate, closure.candidateConnector());
        }
        state.countPlacement(pieceKey);
        if (!candidate.getPiece().resolvedRules().isTerminal() && connector.depth() < structure.getMaxDepth()) {
            state.enqueueExpansion(candidate, object, connector.depth() + 1, connector.pieceDepth() + 1,
                    attachment.connector(), connector.placementPriority());
        }
    }

    /** One pass over a pool: whether only terminal pieces count, whether empty entries end the branch. */
    private record PoolAttempt(IrisJigsawPool pool, boolean terminalOnly, boolean allowEmpty,
                               boolean neighborClosures) {
    }
}
