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

import art.arcane.iris.structure.graph.StructureGraphClosure.ConnectorReference;
import art.arcane.iris.structure.graph.StructureGraphClosure.PoolEntryReference;
import art.arcane.iris.structure.jigsaw.IrisJigsawCompatibility;
import art.arcane.iris.structure.jigsaw.IrisJigsawConnector;
import art.arcane.iris.structure.jigsaw.IrisJigsawPiece;
import art.arcane.iris.structure.jigsaw.IrisJigsawPieceEntry;
import art.arcane.iris.structure.jigsaw.IrisJigsawPool;
import art.arcane.iris.structure.jigsaw.IrisJigsawWorkcellArchetype;
import art.arcane.iris.structure.object.IrisObject;
import art.arcane.iris.structure.placement.IrisStructure;
import art.arcane.volmlib.util.collection.KList;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static art.arcane.iris.structure.graph.StructureGraphKeys.normalize;

/**
 * Loads everything a structure references, breadth first from its start pool: pools and their fallbacks, the
 * pieces their entries name, the objects those pieces place, and the pools their connectors target. Each missing
 * or malformed reference becomes a diagnostic instead of stopping the load.
 */
final class StructureGraphClosureLoader {
    private final IrisStructure structure;
    private final StructureGraphResolver resolver;
    private final StructureGraphDiagnosticLog diagnostics;
    private final StructureGraphMetadataRules metadataRules;
    private final StructureGraphConnectorRules connectorRules;
    private final CompiledStructureGraph.Builder graph;
    private final Deque<String> pendingPools = new ArrayDeque<>();
    private final Map<String, List<PoolReference>> poolReferences = new LinkedHashMap<>();
    private final Map<String, List<PoolEntryReference>> poolEntries = new LinkedHashMap<>();
    private final Map<String, List<ConnectorReference>> pieceConnectors = new LinkedHashMap<>();
    private final Map<String, String> pieceObjects = new LinkedHashMap<>();
    private final Set<String> processedPools = new HashSet<>();
    private final Set<String> missingPools = new HashSet<>();
    private final Set<String> attemptedPieces = new HashSet<>();
    private final Set<String> missingPieces = new HashSet<>();
    private final Set<String> attemptedObjects = new HashSet<>();
    private final Set<String> missingObjects = new HashSet<>();

    StructureGraphClosureLoader(IrisStructure structure, StructureGraphResolver resolver,
                                StructureGraphDiagnosticLog diagnostics) {
        this.structure = structure;
        this.resolver = resolver;
        this.diagnostics = diagnostics;
        this.metadataRules = new StructureGraphMetadataRules(structure, diagnostics);
        this.connectorRules = new StructureGraphConnectorRules(structure, diagnostics);
        this.graph = CompiledStructureGraph.builder(structure);
    }

    StructureGraphClosure load() {
        Map<IrisJigsawWorkcellArchetype, PlanarJigsawWorkcellResolver.ResolvedWorkcell> planarWorkcells =
                metadataRules.validateStructure();
        String startPool = normalize(structure.getStartPool());
        if (startPool.isEmpty()) {
            diagnostics.add(StructureGraphDiagnostic.Code.MISSING_START_POOL,
                    "Structure '" + structureKey() + "' does not declare a start pool.",
                    "structure:start-pool:empty");
        } else {
            requestPool(startPool, new PoolReference(
                    "Structure '" + structureKey() + "' references missing start pool '" + startPool + "'.",
                    StructureGraphDiagnostic.Code.MISSING_START_POOL));
            while (!pendingPools.isEmpty()) {
                processPool(pendingPools.removeFirst());
            }
        }
        return new StructureGraphClosure(structure, graph, poolEntries, pieceConnectors, pieceObjects, planarWorkcells);
    }

    private void requestPool(String rawKey, PoolReference reference) {
        String key = normalize(rawKey);
        if (key.isEmpty()) {
            return;
        }
        poolReferences.computeIfAbsent(key, ignored -> new ArrayList<>()).add(reference);
        if (missingPools.contains(key)) {
            reportMissingPool(key, reference);
            return;
        }
        if (!processedPools.contains(key) && !pendingPools.contains(key)) {
            pendingPools.addLast(key);
        }
    }

    private void processPool(String key) {
        if (!processedPools.add(key)) {
            return;
        }
        IrisJigsawPool pool = resolver.loadPool(key);
        if (pool == null) {
            missingPools.add(key);
            for (PoolReference reference : poolReferences.getOrDefault(key, List.of())) {
                reportMissingPool(key, reference);
            }
            return;
        }
        graph.pools().put(key, pool);
        scanPoolEntries(key, pool);
        requestFallback(key, pool);
    }

    private void reportMissingPool(String key, PoolReference reference) {
        diagnostics.add(reference.code(), reference.message(), "missing-pool:" + key + ":" + reference.message());
    }

    private void scanPoolEntries(String key, IrisJigsawPool pool) {
        List<PoolEntryReference> entries = new ArrayList<>();
        poolEntries.put(key, entries);
        KList<IrisJigsawPieceEntry> configuredEntries = pool.getPieces();
        if (configuredEntries != null && !configuredEntries.isEmpty()) {
            for (int index = 0; index < configuredEntries.size(); index++) {
                scanPoolEntry(key, index, configuredEntries.get(index), entries);
            }
            return;
        }
        if (key.equals(normalize(structure.getStartPool()))) {
            diagnostics.add(StructureGraphDiagnostic.Code.EMPTY_START_POOL,
                    "Jigsaw pool '" + key + "' is empty.",
                    "empty-pool:" + key);
        }
    }

    private void requestFallback(String key, IrisJigsawPool pool) {
        String fallback = JigsawPoolSelection.directFallbackKey(pool);
        if (pool.isMandatoryFallback() && fallback.isEmpty()) {
            diagnostics.add(StructureGraphDiagnostic.Code.MISSING_REQUIRED_FALLBACK,
                    "Jigsaw pool '" + key
                            + "' requires a direct fallback but does not declare one.",
                    "pool:required-fallback:" + key);
        }
        if (pool.isMandatoryFallback()
                && structure.resolvedCompatibility() == IrisJigsawCompatibility.VANILLA_PORTABLE) {
            diagnostics.add(StructureGraphDiagnostic.Code.NON_PORTABLE_METADATA,
                    "Jigsaw pool '" + key
                            + "' declares mandatoryFallback, which vanilla jigsaws cannot enforce.",
                    "pool:portable:mandatory-fallback:" + key);
        }
        if (!fallback.isEmpty()) {
            requestPool(fallback, new PoolReference(
                    "Jigsaw pool '" + key + "' references missing fallback pool '" + fallback + "'.",
                    StructureGraphDiagnostic.Code.MISSING_POOL));
        }
    }

    private void scanPoolEntry(String poolKey, int index, IrisJigsawPieceEntry entry,
                               List<PoolEntryReference> entries) {
        if (entry == null) {
            diagnostics.add(StructureGraphDiagnostic.Code.INVALID_POOL_ENTRY,
                    "Jigsaw pool '" + poolKey + "' pieces[" + index + "] is null.",
                    "pool-entry:null:" + poolKey + ":" + index);
            return;
        }

        String pieceKey = normalize(entry.getPiece());
        PoolEntryReference entryReference = new PoolEntryReference(
                poolKey, index, pieceKey, entry.getWeight(), entry.getChance(), entry.isEmpty());
        entries.add(entryReference);
        if (entry.getWeight() <= 0) {
            diagnostics.add(StructureGraphDiagnostic.Code.INVALID_WEIGHT,
                    "Jigsaw pool '" + poolKey + "' pieces[" + index + "] has non-positive weight "
                            + entry.getWeight() + ".",
                    "pool-entry:weight:" + poolKey + ":" + index);
        }
        if (!Double.isFinite(entry.getChance()) || entry.getChance() < 0D || entry.getChance() > 1D) {
            diagnostics.add(StructureGraphDiagnostic.Code.INVALID_CHANCE,
                    "Jigsaw pool '" + poolKey + "' pieces[" + index + "] has chance "
                            + entry.getChance() + "; it must be finite and within 0..1.",
                    "pool-entry:chance:" + poolKey + ":" + index);
        }
        if (entry.getChance() != 1D
                && structure.resolvedCompatibility() == IrisJigsawCompatibility.VANILLA_PORTABLE) {
            diagnostics.add(StructureGraphDiagnostic.Code.NON_PORTABLE_METADATA,
                    "Jigsaw pool '" + poolKey + "' pieces[" + index
                            + "] declares an Iris chance gate in a VANILLA_PORTABLE graph.",
                    "pool-entry:portable-chance:" + poolKey + ":" + index);
        }
        if (entry.isEmpty()) {
            if (!pieceKey.isEmpty()) {
                diagnostics.add(StructureGraphDiagnostic.Code.INVALID_POOL_ENTRY,
                        "Jigsaw pool '" + poolKey + "' pieces[" + index
                                + "] declares both empty=true and a piece.",
                        "pool-entry:ambiguous-empty:" + poolKey + ":" + index);
            }
            return;
        }
        if (pieceKey.isEmpty()) {
            diagnostics.add(StructureGraphDiagnostic.Code.MISSING_PIECE,
                    "Jigsaw pool '" + poolKey + "' pieces[" + index + "] does not declare a piece.",
                    "pool-entry:piece-empty:" + poolKey + ":" + index);
            return;
        }
        loadPiece(pieceKey, "Jigsaw pool '" + poolKey + "' pieces[" + index
                + "] references missing piece '" + pieceKey + "'.");
    }

    private void loadPiece(String key, String missingMessage) {
        if (missingPieces.contains(key)) {
            diagnostics.add(StructureGraphDiagnostic.Code.MISSING_PIECE, missingMessage,
                    "missing-piece:" + key + ":" + missingMessage);
            return;
        }
        if (!attemptedPieces.add(key)) {
            return;
        }
        IrisJigsawPiece piece = resolver.loadPiece(key);
        if (piece == null) {
            missingPieces.add(key);
            diagnostics.add(StructureGraphDiagnostic.Code.MISSING_PIECE, missingMessage,
                    "missing-piece:" + key + ":" + missingMessage);
            return;
        }
        graph.pieces().put(key, piece);
        IrisObject object = loadPieceObject(key, piece);
        metadataRules.validatePieceMetadata(key, piece);
        scanConnectors(key, piece, object);
    }

    private IrisObject loadPieceObject(String pieceKey, IrisJigsawPiece piece) {
        String objectKey = normalize(piece.getObject());
        pieceObjects.put(pieceKey, objectKey);
        if (objectKey.isEmpty()) {
            diagnostics.add(StructureGraphDiagnostic.Code.MISSING_OBJECT,
                    "Jigsaw piece '" + pieceKey + "' does not declare an object.",
                    "piece-object:empty:" + pieceKey);
            return null;
        }
        if (missingObjects.contains(objectKey)) {
            diagnostics.add(StructureGraphDiagnostic.Code.MISSING_OBJECT,
                    "Jigsaw piece '" + pieceKey + "' references missing object '" + objectKey + "'.",
                    "missing-object:" + objectKey + ":" + pieceKey);
            return null;
        }
        if (!attemptedObjects.add(objectKey)) {
            return graph.objects().get(objectKey);
        }

        IrisObject object = resolver.loadObject(objectKey);
        if (object == null) {
            missingObjects.add(objectKey);
            diagnostics.add(StructureGraphDiagnostic.Code.MISSING_OBJECT,
                    "Jigsaw piece '" + pieceKey + "' references missing object '" + objectKey + "'.",
                    "missing-object:" + objectKey + ":" + pieceKey);
            return null;
        }
        graph.objects().put(objectKey, object);
        if (object.getW() < 1 || object.getH() < 1 || object.getD() < 1) {
            diagnostics.add(StructureGraphDiagnostic.Code.INVALID_OBJECT_BOUNDS,
                    "Object '" + objectKey + "' used by jigsaw piece '" + pieceKey
                            + "' has invalid dimensions " + object.getW() + "x" + object.getH() + "x"
                            + object.getD() + ".",
                    "object-bounds:" + objectKey);
        }
        return object;
    }

    private void scanConnectors(String pieceKey, IrisJigsawPiece piece, IrisObject object) {
        List<ConnectorReference> references = new ArrayList<>();
        pieceConnectors.put(pieceKey, references);
        KList<IrisJigsawConnector> connectors = piece.getConnectors();
        if (connectors == null) {
            diagnostics.add(StructureGraphDiagnostic.Code.INVALID_CONNECTOR,
                    "Jigsaw piece '" + pieceKey + "' declares a null connector list.",
                    "connector-list:null:" + pieceKey);
            return;
        }
        for (int index = 0; index < connectors.size(); index++) {
            IrisJigsawConnector connector = connectors.get(index);
            if (connector == null) {
                diagnostics.add(StructureGraphDiagnostic.Code.INVALID_CONNECTOR,
                        "Jigsaw piece '" + pieceKey + "' connectors[" + index + "] is null.",
                        "connector:null:" + pieceKey + ":" + index);
                continue;
            }
            ConnectorReference reference = connectorRules.validate(pieceKey, index, connector, object);
            requestConnectorPool(pieceKey, index, connector);
            references.add(reference);
        }
    }

    private void requestConnectorPool(String pieceKey, int index, IrisJigsawConnector connector) {
        String poolKey = normalize(connector.getPool());
        if (poolKey.isEmpty()) {
            diagnostics.add(StructureGraphDiagnostic.Code.MISSING_CONNECTOR_POOL,
                    "Jigsaw piece '" + pieceKey + "' connectors[" + index
                            + "] does not declare a target pool.",
                    "connector:pool-empty:" + pieceKey + ":" + index);
            return;
        }
        requestPool(poolKey, new PoolReference(
                "Jigsaw piece '" + pieceKey + "' connectors[" + index
                        + "] references missing pool '" + poolKey + "'.",
                StructureGraphDiagnostic.Code.MISSING_POOL));
    }

    private String structureKey() {
        return StructureGraphKeys.structureKey(structure);
    }

    /** Who references a pool, so a missing pool is reported once per referencing site. */
    private record PoolReference(String message, StructureGraphDiagnostic.Code code) {
    }
}
