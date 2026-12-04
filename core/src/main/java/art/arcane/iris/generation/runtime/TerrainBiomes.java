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
import art.arcane.iris.generation.terrain.InferredType;
import art.arcane.iris.generation.terrain.IrisRegion;
import art.arcane.volmlib.util.stream.ProceduralStream;

/**
 * The biome reads that sampling terrain noise bounds needs: which biome stands where, and how it was picked.
 */
interface TerrainBiomes {
    ProceduralStream<IrisBiome> baseBiomes();

    IrisRegion region(double x, double z);

    InferredType baseType(IrisRegion region, double x, double z);

    IrisBiome pickedBiome(IrisRegion region, InferredType type, double x, double z);

    IrisBiome implode(IrisBiome biome, double x, double z);

    /** The Studio focus or biome buffet biome at a spot. */
    IrisBiome focusedBiome(double x, double z);
}
