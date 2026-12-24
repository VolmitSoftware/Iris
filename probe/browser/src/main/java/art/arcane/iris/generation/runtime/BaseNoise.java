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

import art.arcane.iris.generation.noise.NoiseRuntime;
import art.arcane.iris.generation.terrain.ContinentGenerator;
import art.arcane.iris.generation.terrain.InferredType;
import art.arcane.iris.generation.terrain.IrisDimension;
import art.arcane.iris.generation.terrain.RegionSelection;
import art.arcane.volmlib.util.math.RNG;
import art.arcane.volmlib.util.stream.ProceduralStream;

/** What a world gets from its seed and the file of its dimension alone. */
public final class BaseNoise {
    final RNG seeds;
    final ProceduralStream<Double> regions;
    final ProceduralStream<InferredType> continents;
    final BiomePickFields biomes;
    final BaseHeights.Ground ground;

    public BaseNoise(IrisDimension dimension, long seed, NoiseRuntime runtime) {
        SeedManager manager = new SeedManager(seed);
        seeds = new RNG(manager.getComplex());
        regions = RegionSelection.noise(dimension, seeds, runtime);
        continents = ContinentGenerator.types(dimension, seeds, runtime);
        biomes = new BiomePickFields(dimension, runtime, seeds);
        ground = new BaseHeights.Ground(manager.getHeight(), dimension.getBiomeBoundsSamplingStep(), dimension.getTerrainSamplingStep(),
                dimension.getFluidHeight(), dimension.getMaxHeight() - dimension.getMinHeight(),
                BaseHeights.overlay(dimension, seeds, runtime), null);
    }
}
