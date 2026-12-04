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
import art.arcane.iris.structure.jigsaw.IrisJigsawPiece;
import art.arcane.iris.structure.placement.PlacedStructurePiece;
import art.arcane.iris.structure.placement.StructureAssembler;
import art.arcane.volmlib.util.math.RNG;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

/**
 * Assembles a valid graph at a fixed set of seeds, so the compilation can show what the structure produces and
 * report runtime failures and piece-cap hits before a world ever generates it.
 */
final class StructureGraphAssemblySampler {
    private static final List<Long> ASSEMBLY_SEEDS = List.of(0L, 1L, 2L, 3L, 5L, 8L, 13L, 21L);
    private static final int SAMPLE_ORIGIN_Y = 64;

    private StructureGraphAssemblySampler() {
    }

    static List<StructureGraphAssemblySample> sample(StructureGraphCompilation compilation,
                                                     StructureGraphDiagnosticLog diagnostics) {
        if (compilation.hasErrors()) {
            return List.of();
        }
        List<StructureGraphAssemblySample> samples = new ArrayList<>(ASSEMBLY_SEEDS.size());
        Map<IrisJigsawPiece, String> pieceKeys = new IdentityHashMap<>();
        for (Map.Entry<String, IrisJigsawPiece> entry : compilation.getGraph().getPieces().entrySet()) {
            pieceKeys.put(entry.getValue(), entry.getKey());
        }
        for (long seed : ASSEMBLY_SEEDS) {
            try {
                samples.add(sampleAt(compilation, seed, pieceKeys));
            } catch (RuntimeException exception) {
                diagnostics.add(StructureGraphDiagnostic.Code.ASSEMBLY_RUNTIME_FAILURE,
                        "Runtime assembly sampling failed at seed " + seed + ": "
                                + exception.getClass().getSimpleName() + ": "
                                + failureMessage(exception) + ".",
                        "assembly:runtime:" + seed);
            }
        }
        return samples;
    }

    static void reportPieceCapHits(List<StructureGraphAssemblySample> samples,
                                   StructureGraphDiagnosticLog diagnostics) {
        List<String> cappedSeeds = new ArrayList<>();
        for (StructureGraphAssemblySample sample : samples) {
            if (sample.outcome().pieceCapReached()) {
                cappedSeeds.add(Long.toString(sample.seed()));
            }
        }
        if (!cappedSeeds.isEmpty()) {
            diagnostics.add(StructureGraphDiagnostic.Code.ASSEMBLY_PIECE_CAP_REACHED,
                    "Deterministic structural assembly reached the " + StructureGraphLimits.ASSEMBLY_PIECE_CAP
                            + "-piece safety cap for seeds " + String.join(", ", cappedSeeds) + ".",
                    "assembly:piece-cap");
        }
    }

    private static StructureGraphAssemblySample sampleAt(StructureGraphCompilation compilation, long seed,
                                                         Map<IrisJigsawPiece, String> pieceKeys) {
        StructureAssembler assembler = StructureAssembler.forCompilation(
                compilation, new IrisPosition(0, SAMPLE_ORIGIN_Y, 0));
        StructureAssemblyResult result = assembler.assemble(new RNG(seed));
        List<String> pieces = new ArrayList<>(result.pieces().size());
        for (PlacedStructurePiece placed : result.pieces()) {
            String pieceKey = pieceKeys.get(placed.getPiece());
            pieces.add(pieceKey == null ? "<unknown>" : pieceKey);
        }
        return new StructureGraphAssemblySample(
                seed, new StructureGraphAssemblySample.Outcome(pieces, result.status(), result.detail()));
    }

    private static String failureMessage(RuntimeException exception) {
        return exception.getMessage() == null || exception.getMessage().isBlank()
                ? "no failure detail" : exception.getMessage();
    }
}
