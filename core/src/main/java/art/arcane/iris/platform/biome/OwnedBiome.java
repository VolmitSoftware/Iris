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

package art.arcane.iris.platform.biome;

import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.iris.generation.runtime.DimensionStackContext;
import art.arcane.iris.generation.runtime.DimensionTerrainContext;
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.generation.terrain.IrisDimension;
import art.arcane.iris.pack.loading.IrisData;

import java.util.ArrayList;
import java.util.List;

/** A biome a source can emit, with the dimension and pack that own it. */
public record OwnedBiome(IrisDimension dimension, IrisData data, IrisBiome biome) {
    /** The host dimension's reachable biomes followed by those of every stacked dimension, bottom to top. */
    public static List<OwnedBiome> reachableIn(Engine engine) {
        List<OwnedBiome> biomes = hostReachableIn(engine);
        DimensionStackContext stackContext = engine.getDimensionStackContext();
        if (stackContext == null) {
            return biomes;
        }
        for (DimensionTerrainContext terrainContext : stackContext.getLayersBottomToTop()) {
            if (terrainContext.isSelfReferencing()) {
                continue;
            }
            IrisDimension dimension = terrainContext.getDimension();
            addOwned(biomes, dimension, terrainContext.getData(), dimension.getReachableBiomes(terrainContext));
        }
        return biomes;
    }

    public static List<OwnedBiome> hostReachableIn(Engine engine) {
        IrisDimension hostDimension = engine.getDimension();
        List<OwnedBiome> biomes = new ArrayList<>();
        addOwned(biomes, hostDimension, engine.getData(), hostDimension.getReachableBiomes(engine));
        return biomes;
    }

    /** The vanilla biome keys a non-custom biome writes: its derivative, then its scatter and sky scatter. */
    public List<String> authoredVanillaKeys() {
        List<String> keys = new ArrayList<>();
        keys.add(biome.getDerivativeKey());
        keys.addAll(biome.getBiomeScatter());
        keys.addAll(biome.getBiomeSkyScatter());
        return keys;
    }

    private static void addOwned(List<OwnedBiome> target, IrisDimension dimension, IrisData data,
                                 Iterable<IrisBiome> biomes) {
        for (IrisBiome biome : biomes) {
            if (biome != null) {
                target.add(new OwnedBiome(dimension, data, biome));
            }
        }
    }
}
