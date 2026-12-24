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

package art.arcane.iris.probe.browser;

import art.arcane.iris.generation.noise.ImageNoise;
import art.arcane.iris.generation.noise.IrisExpression;
import art.arcane.iris.generation.noise.IrisExpressionFunction;
import art.arcane.iris.generation.noise.IrisGeneratorStyle;
import art.arcane.iris.generation.noise.NoiseRuntime;
import art.arcane.iris.generation.noise.StyleCache;
import art.arcane.iris.generation.runtime.IrisEngineStreamType;
import art.arcane.iris.generation.runtime.IrisEngineValueType;
import art.arcane.volmlib.util.noise.CNG;
import art.arcane.volmlib.util.stream.ProceduralStream;
import com.dfsek.paralithic.functions.dynamic.DynamicFunction;
import com.dfsek.paralithic.node.Statefulness;

/** The noise made for one preview or for one file of a world, gone with it. */
final class PreviewRuntime extends NoiseRuntime {
    // No file has this key, since a key is a path without its suffix.
    private static final String UNSAVED = "";

    private final PreviewPack pack;
    private final long worldSeed;
    private IrisExpression unsaved;

    /** @param worldSeed the seed that seeded styles roll from, 0 without a world as in a pack without an engine */
    PreviewRuntime(PreviewPack pack, long worldSeed) {
        this.pack = pack;
        this.worldSeed = worldSeed;
    }

    IrisGeneratorStyle unsaved(IrisExpression expression) {
        unsaved = expression;
        return new IrisGeneratorStyle().setExpression(UNSAVED);
    }

    @Override
    protected long worldSeed() {
        return worldSeed;
    }

    @Override
    protected IrisExpression loadExpression(String key) {
        if (key.equals(UNSAVED)) {
            return unsaved;
        }
        // Several threads can fill one map, and a pack reads for one at a time.
        synchronized (pack) {
            return pack.expression(key);
        }
    }

    @Override
    protected ImageNoise loadImage(String key) {
        throw new IllegalStateException("The image map " + key + " needs the engine");
    }

    @Override
    protected CNG cached(CNG noise, StyleCache cache) {
        noise.setCache(new TiledCache(noise, cache.size()));
        return noise;
    }

    @Override
    protected double engineValue(IrisEngineValueType type, String user) {
        throw new IllegalStateException("The " + user + " needs the engine");
    }

    @Override
    protected ProceduralStream<Double> engineStream(IrisEngineStreamType type, String user) {
        throw new IllegalStateException("The " + user + " needs the engine");
    }

    /** A function as the parser needs to know it. */
    record Unbound(IrisExpressionFunction function) implements DynamicFunction {
        @Override
        public int getArgNumber() {
            return function.argumentCount();
        }

        @Override
        public Statefulness statefulness() {
            return Statefulness.STATEFUL;
        }

        @Override
        public double eval(double... arguments) {
            return 0D;
        }
    }
}
