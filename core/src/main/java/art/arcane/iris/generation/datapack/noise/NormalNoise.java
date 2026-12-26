package art.arcane.iris.generation.datapack.noise;

import art.arcane.iris.generation.datapack.random.GameRandom;
import art.arcane.iris.generation.datapack.random.PositionalRandom;
import art.arcane.iris.generation.datapack.random.XoroshiroRandom;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** Octaves of gradient noise added up: the noises that datapacks name, and the three parts of old terrain noise. */
public final class NormalNoise {
    private static final double SECOND_FREQUENCY = 1.0181268882175227D;
    private static final double OLD_BASE_SCALE = 684.412D;
    private static final int LEGACY_OCTAVE_NUMBERS = 262;

    private final PerlinNoise[] octaves;
    private final double[] frequencies;
    private final float[] amplitudes;

    private NormalNoise(Layers layers) {
        int count = layers.octaves.size();
        octaves = layers.octaves.toArray(new PerlinNoise[0]);
        frequencies = new double[count];
        amplitudes = new float[count];
        for (int i = 0; i < count; i++) {
            frequencies[i] = layers.frequencies.get(i);
            amplitudes[i] = layers.amplitudes.get(i);
        }
    }

    public static NormalNoise create(NoiseParameters parameters, GameRandom random) {
        PositionalRandom first = random.forkPositional();
        PositionalRandom second = random.forkPositional();
        List<NoiseParameters.Octave> octaves = parameters.octaves();
        double factor = parameters.factor(octaves);
        Layers layers = new Layers();
        for (NoiseParameters.Octave octave : octaves) {
            String seed = "octave_" + octave.index();
            float amplitude = (float) (factor * octave.amplitude());
            layers.add(new PerlinNoise(first.fromHashOf(seed)), octave.frequency(), amplitude);
            layers.add(new PerlinNoise(second.fromHashOf(seed)), octave.frequency() * SECOND_FREQUENCY, amplitude);
        }
        return new NormalNoise(layers);
    }

    /** The noise of a world with the seed, for settings without {@code legacy_random_source}. */
    public static NormalNoise forWorld(String noiseId, NoiseParameters parameters, long worldSeed) {
        String id = noiseId.indexOf(':') < 0 ? "minecraft:" + noiseId : noiseId;
        return create(parameters, new XoroshiroRandom(worldSeed).forkPositional().fromHashOf(id));
    }

    /** Temperature and vegetation of a Nether that uses the legacy random source. */
    public static NormalNoise createLegacyNether(NoiseParameters parameters, GameRandom random) {
        float amplitude = (float) (parameters.factor(parameters.octaves()) * parameters.baseAmplitude());
        Layers layers = new Layers();
        addLegacy(layers, parameters, random, 1D, amplitude);
        addLegacy(layers, parameters, random, SECOND_FREQUENCY, amplitude);
        return new NormalNoise(layers);
    }

    private static void addLegacy(Layers layers, NoiseParameters parameters, GameRandom random, double scale, float amplitude) {
        int count = parameters.octaveCount();
        int zero = -parameters.baseOctave();
        if (zero < count - 1) {
            throw new IllegalArgumentException("Noises of a legacy Nether cannot have positive octaves");
        }
        PerlinNoise[] noises = new PerlinNoise[count];
        PerlinNoise first = new PerlinNoise(random);
        if (zero < count && parameters.modifier(zero) != 0D) {
            noises[zero] = first;
        }
        for (int i = zero - 1; i >= 0; i--) {
            if (i < count && parameters.modifier(i) != 0D) {
                noises[i] = new PerlinNoise(random);
            } else {
                random.skip(LEGACY_OCTAVE_NUMBERS);
            }
        }
        double frequency = Math.pow(2D, -zero);
        double value = Math.pow(2D, count - 1) / (Math.pow(2D, count) - 1D);
        for (int i = 0; i < count; i++) {
            if (noises[i] != null) {
                layers.add(noises[i], frequency * scale, (float) (value * parameters.modifier(i)) * amplitude);
            }
            frequency *= 2D;
            value /= 2D;
        }
    }

    static NormalNoise createSmeared(GameRandom random, int octaves, double smear, double total) {
        double frequency = 1D;
        double value = total / (Math.pow(2D, octaves) - 1D);
        Layers layers = new Layers();
        for (int i = 0; i < octaves; i++) {
            layers.add(new PerlinNoise(random, smear * frequency), frequency, (float) value);
            frequency /= 2D;
            value *= 2D;
        }
        return new NormalNoise(layers);
    }

    static double oldScale(double scale) {
        return OLD_BASE_SCALE * scale;
    }

    public float get(double x, double y, double z) {
        float value = 0F;
        for (int i = 0; i < octaves.length; i++) {
            double frequency = frequencies[i];
            value += amplitudes[i] * octaves[i].get(x * frequency, y * frequency, z * frequency);
        }
        return value;
    }

    /** Writes the noise of a volume. */
    public void fill(float[] out, Volume volume, double scaleXz, double scaleY, float amplitude, NoiseScratch scratch) {
        Arrays.fill(out, 0, volume.size(), 0F);
        for (int i = 0; i < octaves.length; i++) {
            double frequency = frequencies[i];
            octaves[i].add(out, volume, scaleXz * frequency, scaleY * frequency, amplitude * amplitudes[i], scratch);
        }
    }

    private static final class Layers {
        private final List<PerlinNoise> octaves = new ArrayList<>();
        private final List<Double> frequencies = new ArrayList<>();
        private final List<Float> amplitudes = new ArrayList<>();

        private void add(PerlinNoise octave, double frequency, float amplitude) {
            octaves.add(octave);
            frequencies.add(frequency);
            amplitudes.add(amplitude);
        }
    }
}
