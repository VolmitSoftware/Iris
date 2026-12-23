package art.arcane.iris.generation.hydrology.water;

import art.arcane.iris.generation.hydrology.grid.CellHash;

import java.util.function.DoubleUnaryOperator;

/**
 * The bends of one river along its smoothed valley line. The heading swings around the valley's own direction, and every half bend
 * draws its own length and angle. Where the river passes an anchor the bend crosses the valley line at an angle drawn from that anchor
 * alone, so two planning windows that share the anchor draw one unbroken river.
 */
final class WindingBends {
    private static final int STEPS = 24;
    private static final double MEAN_SWING = 0.68D;
    private static final double SWING_SPREAD = 1.1D;
    private static final double LENGTH_SPREAD = 0.9D;
    private static final double MAX_HEADING = Math.toRadians(85D);
    private static final long SALT_SIDE = 0x57494e44534944L;
    private static final long SALT_SWING = 0x57494e44535749L;
    private static final long SALT_LENGTH = 0x57494e444c454eL;

    private final HydrologyTier.Meander meander;
    private final DoubleUnaryOperator calm;

    /** @param calm share of the full bend angle the river takes at a distance along its valley line, 1 on flat land */
    WindingBends(HydrologyTier.Meander meander, DoubleUnaryOperator calm) {
        this.meander = meander;
        this.calm = calm;
    }

    /** Where the river crosses its valley line: at an anchor every window agrees on, or at a free end of the river. */
    record Crossing(double along, long hash, boolean anchored) {
        private double side() {
            return CellHash.unit(CellHash.mix(hash, SALT_SIDE, 0, 0)) < 0.5D ? -1D : 1D;
        }
    }

    /** Offsets from the valley line at rising distances along it. */
    record Swing(double[] along, double[] lateral) {
        double at(double distance) {
            int low = 0;
            int high = along.length - 1;
            while (high - low > 1) {
                int middle = (low + high) >>> 1;
                if (along[middle] <= distance) {
                    low = middle;
                } else {
                    high = middle;
                }
            }
            double span = along[high] - along[low];
            double share = span <= 0D ? 0D : Math.clamp((distance - along[low]) / span, 0D, 1D);
            return lateral[low] + share * (lateral[high] - lateral[low]);
        }
    }

    /** The bends between two crossings, about {@code bendLength} blocks of valley per full pair of bends. */
    Swing between(Crossing start, Crossing end, double bendLength) {
        double length = end.along() - start.along();
        int count = halfBends(start, end, length, bendLength);
        double[] along = new double[count * STEPS + 1];
        double[] lateral = new double[count * STEPS + 1];
        double[] edges = edges(start, end, length, count);
        double side = start.anchored() || !end.anchored() ? start.side() : end.side() * (count % 2 == 0 ? 1D : -1D);
        double angle = angle(start, 0, edges[0]);
        for (int bend = 0; bend < count; bend++) {
            double next = bend == count - 1 ? angle(end, 0, edges[count]) : angle(start, bend + 1, edges[bend + 1]);
            halfBend(along, lateral, bend, new HalfBend(edges[bend], edges[bend + 1], side, angle, next));
            side = -side;
            angle = next;
        }
        along[along.length - 1] = end.along();
        return new Swing(along, lateral);
    }

    private static int halfBends(Crossing start, Crossing end, double length, double bendLength) {
        double wanted = 2D * length / bendLength;
        if (!start.anchored() || !end.anchored()) {
            return Math.max(1, (int) Math.round(wanted));
        }
        int parity = start.side() == end.side() ? 0 : 1;
        int count = parity + 2 * (int) Math.round((wanted - parity) / 2D);
        return count < 1 ? 2 - parity : count;
    }

    private double[] edges(Crossing start, Crossing end, double length, int count) {
        double[] edges = new double[count + 1];
        for (int bend = 0; bend < count; bend++) {
            double drawn = 2D * CellHash.unit(CellHash.mix(start.hash(), SALT_LENGTH, bend, 0)) - 1D;
            edges[bend + 1] = edges[bend] + Math.exp(LENGTH_SPREAD * meander.irregularity() * drawn);
        }
        double scale = length / edges[count];
        for (int bend = 0; bend < count; bend++) {
            edges[bend] = start.along() + edges[bend] * scale;
        }
        edges[count] = end.along();
        return edges;
    }

    private double angle(Crossing crossing, int bend, double along) {
        double drawn = 2D * CellHash.unit(CellHash.mix(crossing.hash(), SALT_SWING, bend, 0)) - 1D;
        double swing = Math.max(0D, MEAN_SWING + SWING_SPREAD * meander.irregularity() * drawn);
        return Math.toRadians(meander.angleDegrees()) * swing * calm.applyAsDouble(along);
    }

    private void halfBend(double[] along, double[] lateral, int bend, HalfBend half) {
        double[] forward = new double[STEPS + 1];
        double[] aside = new double[STEPS + 1];
        for (int step = 1; step <= STEPS; step++) {
            double heading = heading(half, (step - 0.5D) / STEPS);
            forward[step] = forward[step - 1] + Math.cos(heading);
            aside[step] = aside[step - 1] + Math.sin(heading);
        }
        double scale = (half.end() - half.start()) / forward[STEPS];
        for (int step = 0; step <= STEPS; step++) {
            double drift = aside[STEPS] * step / STEPS;
            along[bend * STEPS + step] = half.start() + forward[step] * scale;
            lateral[bend * STEPS + step] = (aside[step] - drift) * scale;
        }
    }

    private double heading(HalfBend half, double share) {
        double angle = half.startAngle() + share * (half.endAngle() - half.startAngle());
        double phase = Math.PI * (share + 0.5D);
        double cubed = angle * angle * angle;
        double turn = angle * Math.sin(phase) + cubed * (meander.skew() * Math.cos(3D * phase) - meander.fatness() * Math.sin(3D * phase));
        return half.side() * Math.clamp(turn, -MAX_HEADING, MAX_HEADING);
    }

    private record HalfBend(double start, double end, double side, double startAngle, double endAngle) {
    }
}
