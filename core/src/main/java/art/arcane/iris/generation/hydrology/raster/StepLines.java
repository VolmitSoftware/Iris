package art.arcane.iris.generation.hydrology.raster;

import art.arcane.iris.generation.hydrology.water.Reach;
import art.arcane.iris.generation.hydrology.water.ReachStyle;

import java.util.Arrays;

/**
 * Where the one block steps of a contour channel cross its water. A step runs along the block grid, not square to the channel: a slanted
 * step is a staircase, and Minecraft would turn the water in each inner corner of it into a source of the upper level.
 */
final class StepLines {
    private static final int STEP_DROP = 1;
    private static final double MARGIN = 2D;
    /** Room for the bends of a channel that runs along the grid at the step itself. */
    private static final double LEAST_SLANT = 0.2D;
    private static final int DIRECTION_POINTS = 2;
    private static final double TURN_AXIS_RATIO = 1.5D;
    private static final StepLines NONE = new StepLines(new double[0], new int[0], new boolean[0], new boolean[0], new double[0], new double[0]);

    private final double[] along;
    private final int[] segments;
    private final boolean[] aligned;
    private final boolean[] acrossX;
    private final double[] crossing;
    private final double[] facing;

    private StepLines(double[] along, int[] segments, boolean[] aligned, boolean[] acrossX, double[] crossing, double[] facing) {
        this.along = along;
        this.segments = segments;
        this.aligned = aligned;
        this.acrossX = acrossX;
        this.crossing = crossing;
        this.facing = facing;
    }

    static StepLines of(Reach reach) {
        if (!reach.tier().form().contoured() || reach.tier().stepHeight() != STEP_DROP) {
            return NONE;
        }
        int[] grade = reach.grade();
        int[] segments = new int[grade.length - 1];
        int count = 0;
        for (int segment = 0; segment + 1 < grade.length; segment++) {
            if (grade[segment] != grade[segment + 1]) {
                segments[count++] = segment;
            }
        }
        if (count == 0) {
            return NONE;
        }
        double[] along = ReachTrend.along(reach);
        boolean[] aligned = new boolean[count];
        boolean[] acrossX = new boolean[count];
        double[] crossing = new double[count];
        double[] facing = new double[count];
        for (int step = 0; step < count; step++) {
            int segment = segments[step];
            int back = Math.max(0, segment - DIRECTION_POINTS);
            int ahead = Math.min(grade.length - 1, segment + 1 + DIRECTION_POINTS);
            double towardX = reach.xs()[ahead] - reach.xs()[back];
            double towardZ = reach.zs()[ahead] - reach.zs()[back];
            acrossX[step] = runsAlongX(towardX, towardZ, step > 0 ? acrossX[step - 1] : Math.abs(towardX) >= Math.abs(towardZ));
            float[] axis = acrossX[step] ? reach.xs() : reach.zs();
            crossing[step] = (axis[segment] + axis[segment + 1]) / 2D;
            facing[step] = Math.signum(acrossX[step] ? towardX : towardZ);
            double middle = (along[segment] + along[segment + 1]) / 2D;
            double reachOut = MARGIN + slant(acrossX[step], towardX, towardZ)
                    * reach.tier().wetHalfWidth(Math.max(reach.halfWidth()[segment], reach.halfWidth()[segment + 1]));
            aligned[step] = facing[step] != 0D && grade[segment] - grade[segment + 1] == STEP_DROP && middle > reachOut
                    && along[along.length - 1] - middle > reachOut && flows(reach.style()[segment]) && flows(reach.style()[segment + 1]);
        }
        return new StepLines(along, Arrays.copyOf(segments, count), aligned, acrossX, crossing, facing);
    }

    /** Blocks along the channel by which a step leads or trails its middle, for each block away from it. */
    private static double slant(boolean acrossX, double towardX, double towardZ) {
        double forward = Math.abs(acrossX ? towardX : towardZ);
        return forward == 0D ? 1D : LEAST_SLANT + Math.abs(acrossX ? towardZ : towardX) / forward;
    }

    /**
     * The point whose water level the column has. It counts the steps the column lies below, so crossing any one line changes the level by
     * exactly one step, also in a tight bend where the lines of close steps cross each other.
     */
    int point(ReachCursor.Choice choice) {
        int straight = choice.point();
        if (segments.length == 0) {
            return straight;
        }
        double at = along[choice.segment] + choice.t * (along[choice.segment + 1] - along[choice.segment]);
        double window = choice.reach.tier().wetHalfWidth((float) choice.halfWidth()) + MARGIN;
        int first = firstWithin(at - window);
        int last = first;
        int passed = 0;
        for (; last < segments.length && middle(last) <= at + window; last++) {
            if (below(last, choice, at)) {
                passed++;
            }
        }
        if (last == first) {
            return straight;
        }
        int found = passed == 0 ? segments[first] : segments[first + passed - 1] + 1;
        return choice.reach.grade()[found] == choice.reach.grade()[straight] ? straight : found;
    }

    private int firstWithin(double from) {
        int low = 0;
        int high = segments.length;
        while (low < high) {
            int step = (low + high) >>> 1;
            if (middle(step) < from) {
                low = step + 1;
            } else {
                high = step;
            }
        }
        return low;
    }

    private boolean below(int step, ReachCursor.Choice choice, double at) {
        if (!aligned[step]) {
            return at >= middle(step);
        }
        return ((acrossX[step] ? choice.x : choice.z) - crossing[step]) * facing[step] >= 0D;
    }

    private double middle(int step) {
        return (along[segments[step]] + along[segments[step] + 1]) / 2D;
    }

    /** Keeps the previous step's axis until the channel has clearly turned, so close steps on a diagonal stretch stay parallel. */
    private static boolean runsAlongX(double towardX, double towardZ, boolean previous) {
        double ratio = previous ? TURN_AXIS_RATIO : 1D / TURN_AXIS_RATIO;
        return Math.abs(towardX) * ratio >= Math.abs(towardZ);
    }

    private static boolean flows(ReachStyle style) {
        return switch (style) {
            case RUN, RIFFLE, CASCADE, MOUTH -> true;
            case WATERFALL, POND_OUTLET, TIDAL -> false;
        };
    }
}
