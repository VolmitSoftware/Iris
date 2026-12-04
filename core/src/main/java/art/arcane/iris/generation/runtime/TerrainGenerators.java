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
import art.arcane.iris.generation.bake.GeneratorEvaluations;
import art.arcane.iris.generation.noise.IrisGenerator;
import art.arcane.iris.generation.noise.IrisInterpolator;
import art.arcane.volmlib.util.collection.KList;
import art.arcane.volmlib.util.interpolation.NoiseBounds;
import art.arcane.volmlib.util.math.M;

import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Set;

/**
 * The dimension's height generators frozen into interpolator groups, with the bounds each generating biome gives
 * every group.
 */
final class TerrainGenerators {
    private final IrisInterpolator[] interpolators;
    private final IrisGenerator[][] generators;
    private final Map<IrisInterpolator, IdentityHashMap<IrisBiome, GeneratorBounds>> biomeBounds;

    TerrainGenerators(GeneratorGroup[] groups, Map<IrisInterpolator, IdentityHashMap<IrisBiome, GeneratorBounds>> biomeBounds) {
        interpolators = new IrisInterpolator[groups.length];
        generators = new IrisGenerator[groups.length][];
        for (int group = 0; group < groups.length; group++) {
            interpolators[group] = groups[group].interpolator();
            generators[group] = groups[group].generators();
        }
        this.biomeBounds = biomeBounds;
    }

    /** Freezes the groups and precomputes the bounds of every generating biome, the focus biome included. */
    static TerrainGenerators freeze(GeneratorGroup[] groups, Set<IrisBiome> generatorBiomes, IrisBiome focusBiome) {
        KList<IrisBiome> allBiomes = new KList<>(generatorBiomes);
        if (focusBiome != null && !allBiomes.contains(focusBiome)) {
            allBiomes.add(focusBiome);
        }

        Map<IrisInterpolator, IdentityHashMap<IrisBiome, GeneratorBounds>> bounds = new HashMap<>();
        for (GeneratorGroup group : groups) {
            IdentityHashMap<IrisBiome, GeneratorBounds> interpolatorBounds = new IdentityHashMap<>(Math.max(allBiomes.size(), 16));
            for (IrisBiome biome : allBiomes) {
                interpolatorBounds.put(biome, GeneratorBounds.of(group.generators(), biome));
            }
            bounds.put(group.interpolator(), interpolatorBounds);
        }
        return new TerrainGenerators(groups, bounds);
    }

    static double averageHeight(
            PackRuntime runtime,
            IrisGenerator[] generators,
            double low,
            double high,
            double x,
            double z,
            long seed
    ) {
        if (generators.length == 0) {
            return 0D;
        }
        if (!Double.isFinite(low) || !Double.isFinite(high)) {
            throw new IllegalStateException("Terrain generator bounds were not finite at " + x + "," + z
                    + " (generator=" + generators[0].getLoadKey() + ", bounds=" + low + ".." + high + ").");
        }
        double height = 0D;
        if (low == high) {
            for (int i = 0; i < generators.length; i++) {
                height += low;
            }
            return height / generators.length;
        }
        GeneratorEvaluations.scalar(generators.length);
        if (GenerationCounter.ENABLED) {
            GenerationCounter.GENERATOR_EVALUATIONS.add(generators.length);
        }
        for (IrisGenerator generator : generators) {
            double noise = generator.getHeight(runtime, x, z, seed);
            if (!Double.isFinite(noise)) {
                throw new IllegalStateException("Terrain generator noise was not finite at " + x + "," + z
                        + " (generator=" + generator.getLoadKey() + ", noise=" + noise
                        + ", bounds=" + low + ".." + high + ").");
            }
            height += M.lerp(low, high, noise);
        }
        return height / generators.length;
    }

    int groupCount() {
        return interpolators.length;
    }

    IrisInterpolator interpolator(int group) {
        return interpolators[group];
    }

    IrisGenerator[] generators(int group) {
        return generators[group];
    }

    IrisGenerator[][] generatorsByGroup() {
        return generators;
    }

    boolean silent(int group) {
        return generators[group].length == 0;
    }

    boolean supportsBatch() {
        for (IrisGenerator[] group : generators) {
            for (IrisGenerator generator : group) {
                if (!generator.supportsBatch()) {
                    return false;
                }
            }
        }
        return true;
    }

    /** The bounds precomputed for the group, keyed by biome. */
    IdentityHashMap<IrisBiome, GeneratorBounds> precomputedBounds(int group) {
        return biomeBounds.get(interpolators[group]);
    }

    NoiseBounds groupBounds(int group, IrisBiome biome) {
        GeneratorBounds cached = biomeBounds.get(interpolators[group]).get(biome);
        return (cached == null ? GeneratorBounds.of(generators[group], biome) : cached).noiseBounds();
    }

    NoiseBounds biomeBounds(IrisInterpolator interpolator, IrisBiome biome) {
        return biomeBounds.get(interpolator).get(biome).noiseBounds();
    }
}
