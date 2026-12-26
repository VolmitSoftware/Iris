package art.arcane.iris.generation.datapack.noise;

import art.arcane.iris.generation.datapack.random.GameRandom;

/** Terrain noise from before 1.18: two sums of octaves, and a third that chooses between them. */
public final class BlendedNoise {
    public static final String SEED = "minecraft:terrain";
    private static final int LIMIT_OCTAVES = 16;
    private static final int MAIN_OCTAVES = 8;
    private static final double LIMIT_TOTAL = 0.99998474F;
    private static final double MAIN_TOTAL = 12.75D;

    private final NormalNoise lower;
    private final NormalNoise upper;
    private final NormalNoise main;
    private final double scaleXz;
    private final double scaleY;
    private final double mainScaleXz;
    private final double mainScaleY;

    public BlendedNoise(GameRandom random, Shape shape) {
        scaleXz = NormalNoise.oldScale(shape.scaleXz);
        scaleY = NormalNoise.oldScale(shape.scaleY);
        mainScaleXz = scaleXz / shape.factorXz;
        mainScaleY = scaleY / shape.factorY;
        double smear = scaleY * shape.smear;
        lower = NormalNoise.createSmeared(random, LIMIT_OCTAVES, smear, LIMIT_TOTAL);
        upper = NormalNoise.createSmeared(random, LIMIT_OCTAVES, smear, LIMIT_TOTAL);
        main = NormalNoise.createSmeared(random, MAIN_OCTAVES, smear / shape.factorY, MAIN_TOTAL);
    }

    public float get(int blockX, int blockY, int blockZ) {
        float choice = choice(main.get(blockX * mainScaleXz, blockY * mainScaleY, blockZ * mainScaleXz));
        double x = blockX * scaleXz;
        double y = blockY * scaleY;
        double z = blockZ * scaleXz;
        if (choice == 0F) {
            return lower.get(x, y, z);
        }
        if (choice == 1F) {
            return upper.get(x, y, z);
        }
        float low = lower.get(x, y, z);
        return low + choice * (upper.get(x, y, z) - low);
    }

    /** Writes the noise of a volume. {@code first} and {@code second} are scratch space of its size. */
    public void fill(float[] out, Volume volume, float[] first, float[] second, NoiseScratch scratch) {
        main.fill(out, volume, mainScaleXz, mainScaleY, 1F, scratch);
        lower.fill(first, volume, scaleXz, scaleY, 1F, scratch);
        upper.fill(second, volume, scaleXz, scaleY, 1F, scratch);
        int size = volume.size();
        for (int i = 0; i < size; i++) {
            float choice = choice(out[i]);
            float low = first[i];
            out[i] = choice == 0F ? low : choice == 1F ? second[i] : low + choice * (second[i] - low);
        }
    }

    private static float choice(float value) {
        return Math.clamp(value + 0.5F, 0F, 1F);
    }

    /** The settings of {@code old_blended_noise}. */
    public record Shape(double scaleXz, double scaleY, double factorXz, double factorY, double smear) {
        public Interval range() {
            double step = NormalNoise.oldScale(scaleY) * smear;
            double value = LIMIT_TOTAL / (Math.pow(2D, LIMIT_OCTAVES) - 1D);
            Interval range = Interval.exact(0F);
            for (int i = 0; i < LIMIT_OCTAVES; i++) {
                Interval octave = Interval.symmetric((float) (Math.abs(step) + PerlinNoise.RANGE));
                range = Interval.add(range, Interval.mul(octave, Interval.exact((float) value)));
                step /= 2D;
                value *= 2D;
            }
            return range;
        }
    }
}
