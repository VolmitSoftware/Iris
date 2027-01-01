package art.arcane.iris.generation.hydrology.raster;

import art.arcane.iris.generation.hydrology.water.Reach;

import java.util.Arrays;

/** How a contour reach bends and falls along its course, averaged so neighbouring columns never see a jump. */
final class ReachTrend {
    private static final double TURN_SPAN_PER_WIDTH = 4D;
    private static final double MIN_TURN_SPAN = 16D;
    private static final double MAX_TURN_SPAN = 64D;
    static final double FULL_TURN_RADIANS = Math.toRadians(50D);
    private static final double AVERAGE_PER_SPAN = 0.4D;
    private static final double LEVEL_AVERAGE = 14D;
    private static final double VALLEY_LEVEL_AVERAGE = 45D;
    private static final double VALLEY_WIDTH_AVERAGE = 45D;
    private static final double FALL_SPAN = 40D;

    private final Reach reach;
    private final double[] along;
    private final double[] turns;
    private final double[] bends;
    private final double[] levels;
    private final double[] falls;
    private double[] narrowest;
    private final double[] valleyWidths;

    ReachTrend(Reach reach) {
        this.reach = reach;
        this.along = along(reach);
        this.turns = unknown(along.length);
        this.bends = unknown(along.length);
        this.levels = unknown(along.length);
        this.falls = unknown(along.length);
        this.valleyWidths = unknown(along.length);
    }

    /** 1 where the column lies inside a sharp bend, -1 outside one, 0 beside a straight stretch. */
    double inside(ReachCursor.Choice choice) {
        double bend = between(choice, bend(choice.segment), bend(choice.segment + 1));
        return Math.clamp(side(choice) * bend / FULL_TURN_RADIANS, -1D, 1D);
    }

    /** The planned water level with its steps spread into a slope. */
    double level(ReachCursor.Choice choice) {
        return between(choice, level(choice.segment), level(choice.segment + 1));
    }

    /** Blocks along the channel from the column to where the reach ends in the next one. */
    double toEnd(ReachCursor.Choice choice) {
        return along[along.length - 1] - between(choice, along[choice.segment], along[choice.segment + 1]);
    }

    /** Blocks the channel falls per block beside the column. */
    double fall(ReachCursor.Choice choice) {
        return between(choice, fall(choice.segment), fall(choice.segment + 1));
    }

    /** The half-width that sets the size of the valley: the pools below falls left out, and never above the channel's own half-width. */
    double valleyWidth(ReachCursor.Choice choice) {
        return between(choice, valleyWidth(choice.segment), valleyWidth(choice.segment + 1));
    }

    private double valleyWidth(int point) {
        if (Double.isNaN(valleyWidths[point])) {
            double total = 0D;
            double weights = 0D;
            if (narrowest == null) {
                narrowest = narrowestWidths();
            }
            int last = last(point, VALLEY_WIDTH_AVERAGE);
            for (int near = first(point, VALLEY_WIDTH_AVERAGE); near <= last; near++) {
                double weight = 1D - Math.abs(along[near] - along[point]) / (VALLEY_WIDTH_AVERAGE + 1D);
                total += weight * narrowest[near];
                weights += weight;
            }
            valleyWidths[point] = total / weights;
        }
        return valleyWidths[point];
    }

    // The ends of the averaging window only move forward. Keep its candidate minima
    // in increasing width order, each point entering and leaving the queue once.
    private double[] narrowestWidths() {
        float[] widths = reach.halfWidth();
        double[] minima = new double[along.length];
        int[] queue = new int[along.length];
        int head = 0;
        int tail = 0;
        int next = 0;
        for (int point = 0; point < along.length; point++) {
            while (head < tail && along[point] - along[queue[head]] > VALLEY_WIDTH_AVERAGE) {
                head++;
            }
            while (next < along.length && along[next] - along[point] <= VALLEY_WIDTH_AVERAGE) {
                while (head < tail && Float.compare(widths[queue[tail - 1]], widths[next]) >= 0) {
                    tail--;
                }
                queue[tail++] = next++;
            }
            minima[point] = widths[queue[head]];
        }
        return minima;
    }

    /** Taken from the smoothed level: a planned step entering the span would change the slope, and the valley with it, within one block. */
    private double fall(int point) {
        if (Double.isNaN(falls[point])) {
            int back = first(point, FALL_SPAN);
            int ahead = last(point, FALL_SPAN);
            falls[point] = Math.max(0D, level(back) - level(ahead)) / Math.max(1D, along[ahead] - along[back]);
        }
        return falls[point];
    }

    /** Blocks the planned water falls per block around a point. */
    double slope(int point, double span) {
        int back = first(point, span);
        int ahead = last(point, span);
        return Math.max(0D, reach.grade()[back] - reach.grade()[ahead]) / Math.max(1D, along[ahead] - along[back]);
    }

    /** The averaged turn around a point in radians, above zero where the channel turns to its right. */
    double bend(int point) {
        if (Double.isNaN(bends[point])) {
            double total = 0D;
            int count = 0;
            double average = AVERAGE_PER_SPAN * turnSpan(point);
            for (int near = first(point, average); near < along.length && along[near] <= along[point] + average; near++) {
                total += turn(near);
                count++;
            }
            bends[point] = total / count;
        }
        return bends[point];
    }

    private double level(int point) {
        if (Double.isNaN(levels[point])) {
            double total = 0D;
            double weights = 0D;
            double average = reach.tier().form().hasValley() ? VALLEY_LEVEL_AVERAGE : LEVEL_AVERAGE;
            for (int near = first(point, average); near < along.length && along[near] <= along[point] + average; near++) {
                double weight = 1D - Math.abs(along[near] - along[point]) / (average + 1D);
                total += weight * reach.grade()[near];
                weights += weight;
            }
            levels[point] = total / weights;
        }
        return levels[point];
    }

    /** The turn at a point, faded out toward the ends of the reach where only a stub of the bend is known. */
    private double turn(int point) {
        if (Double.isNaN(turns[point])) {
            double span = turnSpan(point);
            int back = first(point, span);
            int ahead = last(point, span);
            double known = Math.min(along[point] - along[back], along[ahead] - along[point]) / span;
            double inX = reach.xs()[point] - reach.xs()[back];
            double inZ = reach.zs()[point] - reach.zs()[back];
            double outX = reach.xs()[ahead] - reach.xs()[point];
            double outZ = reach.zs()[ahead] - reach.zs()[point];
            turns[point] = Math.min(1D, known) * Math.atan2(inX * outZ - inZ * outX, inX * outX + inZ * outZ);
        }
        return turns[point];
    }

    private double turnSpan(int point) {
        return Math.clamp(TURN_SPAN_PER_WIDTH * reach.halfWidth()[point], MIN_TURN_SPAN, MAX_TURN_SPAN);
    }

    private int first(int point, double span) {
        int at = point;
        while (at > 0 && along[point] - along[at - 1] <= span) {
            at--;
        }
        return at;
    }

    private int last(int point, double span) {
        int at = point;
        while (at + 1 < along.length && along[at + 1] - along[point] <= span) {
            at++;
        }
        return at;
    }

    /** 1 on the bank to the right of the flow, -1 on the left one. */
    double side(ReachCursor.Choice choice) {
        int segment = choice.segment;
        double alongX = reach.xs()[segment + 1] - reach.xs()[segment];
        double alongZ = reach.zs()[segment + 1] - reach.zs()[segment];
        return Math.signum(alongX * (choice.z - reach.zs()[segment]) - alongZ * (choice.x - reach.xs()[segment]));
    }

    private static double between(ReachCursor.Choice choice, double start, double end) {
        return start + choice.t * (end - start);
    }

    static double[] along(Reach reach) {
        float[] xs = reach.xs();
        float[] zs = reach.zs();
        double[] along = new double[xs.length];
        for (int point = 1; point < xs.length; point++) {
            along[point] = along[point - 1] + Math.hypot(xs[point] - xs[point - 1], zs[point] - zs[point - 1]);
        }
        return along;
    }

    private static double[] unknown(int length) {
        double[] values = new double[length];
        Arrays.fill(values, Double.NaN);
        return values;
    }
}
