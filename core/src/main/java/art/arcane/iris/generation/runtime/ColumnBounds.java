package art.arcane.iris.generation.runtime;

import art.arcane.iris.generation.bake.TerrainProgram;
import art.arcane.iris.generation.noise.TerrainBatchScratch;
import art.arcane.volmlib.util.interpolation.NoiseBounds;

import java.util.Arrays;

/** The generators of one column in ascending order, each with its height range at that column. */
final class ColumnBounds {
    private int[] generators = new int[8];
    private double[] lows = new double[8];
    private double[] highs = new double[8];
    private int size;

    int size() {
        return size;
    }

    int generator(int position) {
        return generators[position];
    }

    double low(int position) {
        return lows[position];
    }

    double high(int position) {
        return highs[position];
    }

    /** The sum of what every generator adds here, before the fluid height. */
    double height(TerrainProgram program, TerrainBatchScratch scratch, double x, double z) {
        double height = 0D;
        for (int position = 0; position < size; position++) {
            height += program.height(generators[position], scratch, lows[position], highs[position], x, z);
        }
        return height;
    }

    void clear() {
        size = 0;
    }

    void append(GeneratorBounds bounds) {
        for (int position = 0; position < bounds.size(); position++) {
            NoiseBounds range = bounds.bounds(position);
            append(bounds.generator(position), range.min(), range.max());
        }
    }

    void blend(GeneratorBounds northWest, GeneratorBounds northEast, GeneratorBounds southWest, GeneratorBounds southEast,
               double eastward, double southward) {
        clear();
        if (northWest == northEast && northWest == southWest && northWest == southEast) {
            append(northWest);
            return;
        }
        int nw = 0;
        int ne = 0;
        int sw = 0;
        int se = 0;
        while (true) {
            int generator = Math.min(Math.min(northWest.generator(nw), northEast.generator(ne)),
                    Math.min(southWest.generator(sw), southEast.generator(se)));
            if (generator == GeneratorBounds.END) {
                return;
            }
            NoiseBounds a = northWest.generator(nw) == generator ? northWest.bounds(nw++) : GeneratorBounds.FLAT;
            NoiseBounds b = northEast.generator(ne) == generator ? northEast.bounds(ne++) : GeneratorBounds.FLAT;
            NoiseBounds c = southWest.generator(sw) == generator ? southWest.bounds(sw++) : GeneratorBounds.FLAT;
            NoiseBounds d = southEast.generator(se) == generator ? southEast.bounds(se++) : GeneratorBounds.FLAT;
            append(generator, bilinear(a.min(), b.min(), c.min(), d.min(), eastward, southward),
                    bilinear(a.max(), b.max(), c.max(), d.max(), eastward, southward));
        }
    }

    private void append(int generator, double low, double high) {
        if (size == generators.length) {
            generators = Arrays.copyOf(generators, size * 2);
            lows = Arrays.copyOf(lows, size * 2);
            highs = Arrays.copyOf(highs, size * 2);
        }
        generators[size] = generator;
        lows[size] = low;
        highs[size++] = high;
    }

    private static double bilinear(double northWest, double northEast, double southWest, double southEast,
                                   double eastward, double southward) {
        double north = northWest + (northEast - northWest) * eastward;
        double south = southWest + (southEast - southWest) * eastward;
        return north + (south - north) * southward;
    }
}
