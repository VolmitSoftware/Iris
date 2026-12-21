package art.arcane.iris.generation.terrain;

import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.iris.generation.image.IrisImageMapValidationException;
import art.arcane.iris.spi.IrisLogging;
import art.arcane.volmlib.util.stream.BasicStream;
import art.arcane.volmlib.util.stream.ProceduralStream;

import java.util.Arrays;
import java.util.SplittableRandom;

/** Converts raw biome noise to its percentile in the seeded field. */
public final class BiomeSelection extends BasicStream<Double> {
    private final ProceduralStream<?> field;
    private final double[] samples;

    private BiomeSelection(ProceduralStream<?> field) {
        this.field = field;
        this.samples = sample(field);
    }

    public static ProceduralStream<Double> prepare(IrisRegion region, InferredType type, ProceduralStream<Double> field) {
        if (region.getBiomeEntries(type).size() < 2) {
            return field;
        }
        BiomeSelection selection = new BiomeSelection(field);
        if (selection.samples.length == 0) {
            IrisLogging.warn("Region '" + region.getLoadKey() + "' cannot distribute " + type
                    + " biomes across flat, non-finite or out-of-bounds noise. Some biomes may be absent.");
        }
        return selection;
    }

    /** Direct callers supply raw fields. Engine fields already give Studio and runtime the same ranks. */
    public static BiomeSelection calibrationFor(ProceduralStream<?> field, Object first) {
        return first instanceof IrisBiome && !(field instanceof BiomeSelection) ? new BiomeSelection(field) : null;
    }

    // Sample independently of the world's RNG and the order of the biome list.
    private static double[] sample(ProceduralStream<?> field) {
        double[] samples = new double[32768];
        SplittableRandom random = new SplittableRandom(1337L);
        try {
            for (int i = 0; i < samples.length; i++) {
                double value = field.getDouble(random.nextInt(-1000000, 1000001), random.nextInt(-1000000, 1000001));
                if (!Double.isFinite(value)) {
                    return new double[0];
                }
                samples[i] = value;
            }
        } catch (IrisImageMapValidationException outsideMap) {
            // A finite image can reject calibration coordinates. Real reads still enforce its bounds.
            return new double[0];
        }
        Arrays.sort(samples);
        return samples[0] == samples[samples.length - 1] ? new double[0] : samples;
    }

    public double rank(double value) {
        if (samples.length == 0 || !Double.isFinite(value)) {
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
        // A discrete value belongs at the midpoint of its mass, including binary image masks.
        if (low < samples.length && samples[low] == value) {
            int first = low;
            high = samples.length;
            while (low < high) {
                int mid = (low + high) >>> 1;
                if (samples[mid] <= value) {
                    low = mid + 1;
                } else {
                    high = mid;
                }
            }
            return (first + low) * 0.5 / samples.length;
        }
        return (double) low / samples.length;
    }

    @Override
    public Double get(double x, double z) {
        return rank(field.getDouble(x, z));
    }

    @Override
    public Double get(double x, double y, double z) {
        return rank(field.getDouble(x, y, z));
    }

    @Override
    public double toDouble(Double value) {
        return value;
    }

    @Override
    public Double fromDouble(double value) {
        return value;
    }
}
