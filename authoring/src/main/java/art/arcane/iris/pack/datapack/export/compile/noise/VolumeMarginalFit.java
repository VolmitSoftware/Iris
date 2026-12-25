package art.arcane.iris.pack.datapack.export.compile.noise;

import art.arcane.iris.generation.noise.IrisGeneratorStyle;
import art.arcane.iris.pack.datapack.export.ir.Field;
import art.arcane.iris.pack.datapack.export.ir.FieldEvaluator;
import art.arcane.iris.pack.datapack.export.ir.NoiseDef;
import art.arcane.iris.pack.datapack.export.lower.ExportCapabilities;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.volmlib.util.math.RNG;
import art.arcane.volmlib.util.noise.CNG;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.SplittableRandom;

/** Maps an exported volume onto the values of Iris' signed 3D noise, which spread wider than the 2D noise a style is compiled for. */
public final class VolumeMarginalFit {
    private static final int SAMPLES = 32_768;
    private static final int SPAN = 1 << 20;
    private static final long SEED = 0x7E33A1D5L;

    private final IrisData data;
    private final NoiseRegistry registry;
    private final ExportCapabilities capabilities;
    private final int minY;
    private final int maxY;
    private final Map<Volume, List<Field.Knot>> fits = new HashMap<>();

    public VolumeMarginalFit(IrisData data, NoiseRegistry registry, ExportCapabilities capabilities, int minY, int maxY) {
        this.data = Objects.requireNonNull(data, "data");
        this.registry = Objects.requireNonNull(registry, "registry");
        this.capabilities = Objects.requireNonNull(capabilities, "capabilities");
        this.minY = minY;
        this.maxY = maxY;
    }

    /** The noise of the volume as {@code scale * signed noise + offset}. */
    public Field signed(Volume volume, Field exported, double scale, double offset) {
        if (exported instanceof Field.Const constant) {
            return new Field.Const(scale * (2.0 * constant.value() - 1.0) + offset);
        }
        List<Field.Knot> knots = fits.computeIfAbsent(volume, key -> fit(key, exported));
        return new Field.Curve(exported, knots.stream()
                .map(knot -> new Field.Knot(knot.location(), new Field.Const(scale * ((Field.Const) knot.value()).value() + offset), knot.derivative() * scale))
                .toList());
    }

    private List<Field.Knot> fit(Volume volume, Field exported) {
        CNG iris = volume.style().createNoCache(new RNG(SEED), data.standalonePackRuntime());
        Map<String, NoiseDef> noises = registry.byReference();
        SplittableRandom random = new SplittableRandom(SEED);
        double[] source = new double[SAMPLES];
        double[] target = new double[SAMPLES];
        for (int index = 0; index < SAMPLES; index++) {
            int x = random.nextInt(-SPAN, SPAN);
            int y = random.nextInt(minY, maxY);
            int z = random.nextInt(-SPAN, SPAN);
            source[index] = FieldEvaluator.sample(exported, noises, SEED, capabilities.target(), x, y, z);
            target[index] = Math.clamp(iris.noiseFastSigned3D(x * volume.horizontalFrequency(), y * volume.verticalFrequency(), z * volume.horizontalFrequency()), -1.0, 1.0);
        }
        return ValueDistributionFit.fit(source, target);
    }

    /** A style as Iris samples it. {@code standIn} separates the fits of a style that exports as itself and as another noise. */
    public record Volume(IrisGeneratorStyle style, double horizontalFrequency, double verticalFrequency, boolean standIn) {
        public Volume {
            Objects.requireNonNull(style, "style");
        }
    }
}
