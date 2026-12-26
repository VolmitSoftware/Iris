package art.arcane.iris.generation.datapack.material;

import art.arcane.iris.generation.datapack.noise.NormalNoise;
import art.arcane.iris.generation.datapack.random.PositionalRandom;

import java.util.List;

/**
 * Compiled material rules: tests that lead to one of two further steps, and ends that give a block. Any number of threads
 * may read it.
 */
public final class MaterialProgram {
    static final int NOTHING = 0;
    static final int BLOCK = 1;
    static final int BANDS = 2;
    static final int VEIN = 3;
    static final int BIOME = 4;
    static final int NOISE = 5;
    static final int NOISE_IN_SPACE = 6;
    static final int GRADIENT = 7;
    static final int ABOVE_HEIGHT = 8;
    static final int ABOVE_WATER = 9;
    static final int SNOWY = 10;
    static final int STEEP = 11;
    static final int HOLE = 12;
    static final int ABOVE_SURFACE_LEVEL = 13;
    static final int NEAR_FLOOR = 14;
    static final int NEAR_CEILING = 15;

    /** What a test or an end is, and where it leads. The meaning of the numbers depends on the code. */
    record Step(int code, int first, int second, int third, double low, double high, int yes, int no) {
        static Step end(int code, int first) {
            return new Step(code, first, 0, 0, 0D, 0D, 0, 0);
        }

        static Step test(int code, int first, int second, int third, int yes, int no) {
            return new Step(code, first, second, third, 0D, 0D, yes, no);
        }
    }

    /** An ore vein with the steps of its density functions. {@code density} and {@code richness} are places in {@link #prefilled}. */
    record Vein(int ore, int rawOre, int filler, float rawOreChance, int density, int richness, int fillerGap) {
    }

    /** A density function that is calculated for the whole chunk at once. */
    record Prefilled(int step, boolean hasHeight) {
    }

    final int start;
    final int[] codes;
    final int[] first;
    final int[] second;
    final int[] third;
    final double[] low;
    final double[] high;
    final int[] yes;
    final int[] no;
    final NormalNoise[] noises;
    final PositionalRandom[] randoms;
    final boolean[][] biomes;
    final Vein[] veins;
    final Prefilled[] prefilled;

    MaterialProgram(int start, List<Step> steps, List<NormalNoise> noises, List<PositionalRandom> randoms, List<boolean[]> biomes,
                    List<Vein> veins, List<Prefilled> prefilled) {
        this.start = start;
        int size = steps.size();
        codes = new int[size];
        first = new int[size];
        second = new int[size];
        third = new int[size];
        low = new double[size];
        high = new double[size];
        yes = new int[size];
        no = new int[size];
        for (int i = 0; i < size; i++) {
            Step step = steps.get(i);
            codes[i] = step.code;
            first[i] = step.first;
            second[i] = step.second;
            third[i] = step.third;
            low[i] = step.low;
            high[i] = step.high;
            yes[i] = step.yes;
            no[i] = step.no;
        }
        this.noises = noises.toArray(new NormalNoise[0]);
        this.randoms = randoms.toArray(new PositionalRandom[0]);
        this.biomes = biomes.toArray(new boolean[0][]);
        this.veins = veins.toArray(new Vein[0]);
        this.prefilled = prefilled.toArray(new Prefilled[0]);
    }
}
