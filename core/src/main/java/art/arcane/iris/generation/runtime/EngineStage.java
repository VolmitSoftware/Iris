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

package art.arcane.iris.generation.runtime;

import art.arcane.volmlib.nativelib.terrain.NativeBiome;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import art.arcane.iris.generation.context.ChunkContext;
import art.arcane.volmlib.util.documentation.BlockCoordinates;
import art.arcane.volmlib.util.hunk.Hunk;

public interface EngineStage {
    @BlockCoordinates
    void generate(int x, int z, Hunk<NativeBlockState> blocks, Hunk<NativeBiome> biomes, boolean multicore, ChunkContext context);

    /** The work with its time counted by {@link GenerationMeter}. */
    static EngineStage counted(GenerationMeter.Stage stage, EngineStage work) {
        return !GenerationMeter.ENABLED ? work : (x, z, blocks, biomes, multicore, context) -> {
            try (GenerationMeter.Section ignored = GenerationMeter.stage(stage, x >> 4, z >> 4)) {
                work.generate(x, z, blocks, biomes, multicore, context);
            }
        };
    }

    default void close() {
        if (this instanceof EngineComponent c) {
            c.close();
        }
    }
}
