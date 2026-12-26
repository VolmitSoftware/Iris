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

package art.arcane.iris.generation.runtime;

import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.iris.generation.noise.NoiseRuntime;
import art.arcane.iris.generation.terrain.InferredType;
import art.arcane.iris.generation.terrain.IrisRegion;
import art.arcane.iris.generation.terrain.TerrainFiles;
import art.arcane.volmlib.util.stream.ProceduralStream;

import java.util.List;

/** The biomes that need more than the noise of their column: those of caves and coasts, before rivers. */
public final class BaseSurface {
    private static final List<InferredType> TYPES = List.of(InferredType.SHORE, InferredType.CAVE);

    private final BaseBiomes biomes;
    private final BiomeLayout layout;

    public BaseSurface(BaseNoise noise, BaseBiomes biomes, TerrainFiles files, NoiseRuntime runtime) {
        this.biomes = biomes;
        layout = new BiomeLayout(new BiomeLayout.Source(biomes.withBare(files), runtime, noise.seeds, noise.biomes), biomes.regions, TYPES);
    }

    /** What the shore list of the region has here, before its children; null when the list is empty. */
    public IrisBiome shore(BaseBiomes.Places places, int x, int z) {
        return layout.regions().stream(places.region(x, z), InferredType.SHORE).get(x, z);
    }

    /** The biome of the caves below a column. It has no key when the region lists none. */
    public IrisBiome cave(BaseBiomes.Places places, int x, int z) {
        return layout.implode(layout.regions().stream(places.region(x, z), InferredType.CAVE).get(x, z), x, z);
    }

    /** The biome of a column whose height above the bottom of the dimension is known. */
    public IrisBiome surface(BaseBiomes.Places places, BaseGround ground, int x, int z, double height) {
        IrisBiome base = places.biome(x, z);
        if (biomes.focus != null) {
            return base;
        }
        IrisRegion region = places.region(x, z);
        IrisBiome surface = SurfaceBiomes.resolve(height, base, region, x, z, ground.fluid(),
                biomes.layout.regions().stream(region, InferredType.LAND),
                biomes.layout.regions().stream(region, InferredType.SEA),
                layout.regions().stream(region, InferredType.SHORE),
                ground.slopes());
        return surface == base ? base : layout.implode(surface, x, z);
    }
}
