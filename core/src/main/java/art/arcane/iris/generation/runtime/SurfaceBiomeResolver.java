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

import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.iris.generation.terrain.IrisRegion;
import art.arcane.volmlib.util.stream.ProceduralStream;

/**
 * Moves a column's base biome to the region's land, sea or shore biomes by where its terrain height sits against
 * the fluid surface and the shore band.
 */
record SurfaceBiomeResolver(
        ProceduralStream<IrisBiome> landBiomes,
        ProceduralStream<IrisBiome> seaBiomes,
        ProceduralStream<IrisBiome> shoreBiomes,
        ProceduralStream<Double> shoreSlopes
) {
    IrisBiome resolve(double height, IrisBiome biome, IrisRegion region, double x, double z, double fluidHeight) {
        if (biome == null || region == null) {
            return biome;
        }

        if (height >= fluidHeight - 1 && !biome.isShore()) {
            if (!ShoreBand.above(height, region, x, z, fluidHeight, shoreSlopes)) {
                return convertedOrKept(shoreBiomes.get(x, z), biome);
            }
            if (!biome.isLand()) {
                return landBiomes.get(x, z);
            }
        } else if (!biome.isLand() && ShoreBand.above(height, region, x, z, fluidHeight, shoreSlopes)) {
            return landBiomes.get(x, z);
        }

        if (height < fluidHeight && !biome.isAquatic()) {
            return convertedOrKept(seaBiomes.get(x, z), biome);
        }

        if (height == fluidHeight && !biome.isShore()) {
            return convertedOrKept(shoreBiomes.get(x, z), biome);
        }

        return biome;
    }

    // A null conversion comes from NO_BIOMES: the region lists no biomes of that type, so the column keeps its own.
    private static IrisBiome convertedOrKept(IrisBiome converted, IrisBiome biome) {
        return converted == null ? biome : converted;
    }
}
