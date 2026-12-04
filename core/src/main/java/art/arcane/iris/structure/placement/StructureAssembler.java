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

import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.pack.value.IrisPosition;
import art.arcane.iris.structure.graph.CompiledStructureGraph;
import art.arcane.iris.structure.graph.JigsawPoolSelection;
import art.arcane.iris.structure.graph.PlanarJigsawWorkcellResolver;
import art.arcane.iris.structure.graph.StructureAssemblyResult;
import art.arcane.iris.structure.graph.StructureAssemblyStatus;
import art.arcane.iris.structure.graph.StructureGraphCatalog;
import art.arcane.iris.structure.graph.StructureGraphCompilation;
import art.arcane.iris.structure.graph.StructureGraphCompiler;
import art.arcane.iris.structure.graph.StructureGraphDiagnostic;
import art.arcane.iris.structure.graph.StructureGraphResolver;
import art.arcane.iris.structure.jigsaw.IrisJigsawMode;
import art.arcane.iris.structure.jigsaw.IrisJigsawPiece;
import art.arcane.iris.structure.jigsaw.IrisJigsawPieceEntry;
import art.arcane.iris.structure.jigsaw.IrisJigsawPool;
import art.arcane.iris.structure.jigsaw.IrisJigsawWorkcellArchetype;
import art.arcane.iris.structure.object.IrisObject;
import art.arcane.iris.structure.object.IrisObjectRotation;
import art.arcane.iris.structure.placement.JigsawAttachmentResult.Outcome;
import art.arcane.volmlib.util.math.RNG;

import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Assembles a jigsaw structure from its compiled graph: it places a start piece at the origin, then resolves
 * open connectors breadth first by placement priority until none remain, the hard piece cap is hit, or a
 * connector fails the assembly. The same RNG always assembles the same structure.
 */
public final class StructureAssembler {
    private static final int HARD_PIECE_CAP = 512;
    private static final int MAX_DEPTH = 30;
    private static final int MAX_SIZE_CHUNKS = 32;
    private static final int CHUNK_SIZE_BLOCKS = 16;

    private final CompiledStructureGraph graph;
    private final IrisStructure structure;
    private final IrisPosition origin;
    private final int radius;
    private final JigsawAssemblyContent content;
    private final JigsawPieceGeometry geometry;
    private final JigsawEntrySelector selector;

    private StructureAssembler(AssemblyOptions options) {
        this.graph = options.graph();
        this.structure = options.structure();
        this.origin = options.origin();
        boolean planar = structure.resolvedMode() == IrisJigsawMode.PLANAR_JIGSAW;
        Map<IrisJigsawWorkcellArchetype, PlanarJigsawWorkcellResolver.ResolvedWorkcell> planarWorkcells =
                planar ? PlanarJigsawWorkcellResolver.resolve(structure) : Map.of();
        this.radius = structure.getMaxSizeChunks() >= 1 && structure.getMaxSizeChunks() <= MAX_SIZE_CHUNKS
                ? structure.getMaxSizeChunks() * CHUNK_SIZE_BLOCKS : 0;
        this.content = new JigsawAssemblyContent(options.resolver(), structure.getLoadKey());
        this.geometry = new JigsawPieceGeometry(planar);
        this.selector = new JigsawEntrySelector(content, planar, planarWorkcells);
    }

    public static StructureAssembler forData(IrisData data, IrisStructure structure, IrisPosition origin) {
        IrisData activeData = Objects.requireNonNull(data, "Structure assembly data must not be null");
        IrisStructure activeStructure = Objects.requireNonNull(
                structure, "Structure assembly structure must not be null");
        return forCompilation(StructureGraphCatalog.compile(activeData, activeStructure), origin);
    }

    public static StructureAssembler forResolver(StructureGraphResolver resolver, IrisStructure structure,
                                                  IrisPosition origin) {
        StructureGraphResolver activeResolver = Objects.requireNonNull(
                resolver, "Structure assembly resolver must not be null");
        IrisStructure activeStructure = Objects.requireNonNull(
                structure, "Structure assembly structure must not be null");
        return forCompilation(StructureGraphCompiler.compile(activeStructure, activeResolver), origin);
    }

    public static StructureAssembler forCompilation(StructureGraphCompilation compilation, IrisPosition origin) {
        StructureGraphCompilation activeCompilation = Objects.requireNonNull(
                compilation, "Structure graph compilation must not be null");
        if (activeCompilation.hasErrors()) {
            throw invalidGraph(activeCompilation);
        }
        return new StructureAssembler(new AssemblyOptions(
                StructureGraphResolver.forCompiledGraph(activeCompilation.getGraph()),
                activeCompilation.getGraph(), activeCompilation.getGraph().getStructure(), origin));
    }

    public StructureAssemblyResult assemble(RNG rng) {
        Objects.requireNonNull(rng, "Structure assembly RNG must not be null");
        requireAssemblableLimits();
        IrisJigsawPool startPool = requireStartPool();
        JigsawAssemblyState state = new JigsawAssemblyState(geometry, content);
        String selectedTheme = JigsawPoolSelection.selectTheme(structure, rng);
        StructureAssemblyResult startFailure = placeStart(state, startPool, selectedTheme, rng);
        if (startFailure != null) {
            return startFailure;
        }
        StructureAssemblyResult expansionFailure = expand(state, selectedTheme, rng);
        if (expansionFailure != null) {
            return expansionFailure;
        }
        String unsatisfiedRule = selector.unsatisfiedMinimumPlacement(graph, state.placementCounts(), selectedTheme);
        if (!unsatisfiedRule.isEmpty()) {
            return StructureAssemblyResult.failed(
                    StructureAssemblyStatus.FAILED_RULES, state.placed(), selectedTheme, unsatisfiedRule);
        }
        return StructureAssemblyResult.complete(state.placed(), selectedTheme);
    }

    private void requireAssemblableLimits() {
        if (radius == 0) {
            throw new IllegalStateException("Structure '" + structure.getLoadKey()
                    + "' has maxSizeChunks outside 1.." + MAX_SIZE_CHUNKS);
        }
        if (structure.getMaxDepth() < 1 || structure.getMaxDepth() > MAX_DEPTH) {
            throw new IllegalStateException("Structure '" + structure.getLoadKey()
                    + "' has maxDepth outside 1.." + MAX_DEPTH);
        }
    }

    private IrisJigsawPool requireStartPool() {
        String startPoolKey = JigsawKeys.normalize(structure.getStartPool());
        IrisJigsawPool startPool = content.pool(startPoolKey);
        if (startPool == null || startPool.getPieces() == null || startPool.getPieces().isEmpty()) {
            throw new IllegalStateException("Structure '" + structure.getLoadKey()
                    + "' has no resolvable start pool '" + startPoolKey + "'");
        }
        return startPool;
    }

    /** Places the start piece, or returns the result that ends the assembly before it starts. */
    private StructureAssemblyResult placeStart(JigsawAssemblyState state, IrisJigsawPool startPool,
                                               String selectedTheme, RNG rng) {
        List<IrisJigsawPieceEntry> eligibleStartEntries = selector.eligibleEntries(
                startPool, selectedTheme, 0, state.placementCounts(), true, false);
        if (eligibleStartEntries.isEmpty()) {
            return StructureAssemblyResult.failed(
                    StructureAssemblyStatus.FAILED_RULES,
                    state.placed(),
                    selectedTheme,
                    "The start pool has no entry eligible for theme '" + JigsawEntrySelector.themeLabel(selectedTheme)
                            + "' at depth zero");
        }
        List<IrisJigsawPieceEntry> startEntries = selector.chanceEligibleEntries(eligibleStartEntries, rng);
        if (startEntries.isEmpty()) {
            return StructureAssemblyResult.intentionalEmpty(
                    selectedTheme,
                    "No start-pool membership passed its chance gate");
        }
        IrisJigsawPieceEntry startEntry = selector.weightedPick(startEntries, rng);
        if (startEntry == null) {
            throw new IllegalStateException("Structure '" + structure.getLoadKey()
                    + "' start pool has no positively weighted entry");
        }
        if (startEntry.isEmpty()) {
            return StructureAssemblyResult.intentionalEmpty(
                    selectedTheme,
                    "The selected start-pool membership intentionally produces no structure");
        }
        placeStartPiece(state, JigsawKeys.normalize(startEntry.getPiece()), rng);
        return null;
    }

    private void placeStartPiece(JigsawAssemblyState state, String startPieceKey, RNG rng) {
        IrisJigsawPiece startPiece = content.piece(startPieceKey);
        if (startPiece == null) {
            throw new IllegalStateException("Structure '" + structure.getLoadKey()
                    + "' start pool references missing piece '" + startPieceKey + "'");
        }
        String startObjectKey = JigsawKeys.normalize(startPiece.getObject());
        IrisObject startObject = content.object(startObjectKey);
        if (startObject == null) {
            throw new IllegalStateException("Structure '" + structure.getLoadKey()
                    + "' start piece references missing object '" + startObjectKey + "'");
        }
        if (startPiece.getConnectors() == null) {
            throw new IllegalStateException("Structure '" + structure.getLoadKey()
                    + "' start piece has no connector list");
        }
        IrisObjectRotation startRotation = IrisObjectRotation.of(
                0, JigsawRotations.random(startPiece.isRotatable(), rng), 0);
        PlacedStructurePiece start = geometry.build(
                startPiece, startObject, origin.getX(), origin.getY(), origin.getZ(), startRotation);
        state.place(start, null);
        state.countPlacement(startPieceKey);
        if (!startPiece.resolvedRules().isTerminal()) {
            state.enqueueExpansion(start, startObject, 0, 1, null, 0);
        }
    }

    /** Resolves queued open connectors until none remain, or returns the result that ends the assembly early. */
    private StructureAssemblyResult expand(JigsawAssemblyState state, String selectedTheme, RNG rng) {
        JigsawConnectorAttacher attacher = new JigsawConnectorAttacher(
                structure, content, selector, geometry,
                new JigsawAssemblyBounds(origin.getX(), origin.getZ(), radius), state);
        while (state.hasPendingExpansion()) {
            for (JigsawOpenConnector connector : state.nextExpansion()) {
                if (state.isConsumed(connector)) {
                    continue;
                }
                if (state.placed().size() >= HARD_PIECE_CAP) {
                    return StructureAssemblyResult.failed(
                            StructureAssemblyStatus.HARD_CAP,
                            state.placed(),
                            selectedTheme,
                            "Exceeded the hard piece cap of " + HARD_PIECE_CAP
                                    + " with queued piece expansions unresolved");
                }
                if (connector.depth() > structure.getMaxDepth()) {
                    continue;
                }
                JigsawAttachmentResult attachment = attacher.attach(
                        requireConnectorPool(connector), connector, selectedTheme, rng);
                if (attachment.outcome() != Outcome.TERMINATED) {
                    state.consume(connector.sourcePiece(), connector.sourceConnector());
                }
                if (attachment.outcome() == Outcome.FAILED) {
                    return StructureAssemblyResult.failed(
                            StructureAssemblyStatus.FAILED_UNCAPPED, state.placed(), selectedTheme, attachment.detail());
                }
            }
        }
        return null;
    }

    private IrisJigsawPool requireConnectorPool(JigsawOpenConnector connector) {
        IrisJigsawPool pool = content.pool(connector.pool());
        if (pool == null) {
            throw new IllegalStateException("Structure '" + structure.getLoadKey()
                    + "' references missing connector pool '" + connector.pool() + "'");
        }
        return pool;
    }

    private static IllegalStateException invalidGraph(StructureGraphCompilation compilation) {
        String structureKey = compilation.getGraph().getStructureKey();
        StringBuilder detail = new StringBuilder();
        for (StructureGraphDiagnostic diagnostic : compilation.getDiagnostics()) {
            if (diagnostic.severity() != StructureGraphDiagnostic.Severity.ERROR) {
                continue;
            }
            if (!detail.isEmpty()) {
                detail.append("; ");
            }
            detail.append(diagnostic.message());
        }
        return new IllegalStateException("Structure '" + structureKey
                + "' assembly rejected its invalid graph: " + detail);
    }

    private record AssemblyOptions(StructureGraphResolver resolver, CompiledStructureGraph graph,
                                   IrisStructure structure,
                                   IrisPosition origin) {
        private AssemblyOptions {
            Objects.requireNonNull(resolver, "Structure assembly resolver must not be null");
            Objects.requireNonNull(graph, "Compiled structure graph must not be null");
            Objects.requireNonNull(structure, "Structure assembly structure must not be null");
            Objects.requireNonNull(origin, "Structure assembly origin must not be null");
        }
    }
}
