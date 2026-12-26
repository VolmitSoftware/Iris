package art.arcane.iris.generation.datapack.noise;

/** The table lookups that the game uses in place of {@link Math#sin} and {@link Math#cos}. */
public final class GameMath {
    private static final double INDEX_SCALE = 10430.378350470453D;
    private static final int QUARTER = 16384;
    private static final float[] SINES = sines();

    private GameMath() {
    }

    private static float[] sines() {
        float[] sines = new float[QUARTER * 4];
        for (int i = 0; i < sines.length; i++) {
            sines[i] = (float) Math.sin(i / INDEX_SCALE);
        }
        sines[0] = 0F;
        sines[QUARTER] = 1F;
        sines[QUARTER * 2] = 0F;
        sines[QUARTER * 3] = -1F;
        return sines;
    }

    public static float sin(double angle) {
        return angle >= 0D ? SINES[(int) ((long) (angle * INDEX_SCALE + 0.5D) & 65535L)]
                : -SINES[(int) ((long) (-angle * INDEX_SCALE + 0.5D) & 65535L)];
    }

    public static float cos(double angle) {
        return SINES[(int) ((long) (Math.abs(angle) * INDEX_SCALE + QUARTER + 0.5D) & 65535L)];
    }

    public static float lerp(float alpha, float first, float second) {
        return first + alpha * (second - first);
    }
}
