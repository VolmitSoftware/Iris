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

import art.arcane.iris.generation.noise.NoiseStyle;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

import java.util.ArrayList;
import java.util.List;
import java.util.SplittableRandom;

/** Generators with random layers, fractures and settings: the same ones in every run. */
final class RandomGenerators {
    private static final String[] LAYER_FLAGS = {"negative", "parametric", "bezier", "sinCentered"};
    private static final String[] OFFSETS = {"offsetX", "offsetY", "offsetZ"};
    private static final String[] CELLS = {"cellFractureZoom", "cellFractureShuffle", "cellFractureHeight"};

    private final SplittableRandom random;

    RandomGenerators(SplittableRandom random) {
        this.random = random;
    }

    static List<JsonObject> of(long seed, int count) {
        RandomGenerators source = new RandomGenerators(new SplittableRandom(seed));
        List<JsonObject> generators = new ArrayList<>();
        for (int index = 0; index < count; index++) {
            generators.add(source.generator());
        }
        return generators;
    }

    JsonObject generator() {
        JsonObject generator = new JsonObject();
        generator.addProperty("seed", random.nextInt());
        generator.addProperty("multiplicitive", random.nextInt(4) == 0);
        maybe(generator, "zoom", 0.3D, 4D);
        maybe(generator, "exponent", 0.4D, 3D);
        maybe(generator, "surfaceDetail", 0.1D, 1D);
        if (random.nextInt(3) == 0) {
            for (String cell : CELLS) {
                generator.addProperty(cell, random.nextDouble(0.5D, 9D));
            }
            generator.addProperty("cellPercentSize", random.nextDouble(0.1D, 0.9D));
        }
        JsonArray layers = new JsonArray();
        for (int count = random.nextInt(1, 4); count > 0; count--) {
            layers.add(layer(2));
        }
        generator.add("composite", layers);
        return generator;
    }

    private JsonObject layer(int depth) {
        JsonObject layer = new JsonObject();
        layer.add("style", style(depth));
        maybe(layer, "zoom", 0.3D, 5D);
        maybe(layer, "opacity", 0.1D, 1D);
        maybe(layer, "exponent", 0.4D, 3D);
        for (String flag : LAYER_FLAGS) {
            layer.addProperty(flag, random.nextInt(4) == 0);
        }
        for (String offset : OFFSETS) {
            maybe(layer, offset, -200D, 200D);
        }
        if (random.nextInt(4) == 0) {
            layer.addProperty("octaves", random.nextInt(2, 5));
        }
        if (depth > 0 && random.nextInt(3) == 0) {
            JsonArray fracture = new JsonArray();
            fracture.add(layer(depth - 1));
            layer.add("fracture", fracture);
        }
        return layer;
    }

    JsonObject style(int depth) {
        NoiseStyle[] styles = NoiseStyle.values();
        JsonObject style = new JsonObject();
        style.addProperty("style", styles[random.nextInt(styles.length)].name());
        maybe(style, "zoom", 0.2D, 6D);
        maybe(style, "multiplier", 0.3D, 8D);
        maybe(style, "exponent", 0.4D, 3D);
        maybe(style, "cellularFrequency", 0.2D, 4D);
        maybe(style, "cellularZoom", 0.2D, 4D);
        if (depth > 0 && random.nextInt(2) == 0) {
            style.add("fracture", style(depth - 1));
        }
        return style;
    }

    void maybe(JsonObject target, String property, double from, double to) {
        if (random.nextInt(3) == 0) {
            target.addProperty(property, random.nextDouble(from, to));
        }
    }
}
