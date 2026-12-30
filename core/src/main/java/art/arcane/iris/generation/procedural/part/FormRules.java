package art.arcane.iris.generation.procedural.part;

/** Spatial rules compiled for both the engine and Studio. */
public final class FormRules {
    public static final double BAY_WIDTH = 1.0;

    public static double run(double radius, double margin) {
        return 2.0 * Math.max(0.0, radius - Math.max(0.0, margin));
    }

    public static int bays(double run, double spacing, int limit) {
        return Math.min(limit, (int) (run / Math.max(1.0, spacing)));
    }

    public static double pitch(double run, int bays) {
        return run / Math.max(1, bays);
    }

    public static double steer(double strength, boolean nearLow, boolean nearHigh, boolean farLow, boolean farHigh) {
        return strength * ((nearLow ? 1.0 : 0.0) - (nearHigh ? 1.0 : 0.0)
                + (farLow ? 0.5 : 0.0) - (farHigh ? 0.5 : 0.0));
    }

    public static boolean site(MaterialSite site, boolean x, boolean z, boolean up, boolean down,
                               boolean sky, boolean base) {
        return switch (site) {
            case SKY -> sky;
            case SHELTER -> up && !sky;
            case CORNER -> x && z;
            case BASE -> base;
            case BURIED -> !x && !z && !up && !down;
            default -> true;
        };
    }
}
