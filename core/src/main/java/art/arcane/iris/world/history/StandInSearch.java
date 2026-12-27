/*
 * Iris is a World Generator for Minecraft Servers
 * Copyright (c) 2026 Arcane Arts (Volmit Software)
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

package art.arcane.iris.world.history;

import art.arcane.iris.generation.cache.Cache;
import art.arcane.iris.generation.mantle.IrisStructureComponent;
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.pack.value.IrisPosition;
import art.arcane.iris.structure.placement.IrisStructureLocator;
import art.arcane.volmlib.nativelib.terrain.structure.StructureStagePolicy.StandIn;
import art.arcane.volmlib.nativelib.terrain.structure.StructureStagePolicy.StandInPart;
import art.arcane.volmlib.nativelib.terrain.structure.StructureStagePolicy.StandInRequest;
import art.arcane.volmlib.util.mantle.flag.ReservedFlag;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/** Answers what Minecraft asks for one of its structures with the structure of the pack that stands in for it. */
public final class StandInSearch {
    /** Minecraft waits on the server thread, which Paper reports as stuck after ten seconds. */
    private static final long LIMIT_MILLIS = 8_000L;

    private StandInSearch() {
    }

    /** The nearest one; null when there is none within reach. */
    public static StandIn nearest(Engine engine, StandInRequest request) {
        GenerationHistory history = GenerationSemanticQueries.history(engine).orElse(null);
        Set<Long> mapped = request.unexplored() ? engine.getEngineData().getMapped() : Set.of();
        IrisStructureLocator.StandIn found = IrisStructureLocator.locateStandIn(engine, request.keys(), request.x(), request.z(),
                request.radius(), request.nearerThan(),
                (chunkX, chunkZ) -> !mapped.contains(Cache.key(chunkX, chunkZ)) && isPlannedByThisPack(engine, history, chunkX, chunkZ),
                (structures, chunks) -> recorded(history, structures, request, chunks, mapped), LIMIT_MILLIS);
        if (found == null) {
            return null;
        }
        if (request.unexplored()) {
            mapped.add(Cache.key(found.chunkX(), found.chunkZ()));
        }
        return new StandIn(found.key(), found.goal().getX(), found.goal().getY(), found.goal().getZ());
    }

    /** What a chunk has of the structures that stand in for one of the game's. */
    public static List<StandInPart> inChunk(Engine engine, int chunkX, int chunkZ) {
        return engine.getMantle().getRegisteredComponents().get(ReservedFlag.JIGSAW) instanceof IrisStructureComponent structures
                ? structures.standInsAt(chunkX, chunkZ) : List.of();
    }

    /** False in land of an older pack, and where the chunk is generated and nothing starts in it. */
    private static boolean isPlannedByThisPack(Engine engine, GenerationHistory history, int chunkX, int chunkZ) {
        return engine.getComplex().allowsNewGenerationChunk(chunkX, chunkZ) && (history == null || history.isActiveUnowned(chunkX, chunkZ)
                && history.semantics(chunkX, chunkZ).filter(chunk -> chunk.sealed() && chunk.structures().isEmpty()).isEmpty());
    }

    private static List<IrisStructureLocator.OlderStart> recorded(GenerationHistory history, Set<String> structures, StandInRequest request,
                                                                  int chunks, Set<Long> mapped) {
        List<IrisStructureLocator.OlderStart> starts = new ArrayList<>();
        if (history == null || history.manifest().activations().size() < 2) {
            return starts;
        }
        ChunkGenerationSemantics.BlockPosition origin = new ChunkGenerationSemantics.BlockPosition(request.x(), 0, request.z());
        for (String structure : structures) {
            history.findRecorded(GenerationSemanticIndex.Query.acrossActivations(GenerationSemanticIndex.SemanticKind.STRUCTURE, structure, origin, chunks),
                    chunk -> !history.isActiveUnowned(chunk.chunkX(), chunk.chunkZ()) && !mapped.contains(Cache.key(chunk.chunkX(), chunk.chunkZ()))
            ).ifPresent(match -> {
                ChunkGenerationSemantics.BlockPosition position = match.exactPosition().orElseThrow();
                starts.add(new IrisStructureLocator.OlderStart(structure, match.chunk().chunkX(), match.chunk().chunkZ(),
                        new IrisPosition(position.x(), position.y(), position.z())));
            });
        }
        return starts;
    }
}
