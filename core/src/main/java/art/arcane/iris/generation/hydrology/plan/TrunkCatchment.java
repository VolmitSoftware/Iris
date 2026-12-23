package art.arcane.iris.generation.hydrology.plan;

import art.arcane.iris.generation.hydrology.grid.DemGrid;
import art.arcane.iris.generation.hydrology.water.Reach;

/**
 * Catchment along a coarse trunk once it is routed onto the window grid. The trunk grows from what it carries at its first point
 * to its outlet catchment, so it widens downstream instead of taking its outlet width everywhere. A trunk that starts at a
 * channel head also tapers in over its first blocks, so it begins no wider than the local stream that feeds it.
 */
final class TrunkCatchment {
    static final float HEAD_TAPER_BLOCKS = 192f;
    private static final int LOOKAHEAD_SEGMENTS = 3;

    private final Reach reach;
    private final float[] arcAtPoint;

    private TrunkCatchment(Reach reach) {
        this.reach = reach;
        float[] xs = reach.xs();
        float[] zs = reach.zs();
        arcAtPoint = new float[xs.length];
        for (int point = 1; point < xs.length; point++) {
            arcAtPoint[point] = arcAtPoint[point - 1] + (float) Math.hypot(xs[point] - xs[point - 1], zs[point] - zs[point - 1]);
        }
    }

    record Along(float[] catchment, boolean[] tapering) {
    }

    static Along along(DemGrid raw, Reach reach, int[] path) {
        TrunkCatchment profile = new TrunkCatchment(reach);
        float[] catchment = new float[path.length];
        boolean[] tapering = new boolean[path.length];
        int segment = profile.nearestSegment(raw.blockX(path[0]), raw.blockZ(path[0]), 0, profile.lastSegment());
        for (int index = 0; index < path.length; index++) {
            int x = raw.blockX(path[index]);
            int z = raw.blockZ(path[index]);
            segment = profile.nearestSegment(x, z, segment, Math.min(profile.lastSegment(), segment + LOOKAHEAD_SEGMENTS));
            float arc = profile.arc(x, z, segment);
            catchment[index] = profile.catchmentAt(arc);
            tapering[index] = reach.startsAtChannelHead() && arc < HEAD_TAPER_BLOCKS;
        }
        return new Along(catchment, tapering);
    }

    private float catchmentAt(float arc) {
        float outlet = reach.catchment();
        float length = arcAtPoint[arcAtPoint.length - 1];
        float fraction = length > 0f ? Math.clamp(arc / length, 0f, 1f) : 1f;
        if (!reach.startsAtChannelHead()) {
            return lerp(reach.sourceCatchment(), outlet, fraction);
        }
        float head = Math.min(reach.tier().minCatchment(), outlet);
        return lerp(head, outlet, fraction) * smoothstep(arc / HEAD_TAPER_BLOCKS);
    }

    private int lastSegment() {
        return arcAtPoint.length - 2;
    }

    private int nearestSegment(int x, int z, int from, int to) {
        int nearest = from;
        double best = Double.POSITIVE_INFINITY;
        for (int segment = from; segment <= to; segment++) {
            double distance = squaredDistance(x, z, segment);
            if (distance < best) {
                best = distance;
                nearest = segment;
            }
        }
        return nearest;
    }

    private double squaredDistance(int x, int z, int segment) {
        double t = projection(x, z, segment);
        double dx = x - (reach.xs()[segment] + t * (reach.xs()[segment + 1] - reach.xs()[segment]));
        double dz = z - (reach.zs()[segment] + t * (reach.zs()[segment + 1] - reach.zs()[segment]));
        return dx * dx + dz * dz;
    }

    private float arc(int x, int z, int segment) {
        return arcAtPoint[segment] + (float) projection(x, z, segment) * (arcAtPoint[segment + 1] - arcAtPoint[segment]);
    }

    private double projection(int x, int z, int segment) {
        double ax = reach.xs()[segment];
        double az = reach.zs()[segment];
        double bx = reach.xs()[segment + 1] - ax;
        double bz = reach.zs()[segment + 1] - az;
        double span = bx * bx + bz * bz;
        return span == 0D ? 0D : Math.clamp(((x - ax) * bx + (z - az) * bz) / span, 0D, 1D);
    }

    private static float lerp(float from, float to, float t) {
        return from + (to - from) * t;
    }

    private static float smoothstep(float t) {
        float x = Math.clamp(t, 0f, 1f);
        return x * x * (3f - 2f * x);
    }
}
