package art.arcane.iris.generation.hydrology.raster;

import art.arcane.iris.generation.hydrology.water.Reach;

final class Bends {
    private static final double SPAN_BLOCKS = 24D;
    private static final double FULL_TURN_RADIANS = Math.toRadians(50D);
    private static final double THALWEG_SHIFT = 0.5D;

    private Bends() {
    }

    static double inside(ReachCursor.Choice choice, double x, double z) {
        Reach reach = choice.reach;
        int segment = choice.segment;
        double bend = turn(reach, segment) + choice.t * (turn(reach, segment + 1) - turn(reach, segment));
        double side = Math.signum(side(reach, segment, x, z));
        return Math.clamp(side * bend / FULL_TURN_RADIANS, -1D, 1D);
    }

    static double thalwegRatio(double ratio, double inside, double asymmetry) {
        double shift = THALWEG_SHIFT * asymmetry * Math.abs(inside);
        double across = inside >= 0D ? ratio : -ratio;
        return across >= -shift ? (across + shift) / (1D + shift) : (-shift - across) / (1D - shift);
    }

    private static double turn(Reach reach, int point) {
        float[] xs = reach.xs();
        float[] zs = reach.zs();
        int back = walk(xs, zs, point, -1);
        int ahead = walk(xs, zs, point, 1);
        if (back == point || ahead == point) {
            return 0D;
        }
        double inX = xs[point] - xs[back];
        double inZ = zs[point] - zs[back];
        double outX = xs[ahead] - xs[point];
        double outZ = zs[ahead] - zs[point];
        return Math.atan2(inX * outZ - inZ * outX, inX * outX + inZ * outZ);
    }

    private static int walk(float[] xs, float[] zs, int from, int step) {
        int at = from;
        double travelled = 0D;
        while (travelled < SPAN_BLOCKS && at + step >= 0 && at + step < xs.length) {
            travelled += Math.hypot(xs[at + step] - xs[at], zs[at + step] - zs[at]);
            at += step;
        }
        return at;
    }

    private static double side(Reach reach, int segment, double x, double z) {
        double alongX = reach.xs()[segment + 1] - reach.xs()[segment];
        double alongZ = reach.zs()[segment + 1] - reach.zs()[segment];
        return alongX * (z - reach.zs()[segment]) - alongZ * (x - reach.xs()[segment]);
    }
}
