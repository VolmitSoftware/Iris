package art.arcane.iris.generation.hydrology.water;

import art.arcane.iris.generation.hydrology.grid.CellHash;
import art.arcane.iris.generation.hydrology.plan.HydrologySettings;

/** The width and depth of a sea inlet along its length: a funnel from mouth to head with a hashed wobble and shoals at both ends. */
final class InletProfile {
    private static final float TIP_LENGTH = 12f;
    private static final float TIP_HALF_WIDTH = 1.5f;
    private static final float SHOAL_LENGTH = 16f;
    private static final float DEEP_SHARE = 0.5f;
    private static final float HEAD_WOBBLE = 0.4f;
    private static final float WOBBLE_LONG = 57f;
    private static final float WOBBLE_SHORT = 23f;
    private static final long SALT_MOUTH = 0x5449444c4d4fL;
    private static final long SALT_HEAD = 0x5449444c4845L;
    private static final long SALT_DEPTH = 0x5449444c4450L;
    private static final long SALT_WOBBLE = 0x5449444c5742L;

    private final HydrologySettings.SeaInlets config;

    InletProfile(HydrologySettings.SeaInlets config) {
        this.config = config;
    }

    float[] widths(long shape, float[] distance) {
        float total = distance[distance.length - 1];
        HydrologySettings.FloatRange mouths = config.mouthHalfWidth();
        HydrologySettings.FloatRange heads = config.headHalfWidth();
        float mouth = mouths.min() + (mouths.max() - mouths.min()) * (float) CellHash.unit(CellHash.mix(shape, SALT_MOUTH, 0, 0));
        float head = heads.min() + (heads.max() - heads.min()) * (float) CellHash.unit(CellHash.mix(shape, SALT_HEAD, 0, 0));
        double phaseLong = CellHash.unit(CellHash.mix(shape, SALT_WOBBLE, 0, 0));
        double phaseShort = CellHash.unit(CellHash.mix(shape, SALT_WOBBLE, 1, 0));
        float[] widths = new float[distance.length];
        for (int point = 0; point < distance.length; point++) {
            float s = distance[point];
            float t = s / total;
            double funnel = head + (mouth - head) * Math.pow(t, config.taper());
            double wobble = 0.65D * StrictMath.sin(2D * Math.PI * (s / WOBBLE_LONG + phaseLong)) + 0.35D * StrictMath.sin(2D * Math.PI * (s / WOBBLE_SHORT + phaseShort));
            double ends = Math.min(1f, Math.min(s, total - s) / TIP_LENGTH);
            double shaped = funnel * (1D + config.widthVariation() * ends * (HEAD_WOBBLE + (1f - HEAD_WOBBLE) * t) * wobble);
            double tip = TIP_HALF_WIDTH + (shaped - TIP_HALF_WIDTH) * Math.min(1f, s / TIP_LENGTH);
            widths[point] = (float) Math.max(TIP_HALF_WIDTH, point == distance.length - 1 ? mouth : tip);
        }
        return widths;
    }

    float[] depths(long shape, float[] distance) {
        float total = distance[distance.length - 1];
        HydrologySettings.IntRange range = config.depth();
        float deepest = range.min() + (range.max() - range.min()) * (float) CellHash.unit(CellHash.mix(shape, SALT_DEPTH, 0, 0));
        float[] depth = new float[distance.length];
        for (int point = 0; point < distance.length; point++) {
            float s = distance[point];
            float along = range.min() + (deepest - range.min()) * Math.min(1f, s / total / DEEP_SHARE);
            float shoal = Math.min(1f, s / SHOAL_LENGTH) * Math.min(1f, (total - s) / SHOAL_LENGTH);
            depth[point] = 1f + (along - 1f) * shoal;
        }
        return depth;
    }
}
