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

import art.arcane.iris.structure.jigsaw.IrisJigsawBranchFailurePolicy;
import art.arcane.iris.structure.jigsaw.IrisJigsawCompatibility;
import art.arcane.iris.structure.jigsaw.IrisJigsawMode;
import art.arcane.iris.structure.jigsaw.IrisJigsawPiece;
import art.arcane.iris.structure.jigsaw.IrisJigsawPieceRules;
import art.arcane.iris.structure.jigsaw.IrisJigsawThemeSet;
import art.arcane.iris.structure.jigsaw.IrisJigsawWorkcellArchetype;
import art.arcane.iris.structure.placement.IrisStructure;
import art.arcane.volmlib.util.collection.KList;

import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

import static art.arcane.iris.structure.graph.StructureGraphKeys.normalize;
import static art.arcane.iris.structure.graph.StructureGraphLimits.ASSEMBLY_PIECE_CAP;
import static art.arcane.iris.structure.graph.StructureGraphLimits.MAX_DEPTH;
import static art.arcane.iris.structure.graph.StructureGraphLimits.MAX_SIZE_CHUNKS;

/**
 * Checks the authored metadata of a structure and its pieces: depth and size limits, planar workcells, theme
 * sets, piece placement rules, and metadata a VANILLA_PORTABLE graph cannot carry.
 */
final class StructureGraphMetadataRules {
    private final IrisStructure structure;
    private final StructureGraphDiagnosticLog diagnostics;

    StructureGraphMetadataRules(IrisStructure structure, StructureGraphDiagnosticLog diagnostics) {
        this.structure = structure;
        this.diagnostics = diagnostics;
    }

    /** Validates the structure-wide settings and returns its planar workcells, empty when it has none. */
    Map<IrisJigsawWorkcellArchetype, PlanarJigsawWorkcellResolver.ResolvedWorkcell> validateStructure() {
        validateThemes();
        if (structure.getMaxDepth() < 1 || structure.getMaxDepth() > MAX_DEPTH) {
            addDiagnostic(StructureGraphDiagnostic.Code.INVALID_MAX_DEPTH,
                    "Structure '" + structureKey() + "' has maxDepth " + structure.getMaxDepth()
                            + "; it must be between 1 and " + MAX_DEPTH + ".",
                    "structure:max-depth");
        }
        if (structure.getMaxSizeChunks() < 1 || structure.getMaxSizeChunks() > MAX_SIZE_CHUNKS) {
            addDiagnostic(StructureGraphDiagnostic.Code.INVALID_MAX_SIZE,
                    "Structure '" + structureKey() + "' has maxSizeChunks " + structure.getMaxSizeChunks()
                            + "; it must be between 1 and " + MAX_SIZE_CHUNKS + ".",
                    "structure:max-size");
        }
        if (structure.resolvedMode() != IrisJigsawMode.PLANAR_JIGSAW) {
            return Map.of();
        }
        try {
            return PlanarJigsawWorkcellResolver.resolve(structure);
        } catch (IllegalArgumentException exception) {
            boolean legacy = structure.getPlanarWorkcells() == null || structure.getPlanarWorkcells().isEmpty();
            addDiagnostic(
                    legacy
                            ? StructureGraphDiagnostic.Code.INVALID_PLANAR_CELL_SIZE
                            : StructureGraphDiagnostic.Code.INVALID_PLANAR_WORKCELL,
                    "Structure '" + structureKey() + "' has invalid planar workcells: "
                            + exception.getMessage() + ".",
                    "structure:planar-workcells");
            return Map.of();
        }
    }

    private void validateThemes() {
        KList<IrisJigsawThemeSet> themeSets = structure.getThemeSets();
        if (themeSets == null) {
            addDiagnostic(StructureGraphDiagnostic.Code.INVALID_THEME,
                    "Structure '" + structureKey() + "' declares a null themeSets list.",
                    "structure:themes:null");
            return;
        }
        Set<String> keys = new LinkedHashSet<>();
        for (int index = 0; index < themeSets.size(); index++) {
            IrisJigsawThemeSet theme = themeSets.get(index);
            if (theme == null) {
                addDiagnostic(StructureGraphDiagnostic.Code.INVALID_THEME,
                        "Structure '" + structureKey() + "' themeSets[" + index + "] is null.",
                        "structure:theme:null:" + index);
                continue;
            }
            String key = normalize(theme.getKey());
            if (key.isEmpty() || !key.equals(theme.getKey())) {
                addDiagnostic(StructureGraphDiagnostic.Code.INVALID_THEME,
                        "Structure '" + structureKey() + "' themeSets[" + index
                                + "] must declare a non-blank, whitespace-normalized key.",
                        "structure:theme:key:" + index);
            } else if (!keys.add(key)) {
                addDiagnostic(StructureGraphDiagnostic.Code.INVALID_THEME,
                        "Structure '" + structureKey() + "' declares duplicate theme key '" + key + "'.",
                        "structure:theme:duplicate:" + key);
            }
            if (theme.getWeight() <= 0) {
                addDiagnostic(StructureGraphDiagnostic.Code.INVALID_WEIGHT,
                        "Structure '" + structureKey() + "' theme '" + key
                                + "' has non-positive weight " + theme.getWeight() + ".",
                        "structure:theme:weight:" + index);
            }
        }
        if (!themeSets.isEmpty()
                && structure.resolvedCompatibility() == IrisJigsawCompatibility.VANILLA_PORTABLE) {
            addDiagnostic(StructureGraphDiagnostic.Code.NON_PORTABLE_METADATA,
                    "Structure '" + structureKey()
                            + "' declares coherent Iris theme sets in a VANILLA_PORTABLE graph.",
                    "structure:portable:themes");
        }
        if (structure.isRequireCaps()
                && structure.resolvedCompatibility() == IrisJigsawCompatibility.VANILLA_PORTABLE) {
            addDiagnostic(StructureGraphDiagnostic.Code.NON_PORTABLE_METADATA,
                    "Structure '" + structureKey()
                            + "' requires physical terminal caps, which vanilla jigsaws cannot enforce.",
                    "structure:portable:require-caps");
        }
        if (structure.resolvedCompatibility() == IrisJigsawCompatibility.VANILLA_PORTABLE
                && structure.resolvedBranchFailurePolicy()
                != IrisJigsawBranchFailurePolicy.TERMINATE_BRANCH) {
            addDiagnostic(StructureGraphDiagnostic.Code.NON_PORTABLE_METADATA,
                    "Structure '" + structureKey()
                            + "' fails unresolved optional connector branches, which vanilla jigsaws terminate.",
                    "structure:portable:branch-failure-policy");
        }
    }

    void validatePieceMetadata(String pieceKey, IrisJigsawPiece piece) {
        KList<String> themes = piece.getThemes();
        if (themes == null) {
            addDiagnostic(StructureGraphDiagnostic.Code.INVALID_THEME,
                    "Jigsaw piece '" + pieceKey + "' declares a null themes list.",
                    "piece:themes:null:" + pieceKey);
        } else {
            Set<String> declaredThemes = declaredThemeKeys();
            Set<String> seenThemes = new LinkedHashSet<>();
            for (int index = 0; index < themes.size(); index++) {
                String configured = themes.get(index);
                String theme = normalize(configured);
                if (theme.isEmpty() || !theme.equals(configured)) {
                    addDiagnostic(StructureGraphDiagnostic.Code.INVALID_THEME,
                            "Jigsaw piece '" + pieceKey + "' themes[" + index
                                    + "] must be non-blank and whitespace-normalized.",
                            "piece:theme:key:" + pieceKey + ":" + index);
                } else if (!seenThemes.add(theme)) {
                    addDiagnostic(StructureGraphDiagnostic.Code.INVALID_THEME,
                            "Jigsaw piece '" + pieceKey + "' declares duplicate theme '" + theme + "'.",
                            "piece:theme:duplicate:" + pieceKey + ":" + theme);
                } else if (!declaredThemes.contains(theme)) {
                    addDiagnostic(StructureGraphDiagnostic.Code.INVALID_THEME,
                            "Jigsaw piece '" + pieceKey + "' references undeclared theme '" + theme + "'.",
                            "piece:theme:undeclared:" + pieceKey + ":" + theme);
                }
            }
        }

        IrisJigsawPieceRules rules = piece.resolvedRules();
        boolean validDepths = rules.getMinimumDepth() >= 0
                && rules.getMaximumDepth() >= rules.getMinimumDepth()
                && rules.getMaximumDepth() <= MAX_DEPTH;
        boolean validPlacements = rules.getMinimumPlacements() >= 0
                && rules.getMaximumPlacements() >= 0
                && rules.getMinimumPlacements() <= ASSEMBLY_PIECE_CAP
                && rules.getMaximumPlacements() <= ASSEMBLY_PIECE_CAP
                && (rules.getMaximumPlacements() == 0
                || rules.getMinimumPlacements() <= rules.getMaximumPlacements());
        if (!validDepths || !validPlacements) {
            addDiagnostic(StructureGraphDiagnostic.Code.INVALID_PIECE_RULE,
                    "Jigsaw piece '" + pieceKey
                            + "' has invalid depth or placement-count rules.",
                    "piece:rules:" + pieceKey);
        }
        if (structure.resolvedCompatibility() == IrisJigsawCompatibility.VANILLA_PORTABLE
                && (themes != null && !themes.isEmpty() || !defaultRules(rules))) {
            addDiagnostic(StructureGraphDiagnostic.Code.NON_PORTABLE_METADATA,
                    "Jigsaw piece '" + pieceKey
                            + "' declares Iris theme or placement rules in a VANILLA_PORTABLE graph.",
                    "piece:portable:metadata:" + pieceKey);
        }
    }

    private Set<String> declaredThemeKeys() {
        Set<String> themes = new LinkedHashSet<>();
        if (structure.getThemeSets() == null) {
            return themes;
        }
        for (IrisJigsawThemeSet theme : structure.getThemeSets()) {
            if (theme != null && !normalize(theme.getKey()).isEmpty()) {
                themes.add(normalize(theme.getKey()));
            }
        }
        return themes;
    }

    private boolean defaultRules(IrisJigsawPieceRules rules) {
        return rules.getMinimumDepth() == 0
                && rules.getMaximumDepth() == MAX_DEPTH
                && rules.getMinimumPlacements() == 0
                && rules.getMaximumPlacements() == 0
                && !rules.isTerminal();
    }

    private void addDiagnostic(StructureGraphDiagnostic.Code code, String message, String deduplicationKey) {
        diagnostics.add(code, message, deduplicationKey);
    }

    private String structureKey() {
        return StructureGraphKeys.structureKey(structure);
    }
}
