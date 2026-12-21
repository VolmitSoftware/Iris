package art.arcane.iris.generation.terrain;

import art.arcane.iris.spi.IrisLogging;
import art.arcane.volmlib.util.documentation.Description;
import art.arcane.volmlib.util.stream.ProceduralStream;
import art.arcane.volmlib.util.stream.interpolation.Interpolated;

import java.util.Arrays;
import java.util.SplittableRandom;

@Description("How a region distributes its biome selection noise across each list")
public enum BiomeSelection {
    @Description("Split the original noise range by rarity or weight")
    LEGACY,
    @Description("Split the estimated distribution of the configured noise by rarity or weight")
    QUANTILE_V1;

    public static ProceduralStream<Double> prepare(IrisRegion region, InferredType type, ProceduralStream<Double> field) {
        if (region.getBiomeSelection() != QUANTILE_V1 || region.getBiomeEntries(type).size() < 2) {
            return field;
        }
        ProceduralStream<Double> calibrated = calibrate(field);
        if (calibrated == field) {
            IrisLogging.warn("Region '" + region.getLoadKey() + "' uses legacy selection for " + type
                    + " because the sampled noise is flat, discrete or non-finite. Some biomes may be absent.");
        }
        return calibrated;
    }

    // The sample sequence and rank convention are part of QUANTILE_V1. Never consume the world's RNG.
    static ProceduralStream<Double> calibrate(ProceduralStream<Double> field) {
        double[] samples = new double[32768];
        SplittableRandom random = new SplittableRandom(1337L);
        for (int i = 0; i < samples.length; i++) {
            double value = field.getDouble(random.nextInt(-1000000, 1000001), random.nextInt(-1000000, 1000001));
            if (!Double.isFinite(value)) {
                return field;
            }
            samples[i] = value;
        }
        Arrays.sort(samples);
        // A large point mass cannot be split spatially by a monotone transform.
        int run = 1;
        for (int i = 1; i < samples.length; i++) {
            run = samples[i] == samples[i - 1] ? run + 1 : 1;
            if (run > samples.length / 100) {
                return field;
            }
        }
        return ProceduralStream.of(
                (x, z) -> rank(samples, field.getDouble(x, z)),
                (x, y, z) -> rank(samples, field.getDouble(x, y, z)), Interpolated.DOUBLE);
    }

    private static double rank(double[] samples, double value) {
        if (!Double.isFinite(value)) {
            return value;
        }
        int low = 0;
        int high = samples.length;
        while (low < high) {
            int mid = (low + high) >>> 1;
            if (samples[mid] < value) {
                low = mid + 1;
            } else {
                high = mid;
            }
        }
        return (double) low / samples.length;
    }
}
