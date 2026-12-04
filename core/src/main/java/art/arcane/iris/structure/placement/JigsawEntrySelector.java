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

import art.arcane.iris.structure.graph.CompiledStructureGraph;
import art.arcane.iris.structure.graph.JigsawPoolSelection;
import art.arcane.iris.structure.graph.PlanarJigsawWorkcellResolver;
import art.arcane.iris.structure.jigsaw.IrisJigsawPiece;
import art.arcane.iris.structure.jigsaw.IrisJigsawPieceEntry;
import art.arcane.iris.structure.jigsaw.IrisJigsawPool;
import art.arcane.iris.structure.jigsaw.IrisJigsawWorkcellArchetype;
import art.arcane.volmlib.util.collection.KList;
import art.arcane.volmlib.util.math.RNG;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Chooses pool entries for an assembly: which entries the theme, depth and placement rules allow, which pass
 * their chance roll, and the weighted order to try them in. Pieces still short of their minimum placements
 * take precedence over the rest of a pool.
 */
final class JigsawEntrySelector {
    private final JigsawAssemblyContent content;
    private final boolean planar;
    private final Map<IrisJigsawWorkcellArchetype, PlanarJigsawWorkcellResolver.ResolvedWorkcell> planarWorkcells;

    JigsawEntrySelector(JigsawAssemblyContent content, boolean planar,
                        Map<IrisJigsawWorkcellArchetype, PlanarJigsawWorkcellResolver.ResolvedWorkcell> planarWorkcells) {
        this.content = content;
        this.planar = planar;
        this.planarWorkcells = planarWorkcells;
    }

    List<IrisJigsawPieceEntry> eligibleEntries(IrisJigsawPool pool, String selectedTheme, int depth,
                                               Map<String, Integer> placementCounts,
                                               boolean allowEmpty, boolean terminalOnly) {
        if (pool.getPieces() == null) {
            throw content.failure("pool has no piece list");
        }
        // A pool the version-content gate excluded has nothing left to place: treat it as empty so the branch
        // terminates or falls back, instead of failing the whole assembly.
        if (pool.isCompatExcluded()) {
            return List.of();
        }
        List<IrisJigsawPieceEntry> eligible = new ArrayList<>();
        List<IrisJigsawPieceEntry> required = new ArrayList<>();
        for (IrisJigsawPieceEntry entry : pool.getPieces()) {
            if (entry == null || entry.getWeight() <= 0) {
                throw content.failure("pool contains a null or non-positive weighted entry");
            }
            if (entry.isEmpty()) {
                if (allowEmpty) {
                    eligible.add(entry);
                }
                continue;
            }
            String pieceKey = JigsawKeys.normalize(entry.getPiece());
            IrisJigsawPiece piece = content.requireEntryPiece(pieceKey);
            int placements = placementCounts.getOrDefault(pieceKey, 0);
            if (!pieceEligible(piece, selectedTheme, depth, placements, terminalOnly)) {
                continue;
            }
            eligible.add(entry);
            if (JigsawPoolSelection.needsMinimumPlacement(piece, placements)) {
                required.add(entry);
            }
        }
        return required.isEmpty() ? eligible : required;
    }

    List<IrisJigsawPieceEntry> chanceEligibleEntries(List<IrisJigsawPieceEntry> entries, RNG rng) {
        List<IrisJigsawPieceEntry> eligible = new ArrayList<>(entries.size());
        for (IrisJigsawPieceEntry entry : entries) {
            if (JigsawPoolSelection.passesChance(entry, rng)) {
                eligible.add(entry);
            }
        }
        return eligible;
    }

    /** One entry by weight, or null when no entry carries weight. */
    IrisJigsawPieceEntry weightedPick(List<IrisJigsawPieceEntry> entries, RNG rng) {
        long total = totalWeight(entries);
        if (total <= 0) {
            return null;
        }
        long target = rng.nextLong(total);
        for (IrisJigsawPieceEntry entry : entries) {
            target -= entry.getWeight();
            if (target < 0) {
                return entry;
            }
        }
        return null;
    }

    /** The eligible entries that pass their chance roll, ordered by repeated weighted draws without replacement. */
    KList<IrisJigsawPieceEntry> weightedOrder(IrisJigsawPool pool, String selectedTheme, int depth,
                                              Map<String, Integer> placementCounts,
                                              boolean allowEmpty, boolean terminalOnly, RNG rng) {
        List<IrisJigsawPieceEntry> eligible = eligibleEntries(
                pool, selectedTheme, depth, placementCounts, allowEmpty, terminalOnly);
        KList<IrisJigsawPieceEntry> remaining = new KList<>(chanceEligibleEntries(eligible, rng));
        KList<IrisJigsawPieceEntry> order = new KList<>();
        while (!remaining.isEmpty()) {
            long target = rng.nextLong(totalWeight(remaining));
            int index = 0;
            for (int i = 0; i < remaining.size(); i++) {
                target -= remaining.get(i).getWeight();
                if (target < 0) {
                    index = i;
                    break;
                }
            }
            order.add(remaining.remove(index));
        }
        return order;
    }

    /** The first piece the selected theme enables that was placed fewer times than its minimum, as a message. */
    String unsatisfiedMinimumPlacement(CompiledStructureGraph graph, Map<String, Integer> placementCounts,
                                       String selectedTheme) {
        for (Map.Entry<String, IrisJigsawPiece> entry : graph.getPieces().entrySet()) {
            IrisJigsawPiece piece = entry.getValue();
            if (!pieceEnabled(piece) || !piece.supportsTheme(selectedTheme)) {
                continue;
            }
            int actual = placementCounts.getOrDefault(entry.getKey(), 0);
            int minimum = piece.resolvedRules().getMinimumPlacements();
            if (actual < minimum) {
                return "Piece '" + entry.getKey() + "' requires at least " + minimum
                        + " placement(s) for theme '" + themeLabel(selectedTheme)
                        + "' but assembled " + actual;
            }
        }
        return "";
    }

    static String themeLabel(String selectedTheme) {
        return selectedTheme == null || selectedTheme.isBlank() ? "<unthemed>" : selectedTheme;
    }

    private boolean pieceEligible(IrisJigsawPiece piece, String selectedTheme, int depth, int placements,
                                  boolean terminalOnly) {
        return !piece.isCompatExcluded()
                && pieceEnabled(piece)
                && (!terminalOnly || piece.resolvedRules().isTerminal())
                && JigsawPoolSelection.pieceEligible(piece, selectedTheme, depth, placements);
    }

    private boolean pieceEnabled(IrisJigsawPiece piece) {
        return !planar || PlanarJigsawWorkcellResolver.workcell(planarWorkcells, piece).enabled();
    }

    private static long totalWeight(List<IrisJigsawPieceEntry> entries) {
        long total = 0L;
        for (IrisJigsawPieceEntry entry : entries) {
            total += entry.getWeight();
        }
        return total;
    }
}
