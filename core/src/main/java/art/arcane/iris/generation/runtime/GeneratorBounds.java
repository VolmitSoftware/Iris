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
import art.arcane.iris.generation.noise.IrisGenerator;
import art.arcane.volmlib.util.interpolation.NoiseBounds;

import java.util.IdentityHashMap;

/**
 * The height range a biome gives a group of generators: the sum of its generator link minimums and maximums.
 */
final class GeneratorBounds {
    private final double min;
    private final double max;
    private final NoiseBounds noiseBounds;

    GeneratorBounds(double min, double max) {
        this.min = min;
        this.max = max;
        this.noiseBounds = new NoiseBounds(min, max);
    }

    static GeneratorBounds of(IrisGenerator[] generators, IrisBiome biome) {
        double min = 0D;
        double max = 0D;

        for (IrisGenerator gen : generators) {
            String key = gen.getLoadKey();
            if (key == null || key.isBlank()) {
                continue;
            }

            max += biome.getGenLinkMax(key);
            min += biome.getGenLinkMin(key);
        }

        return new GeneratorBounds(min, max);
    }

    /** The precomputed bounds when the biome has them, else bounds computed once into the caller's local memo. */
    static GeneratorBounds resolve(
            IrisGenerator[] generators,
            IrisBiome biome,
            IdentityHashMap<IrisBiome, GeneratorBounds> cachedBounds,
            IdentityHashMap<IrisBiome, GeneratorBounds> localBounds
    ) {
        GeneratorBounds bounds = cachedBounds == null ? null : cachedBounds.get(biome);
        if (bounds != null) {
            return bounds;
        }

        GeneratorBounds local = localBounds.get(biome);
        if (local != null) {
            return local;
        }

        GeneratorBounds computed = of(generators, biome);
        localBounds.put(biome, computed);
        return computed;
    }

    double min() {
        return min;
    }

    double max() {
        return max;
    }

    NoiseBounds noiseBounds() {
        return noiseBounds;
    }
}
