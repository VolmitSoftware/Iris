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

package art.arcane.iris.probe.studio;

import art.arcane.iris.generation.noise.NoiseStyle;
import art.arcane.volmlib.util.math.RNG;
import art.arcane.volmlib.util.noise.CNG;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

import java.util.Map;

/**
 * Samples of every noise style: a grey tile of a 512-block field, and a few exact values.
 */
final class StudioNoiseStyles {
    private static final int SIZE = 160;
    private static final double BLOCKS = 512D;
    private static final long TILE_SEED = 1337L;
    private static final long[] SEEDS = {TILE_SEED, -8_675_309_123_456L};
    private static final double[][] POINTS = {{0D, 0D}, {12.5D, -40.25D}, {-733D, 219.75D}, {30_000.5D, 41_000D}};

    private StudioNoiseStyles() {
    }

    static void tiles(Map<String, byte[]> entries) {
        for (NoiseStyle style : NoiseStyle.values()) {
            entries.put("noise/" + style.name(), tile(style.create(new RNG(TILE_SEED))));
        }
    }

    static JsonObject golden() {
        JsonObject golden = new JsonObject();
        JsonArray seeds = new JsonArray();
        for (long seed : SEEDS) {
            seeds.add(seed);
        }
        golden.add("seeds", seeds);
        JsonArray points = new JsonArray();
        for (double[] point : POINTS) {
            points.add(numbers(point));
        }
        golden.add("points", points);
        JsonObject values = new JsonObject();
        for (NoiseStyle style : NoiseStyle.values()) {
            JsonArray rows = new JsonArray();
            for (long seed : SEEDS) {
                CNG noise = style.create(new RNG(seed));
                double[] row = new double[POINTS.length];
                for (int index = 0; index < row.length; index++) {
                    row[index] = noise.noise(POINTS[index][0], POINTS[index][1]);
                }
                rows.add(numbers(row));
            }
            values.add(style.name(), rows);
        }
        golden.add("values", values);
        return golden;
    }

    private static byte[] tile(CNG noise) {
        byte[] tile = new byte[SIZE * SIZE];
        for (int y = 0; y < SIZE; y++) {
            for (int x = 0; x < SIZE; x++) {
                double sample = noise.noise((x - SIZE / 2) * BLOCKS / SIZE, (y - SIZE / 2) * BLOCKS / SIZE);
                tile[y * SIZE + x] = (byte) Math.round(Math.clamp(sample, 0D, 1D) * 255D);
            }
        }
        return tile;
    }

    private static JsonArray numbers(double[] values) {
        JsonArray numbers = new JsonArray();
        for (double value : values) {
            numbers.add(value);
        }
        return numbers;
    }
}
