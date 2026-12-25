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

package art.arcane.iris.studio.map.components;

import art.arcane.iris.generation.hydrology.query.HydrologyFeatureType;
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.generation.runtime.IrisEngine;
import art.arcane.iris.world.history.ChunkGenerationSemantics;
import art.arcane.iris.world.history.GenerationHistory;
import art.arcane.iris.world.history.GenerationHistoryRuntimeRouter;

import java.util.ArrayList;
import java.util.List;

/**
 * The cave pools of generated chunks. They form in carved caves, so no water plan knows them.
 */
final class RecordedCavePools {
    private RecordedCavePools() {
    }

    static List<ChunkGenerationSemantics.BlockPosition> in(Engine engine, int minimumChunkX, int minimumChunkZ, int maximumChunkX,
                                                           int maximumChunkZ) {
        GenerationHistory history = history(engine);
        List<ChunkGenerationSemantics.BlockPosition> pools = new ArrayList<>();
        if (history == null) {
            return pools;
        }
        for (int chunkZ = minimumChunkZ; chunkZ <= maximumChunkZ; chunkZ++) {
            for (int chunkX = minimumChunkX; chunkX <= maximumChunkX; chunkX++) {
                history.semantics(chunkX, chunkZ).ifPresent(semantics -> semantics.riverFeatures().stream()
                        .filter(occurrence -> occurrence.type() == HydrologyFeatureType.CAVE_POOL)
                        .forEach(occurrence -> pools.add(occurrence.position())));
            }
        }
        return pools;
    }

    /** Moves whenever a chunk records or drops water. */
    static long revision(Engine engine) {
        GenerationHistory history = history(engine);
        return history == null ? 0L : history.riverRevision();
    }

    private static GenerationHistory history(Engine engine) {
        return engine instanceof IrisEngine irisEngine
                ? irisEngine.getGenerationHistoryRuntimeRouter().map(GenerationHistoryRuntimeRouter::history).orElse(null)
                : null;
    }
}
