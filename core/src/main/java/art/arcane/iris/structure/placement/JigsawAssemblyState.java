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
import art.arcane.iris.structure.object.IrisObject;
import art.arcane.volmlib.util.collection.KList;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * One assembly in progress: the pieces placed so far, how often each piece key was placed, which connectors are
 * consumed, and the queue of placed pieces whose open connectors still wait to expand. Expansions leave the
 * queue highest placement priority first, then in the order they were queued.
 */
final class JigsawAssemblyState {
    private final JigsawPieceGeometry geometry;
    private final JigsawAssemblyContent content;
    private final KList<PlacedStructurePiece> placed = new KList<>();
    private final Deque<PieceExpansion> pending = new ArrayDeque<>();
    private final Map<String, Integer> placementCounts = new HashMap<>();
    private final Map<PlacedStructurePiece, Set<IrisJigsawConnector>> consumedConnectors = new IdentityHashMap<>();
    private final Map<PlacedStructurePiece, Map<IrisJigsawConnector, JigsawOpenConnector>> openConnectors =
            new IdentityHashMap<>();

    JigsawAssemblyState(JigsawPieceGeometry geometry, JigsawAssemblyContent content) {
        this.geometry = geometry;
        this.content = content;
    }

    KList<PlacedStructurePiece> placed() {
        return placed;
    }

    Map<String, Integer> placementCounts() {
        return Collections.unmodifiableMap(placementCounts);
    }

    /**
     * Adds a placed piece. A terminal piece consumes all of its connectors; any other piece consumes only the
     * connector it attached by.
     */
    void place(PlacedStructurePiece piece, IrisJigsawConnector attachment) {
        placed.add(piece);
        Set<IrisJigsawConnector> consumed = Collections.newSetFromMap(new IdentityHashMap<>());
        if (piece.getPiece().resolvedRules().isTerminal()) {
            consumed.addAll(piece.getPiece().getConnectors());
        } else if (attachment != null) {
            consumed.add(attachment);
        }
        consumedConnectors.put(piece, consumed);
    }

    void countPlacement(String pieceKey) {
        incrementPlacement(placementCounts, pieceKey);
    }

    static void incrementPlacement(Map<String, Integer> placementCounts, String pieceKey) {
        placementCounts.merge(JigsawKeys.normalize(pieceKey), 1, Integer::sum);
    }

    boolean isConsumed(JigsawOpenConnector connector) {
        return isConsumed(connector.sourcePiece(), connector.sourceConnector());
    }

    boolean isConsumed(PlacedStructurePiece piece, IrisJigsawConnector connector) {
        Set<IrisJigsawConnector> consumed = consumedConnectors.get(piece);
        return consumed != null && consumed.contains(connector);
    }

    void consume(PlacedStructurePiece piece, IrisJigsawConnector connector) {
        Set<IrisJigsawConnector> consumed = consumedConnectors.get(piece);
        if (consumed == null) {
            throw content.failure("placed piece connector ownership was not registered");
        }
        consumed.add(connector);
    }

    /** The piece's open connectors by authored connector, or null when the piece never expanded. */
    Map<IrisJigsawConnector, JigsawOpenConnector> openConnectorsOf(PlacedStructurePiece piece) {
        return openConnectors.get(piece);
    }

    /** Opens every pooled connector of the piece except the one it attached by, and queues them to expand. */
    void enqueueExpansion(PlacedStructurePiece piece, IrisObject object, int depth, int pieceDepth,
                          IrisJigsawConnector attachment, int placementPriority) {
        if (piece.getPiece().getConnectors() == null) {
            throw content.failure("placed piece for object '" + object.getLoadKey() + "' has no connector list");
        }
        List<JigsawOpenConnector> connectors = new ArrayList<>();
        Map<IrisJigsawConnector, JigsawOpenConnector> definitions = new IdentityHashMap<>();
        for (IrisJigsawConnector connector : orderedConnectors(piece.getPiece().getConnectors(), attachment)) {
            content.requireConnector(connector, object.getLoadKey());
            if (connector.getPool() == null || connector.getPool().isBlank()) {
                continue;
            }
            JigsawOpenConnector openConnector = geometry.openConnector(piece, object, connector, depth, pieceDepth);
            connectors.add(openConnector);
            definitions.put(connector, openConnector);
        }
        openConnectors.put(piece, definitions);
        if (!connectors.isEmpty()) {
            pending.addLast(new PieceExpansion(connectors, placementPriority));
        }
    }

    boolean hasPendingExpansion() {
        return !pending.isEmpty();
    }

    /** Removes the earliest queued expansion of the highest placement priority and returns its connectors. */
    List<JigsawOpenConnector> nextExpansion() {
        int highestPriority = Integer.MIN_VALUE;
        for (PieceExpansion expansion : pending) {
            highestPriority = Math.max(highestPriority, expansion.placementPriority());
        }
        Iterator<PieceExpansion> iterator = pending.iterator();
        while (iterator.hasNext()) {
            PieceExpansion expansion = iterator.next();
            if (expansion.placementPriority() == highestPriority) {
                iterator.remove();
                return expansion.connectors();
            }
        }
        throw content.failure("piece expansion queue was unexpectedly empty");
    }

    /** The connectors highest selection priority first, keeping authored order among equals. */
    static List<IrisJigsawConnector> orderedConnectors(List<IrisJigsawConnector> connectors,
                                                       IrisJigsawConnector skip) {
        List<IrisJigsawConnector> ordered = new ArrayList<>(connectors.size());
        for (IrisJigsawConnector connector : connectors) {
            if (connector != skip) {
                ordered.add(connector);
            }
        }
        ordered.sort((first, second) -> Integer.compare(
                second.getSelectionPriority(), first.getSelectionPriority()));
        return ordered;
    }

    private record PieceExpansion(List<JigsawOpenConnector> connectors, int placementPriority) {
    }
}
