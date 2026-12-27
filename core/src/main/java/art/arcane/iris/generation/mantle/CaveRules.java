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

import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.iris.generation.decoration.ObjectHost;
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.generation.runtime.IrisComplex;
import art.arcane.iris.generation.terrain.IrisRegion;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.structure.object.IrisObjectPlacement;

import java.util.ArrayList;
import java.util.List;

/** The separated cave placements of every chunk. */
record CaveRules(Engine engine, IrisComplex complex, IrisData data) implements ObjectSeparation.ChunkPlacements {
    @Override
    public List<IrisObjectPlacement> at(int chunkX, int chunkZ) {
        List<IrisObjectPlacement> placements = new ArrayList<>();
        if (!complex.allowsNewGenerationChunk(chunkX, chunkZ)) {
            return placements;
        }
        for (ObjectSide side : ObjectSide.of(complex.getLand(), chunkX, chunkZ)) {
            if (side.isLand()) {
                continue;
            }
            IrisBiome surfaceBiome = complex.getTrueBiomeStream().get(side.x(), side.z());
            IrisRegion region = complex.getRegionStream().get(side.x(), side.z());
            List<CaveObjectHosts.Host> caveHosts = CaveObjectHosts.resolve(engine, surfaceBiome, region, chunkX, chunkZ);
            for (PlacementList list : PlacementList.values()) {
                for (CaveObjectHosts.Host host : list.caves(surfaceBiome, caveHosts)) {
                    add(placements, list, host.biome());
                }
                add(placements, list, region);
            }
        }
        return placements;
    }

    private void add(List<IrisObjectPlacement> placements, PlacementList list, ObjectHost host) {
        for (IrisObjectPlacement placement : list.carving(host)) {
            if (placement.isSeparated() && !placement.isCompatExcluded(data)) {
                placements.add(placement);
            }
        }
    }
}
