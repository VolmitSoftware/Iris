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
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.generation.runtime.IrisComplex;
import art.arcane.iris.generation.terrain.IrisDimension;
import art.arcane.iris.pack.loading.IrisData;

/** The engine reads a biome resolution makes per column; a chunk-scoped source may memoize them. */
public interface BiomeColumns {
    static BiomeColumns of(Engine engine) {
        return new EngineBiomeColumns(engine);
    }

    IrisComplex complex();

    IrisDimension dimension();

    IrisData data();

    DimensionStackContext stackContext();

    int minHeight();

    IrisBiome subterrainBiome(int blockX, int internalY, int blockZ);

    int hostHeight(int blockX, int blockZ);

    IrisBiome hostSurfaceBiome(int blockX, int blockZ);
}
