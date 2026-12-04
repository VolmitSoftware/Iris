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

package art.arcane.iris.structure.graph;

import art.arcane.iris.structure.graph.StructureGraphClosure.ConnectorMatch;
import art.arcane.iris.structure.graph.StructureGraphClosure.ConnectorReference;
import art.arcane.iris.structure.graph.StructureGraphClosure.OrientedConnector;
import art.arcane.iris.structure.graph.StructureGraphClosure.PoolEntryReference;
import art.arcane.iris.structure.jigsaw.IrisJigsawPiece;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static art.arcane.iris.structure.graph.StructureGraphKeys.normalize;
import static art.arcane.iris.structure.graph.StructureGraphKeys.themeLabel;

/**
 * Walks, per theme, every piece state an assembly could reach from the start pool: a piece at a rotation and
 * depth, entered through one of its connectors. It records the reachable pools, pieces and source connectors,
 * and reports start pools with no viable entry, connectors nothing can attach to, and loaded content no
 * connector reaches.
 */
final class StructureGraphReachability {
    private final StructureGraphClosure closure;
    private final StructureGraphDiagnosticLog diagnostics;
    private final Set<String> reachableEntries = new LinkedHashSet<>();
    private final Set<PieceReachState> reachablePieceStates = new LinkedHashSet<>();
    private final Map<String, Set<String>> reachablePiecesByTheme = new LinkedHashMap<>();
    private final Map<ReachableConnectorKey, List<OrientedConnector>> activeConnectors = new LinkedHashMap<>();

    StructureGraphReachability(StructureGraphClosure closure, StructureGraphDiagnosticLog diagnostics) {
        this.closure = closure;
        this.diagnostics = diagnostics;
    }

    void analyze() {
        String startPool = normalize(closure.structure().getStartPool());
        if (!closure.graph().pools().containsKey(startPool)) {
            return;
        }
        closure.graph().reachablePools().add(startPool);
        for (String theme : closure.themes()) {
            analyzeTheme(startPool, theme);
        }
        reportUnmatchedReachableConnectors();
        reportUnreachableResources();
    }

    Set<String> piecesReachableFor(String theme) {
        return reachablePiecesByTheme.getOrDefault(theme, Set.of());
    }

    /** Every connector a reachable piece state can source from, with the orientations it was reached in. */
    Map<ReachableConnectorKey, List<OrientedConnector>> activeConnectors() {
        return activeConnectors;
    }

    private void analyzeTheme(String startPool, String theme) {
        Deque<PieceReachState> pendingPieces = new ArrayDeque<>();
        if (!enterStartPieces(startPool, theme, pendingPieces)) {
            reportMissingStart(startPool, theme);
        }
        while (!pendingPieces.isEmpty()) {
            expandPieceState(pendingPieces.removeFirst(), pendingPieces);
        }
    }

    /** Enters every viable start entry at depth zero and returns whether there was one. */
    private boolean enterStartPieces(String startPool, String theme, Deque<PieceReachState> pendingPieces) {
        boolean viableStart = false;
        for (PoolEntryReference entry : closure.entriesOf(startPool)) {
            if (!closure.entryIsViable(entry, theme, 0)) {
                continue;
            }
            viableStart = true;
            markReachableEntry(entry, theme);
            if (entry.empty()) {
                continue;
            }
            IrisJigsawPiece piece = closure.graph().pieces().get(entry.pieceKey());
            if (piece == null) {
                continue;
            }
            for (int rotation : StructureGraphClosure.rotationsFor(piece)) {
                markReachablePieceState(new PieceReachState(entry.pieceKey(), -1, rotation, 0, theme), pendingPieces);
            }
        }
        return viableStart;
    }

    private void reportMissingStart(String startPool, String theme) {
        String structureKey = StructureGraphKeys.structureKey(closure.structure());
        if (hasDisabledStartPiece(startPool)) {
            diagnostics.add(StructureGraphDiagnostic.Code.NO_ENABLED_START_PIECE,
                    "Structure '" + structureKey
                            + "' has no enabled planar workcell represented by a viable start entry.",
                    "structure:no-enabled-start:" + theme);
        } else if (!theme.isEmpty()) {
            diagnostics.add(StructureGraphDiagnostic.Code.UNSATISFIABLE_PIECE_RULE,
                    "Structure '" + structureKey + "' theme '" + theme
                            + "' has no positive-chance start entry eligible at depth zero.",
                    "structure:no-theme-start:" + theme);
        } else {
            diagnostics.add(StructureGraphDiagnostic.Code.NO_VIABLE_START_PIECE,
                    "Structure '" + structureKey + "' has no start-pool entry with a positive weight,"
                            + " positive chance, resolvable piece, and resolvable object.",
                    "structure:no-viable-start");
        }
    }

    private boolean hasDisabledStartPiece(String startPool) {
        for (PoolEntryReference entry : closure.entriesOf(startPool)) {
            if (!entry.empty() && closure.entryIsResolvable(entry) && !closure.pieceEnabled(entry.pieceKey())) {
                return true;
            }
        }
        return false;
    }

    /** Follows every sourcing connector of the piece state into the pools it targets. */
    private void expandPieceState(PieceReachState pieceState, Deque<PieceReachState> pendingPieces) {
        for (ConnectorReference source : closure.connectorsOf(pieceState.pieceKey())) {
            if (source.index() == pieceState.skippedConnectorIndex() || !source.canSource()) {
                continue;
            }
            OrientedConnector orientedSource = new OrientedConnector(source, pieceState.rotation());
            ReachableConnectorKey connectorKey = new ReachableConnectorKey(
                    pieceState.theme(), source.id(), pieceState.depth());
            activeConnectors.computeIfAbsent(connectorKey, ignored -> new ArrayList<>()).add(orientedSource);
            boolean includePrimary = pieceState.depth() < closure.depthBoundary();
            int candidateDepth = Math.min(pieceState.depth() + 1, closure.depthBoundary());
            for (String candidatePool : closure.candidatePools(normalize(source.connector().getPool()), includePrimary)) {
                closure.graph().reachablePools().add(candidatePool);
                for (PoolEntryReference entry : closure.entriesOf(candidatePool)) {
                    attachEntry(entry, orientedSource, pieceState.theme(), candidateDepth, includePrimary, pendingPieces);
                }
            }
        }
    }

    private void attachEntry(PoolEntryReference entry, OrientedConnector source, String theme, int candidateDepth,
                             boolean entersPiece, Deque<PieceReachState> pendingPieces) {
        if (!closure.entryIsViable(entry, theme, candidateDepth)) {
            return;
        }
        if (entry.empty()) {
            markReachableEntry(entry, theme);
            return;
        }
        List<ConnectorMatch> compatible = closure.compatibleConnectors(source, entry.pieceKey());
        if (compatible.isEmpty()) {
            return;
        }
        markReachableEntry(entry, theme);
        if (!entersPiece) {
            return;
        }
        for (ConnectorMatch target : compatible) {
            markReachablePieceState(new PieceReachState(entry.pieceKey(), target.connector().index(),
                    target.rotation(), candidateDepth, theme), pendingPieces);
        }
    }

    private void markReachableEntry(PoolEntryReference entry, String theme) {
        reachableEntries.add(entry.id());
        if (!entry.empty()) {
            closure.graph().reachablePieces().add(entry.pieceKey());
            reachablePiecesByTheme.computeIfAbsent(theme, ignored -> new LinkedHashSet<>()).add(entry.pieceKey());
        }
    }

    private void markReachablePieceState(PieceReachState state, Deque<PieceReachState> pendingPieces) {
        if (!closure.graph().reachablePieces().contains(state.pieceKey())) {
            return;
        }
        IrisJigsawPiece piece = closure.graph().pieces().get(state.pieceKey());
        if (piece == null || piece.resolvedRules().isTerminal()) {
            return;
        }
        if (reachablePieceStates.add(state)) {
            pendingPieces.addLast(state);
        }
    }

    private void reportUnmatchedReachableConnectors() {
        for (Map.Entry<ReachableConnectorKey, List<OrientedConnector>> active : activeConnectors.entrySet()) {
            ReachableConnectorKey connectorKey = active.getKey();
            List<OrientedConnector> orientations = active.getValue();
            OrientedConnector representative = orientations.getFirst();
            boolean includePrimary = connectorKey.depth() < closure.depthBoundary();
            int candidateDepth = Math.min(connectorKey.depth() + 1, closure.depthBoundary());
            List<String> candidates = closure.candidatePools(
                    normalize(representative.definition().getPool()), includePrimary);
            if (candidatesAccept(candidates, orientations, connectorKey.theme(), candidateDepth)
                    != CandidateAcceptance.VIABLE_BUT_INCOMPATIBLE) {
                continue;
            }
            diagnostics.add(StructureGraphDiagnostic.Code.NO_COMPATIBLE_CONNECTOR,
                    "Jigsaw piece '" + representative.connector().pieceKey() + "' connectors["
                            + representative.connector().index() + "] targets pool '"
                            + normalize(representative.definition().getPool())
                            + "', but no reachable candidate exposes the requested target name with a"
                            + " compatible direction for theme '" + themeLabel(connectorKey.theme()) + "'.",
                    "connector:no-match:" + representative.connector().pieceKey() + ":"
                            + representative.connector().index() + ":" + connectorKey.theme()
                            + ":" + connectorKey.depth());
        }
    }

    private CandidateAcceptance candidatesAccept(List<String> candidatePools, List<OrientedConnector> orientations,
                                                 String theme, int candidateDepth) {
        CandidateAcceptance acceptance = CandidateAcceptance.NO_VIABLE_ENTRY;
        for (String candidatePool : candidatePools) {
            for (PoolEntryReference entry : closure.entriesOf(candidatePool)) {
                if (!closure.entryIsViable(entry, theme, candidateDepth)) {
                    continue;
                }
                if (entry.empty() || closure.attachesToAny(orientations, entry.pieceKey())) {
                    return CandidateAcceptance.COMPATIBLE;
                }
                acceptance = CandidateAcceptance.VIABLE_BUT_INCOMPATIBLE;
            }
        }
        return acceptance;
    }

    private void reportUnreachableResources() {
        for (String poolKey : closure.graph().pools().keySet()) {
            if (!closure.graph().reachablePools().contains(poolKey)) {
                diagnostics.add(StructureGraphDiagnostic.Code.UNREACHABLE_POOL,
                        "Jigsaw pool '" + poolKey + "' is in the structure closure but cannot be reached"
                                + " from the start pool.",
                        "unreachable-pool:" + poolKey);
                continue;
            }
            for (PoolEntryReference entry : closure.entriesOf(poolKey)) {
                if (!entry.empty() && entryIsViableForAnyTheme(entry) && !reachableEntries.contains(entry.id())) {
                    diagnostics.add(StructureGraphDiagnostic.Code.UNREACHABLE_PIECE,
                            "Jigsaw pool '" + poolKey + "' pieces[" + entry.index() + "] references piece '"
                                    + entry.pieceKey() + "', but no reachable connector can attach it.",
                            "unreachable-piece:" + entry.id());
                }
            }
        }
    }

    private boolean entryIsViableForAnyTheme(PoolEntryReference entry) {
        for (String theme : closure.themes()) {
            for (int depth = 0; depth <= closure.depthBoundary(); depth++) {
                if (closure.entryIsViable(entry, theme, depth)) {
                    return true;
                }
            }
        }
        return false;
    }

    /** What the candidate pools of a connector offer it. */
    private enum CandidateAcceptance {
        NO_VIABLE_ENTRY,
        VIABLE_BUT_INCOMPATIBLE,
        COMPATIBLE
    }

    /** A connector a reachable piece state sources from, per theme and depth. */
    record ReachableConnectorKey(String theme, String connectorId, int depth) {
    }

    private record PieceReachState(String pieceKey, int skippedConnectorIndex, int rotation, int depth,
                                   String theme) {
    }
}
