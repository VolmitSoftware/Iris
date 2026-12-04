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

import art.arcane.iris.pack.value.IrisPosition;
import art.arcane.iris.structure.graph.StructureGraphClosure.OrientedConnector;
import art.arcane.iris.structure.graph.StructureGraphClosure.PoolEntryReference;
import art.arcane.iris.structure.graph.StructureGraphReachability.ReachableConnectorKey;
import art.arcane.iris.structure.jigsaw.IrisJigsawMode;
import art.arcane.iris.structure.jigsaw.IrisJigsawPiece;
import art.arcane.iris.structure.jigsaw.IrisJigsawPieceRules;
import art.arcane.iris.structure.jigsaw.IrisJigsawPool;
import art.arcane.iris.structure.object.IrisObject;
import art.arcane.iris.structure.placement.IrisStructure;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static art.arcane.iris.structure.graph.StructureGraphKeys.normalize;
import static art.arcane.iris.structure.graph.StructureGraphKeys.themeLabel;
import static art.arcane.iris.structure.graph.StructureGraphLimits.ASSEMBLY_PIECE_CAP;

/**
 * Checks that what the reachability walk found can actually assemble: reachable planar pieces fit their
 * workcells, minimum placement rules can be met, and every reachable connector that must be capped has a
 * compatible terminal piece in its fallback pool.
 */
final class StructureGraphFeasibility {
    private final StructureGraphClosure closure;
    private final StructureGraphReachability reachability;
    private final StructureGraphDiagnosticLog diagnostics;

    StructureGraphFeasibility(StructureGraphClosure closure, StructureGraphReachability reachability,
                              StructureGraphDiagnosticLog diagnostics) {
        this.closure = closure;
        this.reachability = reachability;
        this.diagnostics = diagnostics;
    }

    void validate() {
        validatePlanarReachableObjects();
        validateRuleFeasibility();
        validateRequiredCaps();
    }

    private void validatePlanarReachableObjects() {
        if (closure.structure().resolvedMode() != IrisJigsawMode.PLANAR_JIGSAW
                || closure.planarWorkcells().isEmpty()) {
            return;
        }
        for (String pieceKey : closure.graph().reachablePieces()) {
            IrisJigsawPiece piece = closure.graph().pieces().get(pieceKey);
            String objectKey = closure.objectKeyOf(pieceKey);
            IrisObject object = closure.graph().objects().get(objectKey);
            if (piece == null || object == null) {
                continue;
            }
            PlanarJigsawWorkcellResolver.ResolvedWorkcell workcell =
                    PlanarJigsawWorkcellResolver.workcell(closure.planarWorkcells(), piece);
            IrisPosition dimensions = PlanarJigsawWorkcellResolver.canonicalDimensions(piece, object);
            if (workcell.contains(dimensions)) {
                continue;
            }
            diagnostics.add(StructureGraphDiagnostic.Code.INVALID_PLANAR_OBJECT_SIZE,
                    "Object '" + objectKey + "' used by reachable planar piece '" + pieceKey
                            + "' is " + object.getW() + "x" + object.getH() + "x" + object.getD()
                            + " and canonically occupies " + dimensions.getX() + "x" + dimensions.getY()
                            + "x" + dimensions.getZ() + "; it does not fit " + workcell.archetype()
                            + " workcell " + workcell.width() + "x" + workcell.height() + "x"
                            + workcell.depth() + ".",
                    "object:planar-size:" + pieceKey);
        }
    }

    private void validateRuleFeasibility() {
        for (String theme : closure.themes()) {
            int minimumTotal = 0;
            Set<String> reachable = reachability.piecesReachableFor(theme);
            for (Map.Entry<String, IrisJigsawPiece> entry : closure.graph().pieces().entrySet()) {
                String pieceKey = entry.getKey();
                IrisJigsawPiece piece = entry.getValue();
                if (!closure.pieceEnabled(pieceKey) || !piece.supportsTheme(theme)) {
                    continue;
                }
                IrisJigsawPieceRules rules = piece.resolvedRules();
                if (rules.getMinimumPlacements() <= 0) {
                    continue;
                }
                minimumTotal = Math.addExact(minimumTotal, rules.getMinimumPlacements());
                reportUnsatisfiableMinimum(pieceKey, rules, theme, reachable.contains(pieceKey));
            }
            if (minimumTotal > ASSEMBLY_PIECE_CAP) {
                diagnostics.add(StructureGraphDiagnostic.Code.UNSATISFIABLE_PIECE_RULE,
                        "Structure '" + StructureGraphKeys.structureKey(closure.structure()) + "' requires "
                                + minimumTotal + " minimum piece placements for theme '" + themeLabel(theme)
                                + "', exceeding the " + ASSEMBLY_PIECE_CAP + "-piece safety cap.",
                        "structure:minimum-total:" + theme);
            }
        }
    }

    private void reportUnsatisfiableMinimum(String pieceKey, IrisJigsawPieceRules rules, String theme,
                                            boolean reachable) {
        if (!reachable) {
            diagnostics.add(StructureGraphDiagnostic.Code.UNSATISFIABLE_PIECE_RULE,
                    "Jigsaw piece '" + pieceKey + "' requires at least "
                            + rules.getMinimumPlacements() + " placement(s) for theme '"
                            + themeLabel(theme) + "' but is not reachable for that theme.",
                    "piece:minimum:unreachable:" + pieceKey + ":" + theme);
        }
        if (rules.getMinimumDepth() > closure.depthBoundary()) {
            diagnostics.add(StructureGraphDiagnostic.Code.UNSATISFIABLE_PIECE_RULE,
                    "Jigsaw piece '" + pieceKey + "' requires placement for theme '"
                            + themeLabel(theme) + "' but its minimumDepth "
                            + rules.getMinimumDepth() + " exceeds the structure depth boundary.",
                    "piece:minimum:depth:" + pieceKey + ":" + theme);
        }
    }

    private void validateRequiredCaps() {
        IrisStructure structure = closure.structure();
        for (Map.Entry<ReachableConnectorKey, List<OrientedConnector>> active
                : reachability.activeConnectors().entrySet()) {
            ReachableConnectorKey connectorKey = active.getKey();
            List<OrientedConnector> orientations = active.getValue();
            OrientedConnector representative = orientations.getFirst();
            String poolKey = normalize(representative.definition().getPool());
            IrisJigsawPool pool = closure.graph().pools().get(poolKey);
            if (pool == null || !pool.requiresFallback(structure.isRequireCaps())) {
                continue;
            }
            String fallbackKey = JigsawPoolSelection.directFallbackKey(pool);
            if (fallbackKey.isEmpty() || !closure.graph().pools().containsKey(fallbackKey)) {
                diagnostics.add(StructureGraphDiagnostic.Code.MISSING_REQUIRED_FALLBACK,
                        "Reachable connector '" + representative.connector().id()
                                + "' requires a direct fallback from pool '" + poolKey + "'.",
                        "connector:required-fallback:" + connectorKey);
                continue;
            }
            int candidateDepth = Math.min(connectorKey.depth() + 1, closure.depthBoundary());
            if (!hasCompatibleTerminal(fallbackKey, orientations, connectorKey.theme(), candidateDepth)) {
                diagnostics.add(StructureGraphDiagnostic.Code.NO_REQUIRED_TERMINAL,
                        "Direct fallback pool '" + fallbackKey + "' has no compatible positive-chance"
                                + " terminal piece for connector '" + representative.connector().id()
                                + "' and theme '" + themeLabel(connectorKey.theme()) + "'.",
                        "connector:required-terminal:" + connectorKey);
            }
        }
    }

    private boolean hasCompatibleTerminal(String fallbackKey, List<OrientedConnector> orientations, String theme,
                                          int candidateDepth) {
        for (PoolEntryReference entry : closure.entriesOf(fallbackKey)) {
            if (entry.empty() || !closure.entryIsViable(entry, theme, candidateDepth)) {
                continue;
            }
            IrisJigsawPiece piece = closure.graph().pieces().get(entry.pieceKey());
            if (piece != null && piece.resolvedRules().isTerminal()
                    && closure.attachesToAny(orientations, entry.pieceKey())) {
                return true;
            }
        }
        return false;
    }
}
