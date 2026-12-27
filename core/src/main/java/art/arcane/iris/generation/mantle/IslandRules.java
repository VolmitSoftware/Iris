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

package art.arcane.iris.generation.mantle;

import art.arcane.iris.generation.biome.FloatingIslandSample;
import art.arcane.iris.generation.biome.IrisFloatingChildBiomes;
import art.arcane.iris.generation.biome.IslandList;
import art.arcane.iris.generation.runtime.IrisComplex;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.structure.object.IrisObjectPlacement;

import java.util.List;

/**
 * The separated placements of one list of every floating island.
 *
 * @param separated those of all islands of the dimension; the column decides which of them it has
 */
record IslandRules(IslandList list, List<IrisObjectPlacement> separated, IrisComplex complex, IrisData data,
                   FloatingIslandSampleResolver samples) implements ObjectSeparation.ChunkPlacements {
    @Override
    public List<IrisObjectPlacement> at(int chunkX, int chunkZ) {
        return complex.allowsNewGenerationChunk(chunkX, chunkZ) ? separated : List.of();
    }

    @Override
    public boolean allows(int chunkX, int chunkZ, IrisObjectPlacement placement, int x, int z) {
        FloatingIslandSample column = samples.sample(x, z);
        IrisFloatingChildBiomes entry = column == null ? null : list.owner(column);
        return entry != null && list.placements(entry, entry.getRealBiome(samples.parent(x, z), data)).stream().anyMatch(own -> own == placement);
    }
}
