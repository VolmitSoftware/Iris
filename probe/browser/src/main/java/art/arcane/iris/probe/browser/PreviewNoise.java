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

import art.arcane.iris.generation.noise.GeneratorProgram;
import art.arcane.iris.generation.noise.IrisGenerator;
import art.arcane.iris.generation.noise.TerrainBatchScratch;
import art.arcane.iris.studio.map.PackGeneratorSampler;
import art.arcane.volmlib.util.function.NoiseProvider;
import art.arcane.volmlib.util.noise.CNG;

import java.util.Arrays;

/** One opened style, expression or generator. */
public final class PreviewNoise {
    /** How many numbers a place has in {@link #read}. */
    public static final int PLACE = 3;

    private final CNG volume;
    private final Rows columns;

    PreviewNoise(CNG noise) {
        volume = noise;
        columns = (xs, zs, out) -> {
            for (int index = 0; index < out.length; index++) {
                out[index] = noise.noise(xs[index], zs[index]);
            }
        };
        requireSampled();
    }

    PreviewNoise(IrisGenerator generator, PreviewRuntime runtime, long seed) {
        volume = null;
        if (generator.supportsBatch()) {
            GeneratorProgram program = generator.compileProgram(runtime, PackGeneratorSampler.heightSeed(seed));
            columns = (xs, zs, out) -> program.heights(new TerrainBatchScratch(), xs, zs, out.length, out);
        } else {
            NoiseProvider heights = PackGeneratorSampler.of(generator, runtime, seed);
            columns = (xs, zs, out) -> {
                for (int index = 0; index < out.length; index++) {
                    out[index] = heights.noise(xs[index], zs[index]);
                }
            };
        }
        requireSampled();
    }

    // Iris builds a generator when it is first read, so its problems show with the first sample.
    private void requireSampled() {
        columns.sample(new double[1], new double[1], new double[1]);
    }

    /** Whether it can be cut at a height. A generator only has columns. */
    public boolean isVolume() {
        return volume != null;
    }

    public void fill(Grid grid, int from, int to, Row out) {
        fill(grid, from, to, columns, out);
    }

    public void fillAt(double y, Grid grid, int from, int to, Row out) {
        fill(grid, from, to, (xs, zs, values) -> {
            for (int index = 0; index < values.length; index++) {
                values[index] = volume.noise(xs[index], y, zs[index]);
            }
        }, out);
    }

    /**
     * Samples places on their own, each like a grid of one cell.
     *
     * @param places x, z and y of one place after the other; what has only columns ignores the y
     */
    public double[] read(double[] places) {
        double[] values = new double[places.length / PLACE];
        double[] xs = new double[values.length];
        double[] zs = new double[values.length];
        for (int index = 0; index < values.length; index++) {
            Grid cell = new Grid(places[index * PLACE], places[index * PLACE + 1], 1D, 0, 0, 1);
            xs[index] = cell.xOf(0);
            zs[index] = cell.zOf(0);
        }
        if (volume == null) {
            columns.sample(xs, zs, values);
            return values;
        }
        for (int index = 0; index < values.length; index++) {
            values[index] = volume.noise(xs[index], places[index * PLACE + 2], zs[index]);
        }
        return values;
    }

    private static void fill(Grid grid, int from, int to, Rows rows, Row out) {
        double[] xs = new double[grid.width()];
        double[] zs = new double[grid.width()];
        double[] values = new double[grid.width()];
        for (int index = 0; index < xs.length; index++) {
            xs[index] = grid.xOf(index);
        }
        for (int row = from; row < to; row++) {
            Arrays.fill(zs, grid.zOf(row));
            rows.sample(xs, zs, values);
            out.write(row, values);
        }
    }

    /** Takes the values of one row, which the next row overwrites. */
    @FunctionalInterface
    public interface Row {
        void write(int row, double[] values);
    }

    @FunctionalInterface
    private interface Rows {
        void sample(double[] xs, double[] zs, double[] out);
    }
}
