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

package art.arcane.iris.studio.map;

import art.arcane.iris.generation.noise.IrisGenerator;
import art.arcane.iris.generation.noise.NoiseRuntime;
import art.arcane.volmlib.util.function.NoiseProvider;
import art.arcane.volmlib.util.math.RNG;

/**
 * The seeded height field of one pack generator, shared by the noise explorer and the Iris Studio preview.
 */
public final class PackGeneratorSampler {
    private static final int SEED_CHANNEL = 3245;

    private PackGeneratorSampler() {
    }

    /** The seed that generators read, from the one a viewer picks. */
    public static long heightSeed(long seed) {
        return new RNG(seed).nextParallelRNG(SEED_CHANNEL).lmax();
    }

    public static NoiseProvider of(IrisGenerator generator, NoiseRuntime runtime, long seed) {
        long mixedSeed = heightSeed(seed);
        return (x, z) -> generator.getHeight(runtime, x, z, mixedSeed);
    }
}
