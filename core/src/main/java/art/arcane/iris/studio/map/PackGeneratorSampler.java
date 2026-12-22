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
import art.arcane.iris.generation.runtime.PackRuntime;
import art.arcane.volmlib.util.function.NoiseProvider;
import art.arcane.volmlib.util.math.RNG;

/**
 * The seeded height field of one pack generator, shared by the noise explorer and the Iris Studio preview.
 */
public final class PackGeneratorSampler {
    private static final int SEED_CHANNEL = 3245;

    private PackGeneratorSampler() {
    }

    public static NoiseProvider of(IrisGenerator generator, PackRuntime runtime, long seed) {
        long mixedSeed = new RNG(seed).nextParallelRNG(SEED_CHANNEL).lmax();
        return (x, z) -> generator.getHeight(runtime, x, z, mixedSeed);
    }
}
