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

package art.arcane.iris.generation.noise;

import art.arcane.iris.generation.runtime.IrisEngineStreamType;
import art.arcane.iris.generation.runtime.IrisEngineValueType;
import art.arcane.iris.generation.runtime.RuntimeTable;
import art.arcane.iris.generation.runtime.SeedTable;
import art.arcane.volmlib.util.math.RNG;
import art.arcane.volmlib.util.noise.CNG;
import art.arcane.volmlib.util.stream.ProceduralStream;

/**
 * The generators one owner derives from noise configuration, and all that noise asks of that owner. Noise classes
 * know no engine and no pack folder, so the same classes also sample noise outside a server.
 */
public abstract class NoiseRuntime {
    private static final int STYLE_SEED_CAPACITY = 8;
    private static final int NOISE_LAYER_SEED_CAPACITY = 32;

    private final RuntimeTable<IrisGeneratorStyle, SeedTable<CNG>> styleGenerators = new RuntimeTable<>(
            style -> new SeedTable<>(STYLE_SEED_CAPACITY, seed -> style.createNoCache(new RNG(seed), this)));
    private final RuntimeTable<IrisNoiseGenerator, SeedTable<CNG>> noiseLayerGenerators = new RuntimeTable<>(
            layer -> new SeedTable<>(NOISE_LAYER_SEED_CAPACITY, seed -> layer.buildGenerator(seed, this)));
    private final RuntimeTable<IrisGenerator, GeneratorRuntime> generators = new RuntimeTable<>(GeneratorRuntime::new);
    private final RuntimeTable<IrisExpression, ExpressionRuntime> expressions =
            new RuntimeTable<>(expression -> new ExpressionRuntime(expression, this));

    /** Styles are shared configuration that each caller seeds itself, so a style keeps one generator per seed. */
    public final CNG styleGenerator(IrisGeneratorStyle style, long seed) {
        return styleGenerators.get(style).get(seed);
    }

    /** Noise layers are seeded from the generator that reads them, so a layer keeps one generator per seed. */
    public final CNG noiseLayerGenerator(IrisNoiseGenerator layer, long seed) {
        return noiseLayerGenerators.get(layer).get(seed);
    }

    public final GeneratorRuntime generator(IrisGenerator generator) {
        return generators.get(generator);
    }

    public final ExpressionRuntime expression(IrisExpression expression) {
        return expressions.get(expression);
    }

    /** The seed that seeded styles roll from; 0 without a world. */
    protected abstract long worldSeed();

    /** Match the resolved graph, including any edits made by the pack loader. */
    public final boolean matchesExpressions(java.util.Map<String, IrisExpression> expected) {
        for (var entry : expected.entrySet()) {
            if (!entry.getValue().equals(loadExpression(entry.getKey()))) return false;
        }
        return true;
    }

    /** Null when the pack has no such expression. */
    protected abstract IrisExpression loadExpression(String key);

    protected abstract ImageNoise loadImage(String key);

    /** Bakes the noise of a style with a cache size, from memory or wherever this owner keeps it. */
    protected abstract CNG cached(CNG noise, StyleCache cache);

    protected abstract double engineValue(IrisEngineValueType type, String user);

    protected abstract ProceduralStream<Double> engineStream(IrisEngineStreamType type, String user);
}
