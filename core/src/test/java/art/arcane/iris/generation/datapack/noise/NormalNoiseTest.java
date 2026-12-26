package art.arcane.iris.generation.datapack.noise;

import org.junit.Test;

import java.util.Collections;
import java.util.List;
import java.util.SplittableRandom;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

/** What needs no game. The probe of 26.4.1 compares the values themselves. */
public final class NormalNoiseTest {
    private static final long SEED = 8_675_309L;
    private static final List<Double> AMPLITUDES = List.of(1D, 1D, 0.5D, 0.25D);

    private static NormalNoise noise(String id, int firstOctave, List<Double> amplitudes, long seed) {
        return NormalNoise.forWorld(id, NoiseParameters.plain(firstOctave, amplitudes), seed);
    }

    private static double[][] points() {
        SplittableRandom random = new SplittableRandom(11L);
        double[][] points = new double[2048][];
        for (int i = 0; i < points.length; i++) {
            points[i] = new double[]{random.nextDouble(-60_000D, 60_000D), random.nextDouble(-64D, 320D), random.nextDouble(-60_000D, 60_000D)};
        }
        return points;
    }

    private static float get(NormalNoise noise, double[] point) {
        return noise.get(point[0], point[1], point[2]);
    }

    @Test
    public void idAndSeedChooseTheNoise() {
        double[] point = {13.5D, 70.25D, -99.75D};
        float base = get(noise("test:a", -8, AMPLITUDES, SEED), point);
        assertEquals(base, get(noise("test:a", -8, AMPLITUDES, SEED), point), 0F);
        assertNotEquals(base, get(noise("test:a", -8, AMPLITUDES, SEED + 1L), point), 1.0E-6F);
        assertNotEquals(base, get(noise("test:b", -8, AMPLITUDES, SEED), point), 1.0E-6F);
        assertEquals(get(noise("minecraft:a", -8, AMPLITUDES, SEED), point), get(noise("a", -8, AMPLITUDES, SEED), point), 0F);
    }

    @Test
    public void octavesWithoutAmplitudeAreLeftOut() {
        NormalNoise padded = noise("test:a", -9, List.of(0D, 0D, 1D), SEED);
        NormalNoise single = noise("test:a", -7, List.of(1D), SEED);
        NormalNoise silent = noise("test:a", -6, List.of(0D, 0D), SEED);
        for (double[] point : points()) {
            // Each octave has half the amplitude of the one before.
            assertEquals(0.25F * get(single, point), get(padded, point), 1.0E-6F);
            assertEquals(0F, get(silent, point), 0F);
        }
    }

    @Test
    public void valuesFillTheirRangeAndGrowWithTheAmplitude() {
        NoiseParameters parameters = new NoiseParameters(-8, 4, AMPLITUDES, 1D, NoiseParameters.Normalization.ENABLED);
        NormalNoise noise = NormalNoise.forWorld("test:a", parameters, SEED);
        NormalNoise louder = NormalNoise.forWorld("test:a", new NoiseParameters(-8, 4, AMPLITUDES, 2D, NoiseParameters.Normalization.ENABLED), SEED);
        float highest = 0F;
        for (double[] point : points()) {
            float value = get(noise, point);
            highest = Math.max(highest, Math.abs(value));
            assertEquals(2F * value, get(louder, point), 1.0E-6F);
        }
        float bound = parameters.range().max();
        assertTrue(highest + " of " + bound, highest <= bound && highest > bound * 0.05F);
    }

    @Test
    public void parametersThatTheGameRefusesAreRefused() {
        for (int octave : new int[]{-33, 33}) {
            assertThrows(IllegalArgumentException.class, () -> NoiseParameters.plain(octave, List.of(1D)));
        }
        for (List<Double> amplitudes : List.of(List.of(1D, -0.5D), List.<Double>of(), Collections.nCopies(33, 1D))) {
            assertThrows(IllegalArgumentException.class, () -> NoiseParameters.plain(-8, amplitudes));
        }
        assertThrows(IllegalArgumentException.class, () -> new NoiseParameters(-8, 2, List.of(1D), 1D, NoiseParameters.Normalization.ENABLED));
        assertThrows(IllegalArgumentException.class, () -> new NoiseParameters(-8, 1, List.of(), 0D, NoiseParameters.Normalization.ENABLED));
    }
}
