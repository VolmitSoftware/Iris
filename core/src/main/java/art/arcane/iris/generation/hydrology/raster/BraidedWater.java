package art.arcane.iris.generation.hydrology.raster;

import art.arcane.iris.generation.hydrology.grid.CellHash;
import art.arcane.iris.generation.hydrology.grid.NoiseLayer;
import art.arcane.iris.generation.hydrology.grid.ValueNoise;
import art.arcane.iris.generation.hydrology.water.HydrologyTier;
import art.arcane.iris.generation.hydrology.water.Reach;
import lombok.Getter;
import lombok.experimental.Accessors;

import java.util.ArrayList;
import java.util.List;

/**
 * The water inside the wide bed of one reach whose tier has a riverbed: a main line that leans to the outside of bends, and side arms
 * that leave it and come back. Every line is measured on its own, so the water keeps its width however it winds, and the land between two
 * lines is an island. Everything follows from the reach, so all chunks beside it draw the same water.
 */
final class BraidedWater {
    private static final double MIN_WATER = HydrologyTier.Contour.MIN_EDGE;
    private static final double LINE_CLEARANCE = 0.8D;
    private static final double STEEP_SLOPE = 0.12D;
    private static final double SLOPE_SPAN = 30D;
    private static final double BED_LOST_ON_STEEP = 0.6D;
    private static final double WATER_LOST_ON_STEEP = 0.3D;
    private static final double BEND_WIDENING = HydrologyTier.Riverbed.BEND_WIDENING;
    private static final double PIN_LENGTH = 40D;
    private static final double PIN_PER_WIDTH = 1.5D;
    private static final double BANK_STRIP = 1D;
    private static final double BANK_STRIP_PER_WIDTH = 0.4D;

    private static final double ARM_MIN_BED = 4D;
    private static final double ARM_LENGTH_PER_WIDTH = 6D;
    private static final double ARM_MIN_LENGTH = 30D;
    private static final double ARM_MAX_LENGTH = 150D;
    private static final double ARM_SHORTEST = 0.7D;
    private static final double ARM_LONGEST = 1.8D;
    private static final double ARM_GAP_SHORTEST = 0.35D;
    private static final double ARM_GAP_LONGEST = 1.1D;
    private static final double ARM_LEAVE_SHARE = 0.28D;
    private static final double ARM_CLEARANCE = 2.5D;
    private static final double ARM_MIN_WATER = 0.8D;
    private static final double ARM_NEAREST = 0.5D;
    private static final double ARM_FARTHEST = HydrologyTier.Riverbed.WIDEST_ARM;
    private static final double ARM_WANDER = 0.12D;
    private static final double ARM_DEPTH = 0.6D;
    private static final double ARM_MAX_STEEPNESS = 0.5D;
    private static final int ARM_SAME_SIDE_EVERY = 3;

    private static final int COARSE_STEP = 4;
    private static final int EDGE_SCALE = 4;
    private static final int SHORE_SCALE = 9;
    private static final double FULL_RAGGED_WIDTH = 6D;
    private static final double EDGE_SWING = 0.5D;
    private static final double SHORE_SWING = 0.9D;
    private static final double BED_EDGE_SWING = 0.9D;
    private static final double BED_SHORE_SWING = 1.5D;
    private static final double NARROWEST_ISLAND = 2D;

    private static final double BAR_FLAT = 1.5D;
    private static final double BAR_WIDTH = 6D;
    private static final double BAR_RISE = 0.2D;
    private static final double BAR_SWING = 0.45D;
    private static final double BAR_CREST = 1.6D;
    private static final int BAR_SCALE = 12;
    private static final double BARE_SHORE = 3.5D;
    private static final double GROWN_HEIGHT = 0.5D;
    private static final int GROWTH_SCALE = 8;

    private static final long SALT_WANDER = 0x4252414957414eL;
    private static final long SALT_WIDTH = 0x42524149574944L;
    private static final long SALT_ARM = 0x42524149_41524dL;
    private static final long SALT_ARM_WANDER = 0x4252414941574eL;
    private static final long SALT_EDGE = 0x42524149454447L;
    private static final long SALT_SHORE = 0x42524149_534852L;
    private static final long SALT_BAR = 0x42524149424152L;
    private static final long SALT_GROWTH = 0x42524149475257L;

    private final Reach reach;
    private final ReachTrend trend;
    private final HydrologyTier.Riverbed riverbed;
    private final long seed;
    private final NoiseLayer edgeNoise;
    private final NoiseLayer shoreNoise;
    private final double[] along;
    private final double[] steep;
    private final double[] bed;
    private final List<Line> lines = new ArrayList<>();
    private final Nearest nearest = new Nearest();
    private final Spot lastSpot = new Spot();
    private double lastX = Double.NaN;
    private double lastZ;
    private int lastSegment;
    private double lastT;

    BraidedWater(Reach reach, ReachTrend trend, long seed) {
        this.reach = reach;
        this.trend = trend;
        this.riverbed = reach.tier().form().riverbed();
        this.seed = seed;
        this.edgeNoise = new NoiseLayer(seed, SALT_EDGE);
        this.shoreNoise = new NoiseLayer(seed, SALT_SHORE);
        this.along = ReachTrend.along(reach);
        this.steep = new double[along.length];
        this.bed = new double[along.length];
        for (int point = 0; point < along.length; point++) {
            steep[point] = Math.min(1D, trend.slope(point, SLOPE_SPAN) / STEEP_SLOPE);
            bed[point] = Math.max(MIN_WATER, reach.halfWidth()[point] * (1D - BED_LOST_ON_STEEP * steep[point]));
        }
        Line main = mainLine();
        lines.add(main);
        addArms(main);
    }

    /** Where a column lies in the bed. The reach reuses this result on the next lookup. */
    @Getter
    @Accessors(fluent = true)
    static final class Spot {
        /** Blocks to the nearest water's edge, below zero in the water. */
        private double waterGap;
        /** Blocks to the edge of the bed, below zero inside it. */
        private double bedGap;
        private double halfWidth;
        /** Share of the water's depth on the nearest line. */
        private double deep;
        /** Blocks to the nearest line's middle, whichever line has its edge nearest. */
        private double midstream;

        double across() {
            return Math.clamp(1D + waterGap / Math.max(MIN_WATER, halfWidth), 0D, 1D);
        }
    }

    Spot spot(ReachCursor.Choice choice) {
        if (!isLast(choice)) {
            locate(choice);
            lastX = choice.x;
            lastZ = choice.z;
            lastSegment = choice.segment;
            lastT = choice.t;
        }
        return lastSpot;
    }

    private boolean isLast(ReachCursor.Choice choice) {
        return lastX == choice.x && lastZ == choice.z && lastSegment == choice.segment && lastT == choice.t;
    }

    private void locate(ReachCursor.Choice choice) {
        double half = between(choice, bed);
        double ragged = Math.min(1D, half / FULL_RAGGED_WIDTH);
        double edge = edgeNoise.at((int) choice.x, (int) choice.z, EDGE_SCALE) * ragged;
        double shore = shoreNoise.at((int) choice.x, (int) choice.z, SHORE_SCALE) * ragged;
        double waterGap = Double.POSITIVE_INFINITY;
        double nextGap = Double.POSITIVE_INFINITY;
        double width = MIN_WATER;
        double deep = 1D;
        double midstream = Double.POSITIVE_INFINITY;
        double at = between(choice, along);
        for (int index = 0; index < lines.size(); index++) {
            Line line = lines.get(index);
            if (!line.nearest(choice, along, at, nearest)) {
                continue;
            }
            midstream = Math.min(midstream, nearest.distance);
            double gap = nearest.distance - nearest.halfWidth - (EDGE_SWING * edge + SHORE_SWING * shore) * Math.min(1D, nearest.halfWidth / 2D);
            if (gap < waterGap) {
                nextGap = waterGap;
                waterGap = gap;
                width = nearest.halfWidth;
                deep = line.deep();
            } else {
                nextGap = Math.min(nextGap, gap);
            }
        }
        waterGap = Math.min(waterGap, waterGap + nextGap - NARROWEST_ISLAND);
        double strip = Math.min(BANK_STRIP + BANK_STRIP_PER_WIDTH * half, half);
        double bedGap = Math.min(choice.distance - half, waterGap - strip) - BED_EDGE_SWING * edge - BED_SHORE_SWING * shore;
        lastSpot.waterGap = waterGap;
        lastSpot.bedGap = bedGap;
        lastSpot.halfWidth = width;
        lastSpot.deep = deep;
        lastSpot.midstream = midstream;
    }

    /** Half-width of the whole bed beside the column, whatever water runs in it. */
    double bedHalfWidth(ReachCursor.Choice choice) {
        return between(choice, bed);
    }

    /** Blocks the dry bed stands above the water, so bars rise away from it. */
    double barHeight(ReachCursor.Choice choice) {
        double away = spot(choice).waterGap();
        double uneven = ValueNoise.at(seed, SALT_BAR, (int) choice.x, (int) choice.z, BAR_SCALE);
        double rise = BAR_RISE * Math.clamp(away - BAR_FLAT, 0D, BAR_WIDTH) + BAR_SWING * uneven * Math.clamp(away / BAR_WIDTH, 0D, 1D);
        return Math.clamp(rise, 0D, BAR_CREST);
    }

    /** Whether the bank has grown over this dry part of the bed. */
    boolean overgrown(ReachCursor.Choice choice) {
        if (spot(choice).waterGap() < BARE_SHORE || barHeight(choice) < GROWN_HEIGHT) {
            return false;
        }
        return (1D + patches((int) choice.x, (int) choice.z)) / 2D < riverbed.overgrown();
    }

    /** Rounded patches: two layers of noise, each on its own turned grid, so no straight grid line shows. */
    private double patches(int x, int z) {
        double wide = ValueNoise.at(seed, SALT_GROWTH, (int) Math.round(0.8D * x - 0.6D * z), (int) Math.round(0.6D * x + 0.8D * z), GROWTH_SCALE);
        double fine = ValueNoise.at(seed, SALT_GROWTH, (int) Math.round(0.6D * x + 0.8D * z), (int) Math.round(0.6D * z - 0.8D * x), GROWTH_SCALE / 2);
        return (2D * wide + fine) / 3D;
    }

    private double between(ReachCursor.Choice choice, double[] values) {
        return values[choice.segment] + choice.t * (values[choice.segment + 1] - values[choice.segment]);
    }

    private Line mainLine() {
        int count = along.length;
        double[] offset = new double[count];
        double[] half = new double[count];
        double length = along[count - 1];
        for (int point = 0; point < count; point++) {
            int x = Math.round(reach.xs()[point]);
            int z = Math.round(reach.zs()[point]);
            int scale = lineScale(point);
            double bend = Math.clamp(trend.bend(point) / ReachTrend.FULL_TURN_RADIANS, -1D, 1D);
            double water = riverbed.water() * reach.halfWidth()[point] * (1D - WATER_LOST_ON_STEEP * steep[point]);
            double swing = riverbed.variation() * ValueNoise.at(seed, SALT_WIDTH, x, z, Math.max(8, scale * 3 / 5)) + BEND_WIDENING * Math.abs(bend);
            double free = Math.max(0D, bed[point] - LINE_CLEARANCE * water);
            double pin = Math.min(PIN_LENGTH, PIN_PER_WIDTH * reach.halfWidth()[point] + 1D);
            double ends = smoothStep(Math.min(along[point], length - along[point]) / pin);
            double wanted = -riverbed.lean() * bend + riverbed.wander() * ValueNoise.at(seed, SALT_WANDER, x, z, scale);
            offset[point] = free * Math.clamp(wanted, -1D, 1D) * ends;
            half[point] = Math.max(MIN_WATER, Math.min(water * Math.exp(swing), bed[point]));
        }
        return line(0, offset, half, 1D);
    }

    private int lineScale(int point) {
        return (int) Math.clamp(Math.round(ARM_LENGTH_PER_WIDTH * reach.halfWidth()[point]), (long) ARM_MIN_LENGTH, (long) ARM_MAX_LENGTH);
    }

    private void addArms(Line main) {
        double length = along[along.length - 1];
        double mean = 0D;
        for (float width : reach.halfWidth()) {
            mean += width / reach.halfWidth().length;
        }
        if (riverbed.arms() == 0f || mean < ARM_MIN_BED) {
            return;
        }
        double unit = Math.clamp(ARM_LENGTH_PER_WIDTH * mean, ARM_MIN_LENGTH, ARM_MAX_LENGTH);
        double start = unit * draw(-1, 0) * ARM_GAP_LONGEST;
        for (int arm = 0; start < length - unit * ARM_SHORTEST; arm++) {
            double run = Math.min(unit * mix(ARM_SHORTEST, ARM_LONGEST, draw(arm, 1)), length - start);
            if (draw(arm, 2) < riverbed.arms()) {
                addArm(main, arm, start, start + run);
            }
            start += run * mix(ARM_GAP_SHORTEST, ARM_GAP_LONGEST, draw(arm, 3));
        }
    }

    private void addArm(Line main, int arm, double start, double end) {
        int first = pointAt(start);
        int last = pointAt(end);
        int count = last - first + 1;
        if (count < 2 * COARSE_STEP || steepness(first, last) > ARM_MAX_STEEPNESS) {
            return;
        }
        double side = main.offset()[(first + last) / 2] > 0D ? -1D : 1D;
        if (arm % ARM_SAME_SIDE_EVERY == ARM_SAME_SIDE_EVERY - 1) {
            side = -side;
        }
        double size = mix(riverbed.smallestArm(), riverbed.largestArm(), draw(arm, 4));
        double out = mix(ARM_NEAREST, ARM_FARTHEST, draw(arm, 5));
        double[] offset = new double[count];
        double[] half = new double[count];
        for (int step = 0; step < count; step++) {
            int point = first + step;
            double share = (along[point] - along[first]) / Math.max(1D, along[last] - along[first]);
            double leave = smoothStep(Math.min(share, 1D - share) / ARM_LEAVE_SHARE);
            double water = main.halfWidth()[point];
            half[step] = Math.max(ARM_MIN_WATER, water * size);
            double apart = Math.max(water + half[step] + ARM_CLEARANCE, out * bed[point]);
            double wander = ARM_WANDER * bed[point] * ValueNoise.at(seed, SALT_ARM_WANDER + arm, Math.round(reach.xs()[point]), Math.round(reach.zs()[point]),
                    Math.max(8, lineScale(point) * 2 / 5));
            double far = Math.clamp(main.offset()[point] + side * apart + wander, -ARM_FARTHEST * bed[point], ARM_FARTHEST * bed[point]);
            offset[step] = main.offset()[point] + (far - main.offset()[point]) * leave;
        }
        lines.add(line(first, offset, half, ARM_DEPTH));
    }

    private double steepness(int first, int last) {
        double total = 0D;
        for (int point = first; point <= last; point++) {
            total += steep[point];
        }
        return total / (last - first + 1);
    }

    private int pointAt(double distance) {
        int point = 0;
        while (point < along.length - 1 && along[point] < distance) {
            point++;
        }
        return point;
    }

    private double draw(int arm, int choice) {
        return CellHash.unit(CellHash.mix(reach.id(), SALT_ARM, arm, choice));
    }

    private Line line(int first, double[] offset, double[] half, double deep) {
        double[] xs = new double[offset.length];
        double[] zs = new double[offset.length];
        double furthest = 0D;
        for (int step = 0; step < offset.length; step++) {
            int point = first + step;
            int before = Math.max(0, point - 1);
            int after = Math.min(along.length - 1, point + 1);
            double dx = reach.xs()[after] - reach.xs()[before];
            double dz = reach.zs()[after] - reach.zs()[before];
            double run = Math.max(1e-6D, Math.hypot(dx, dz));
            xs[step] = reach.xs()[point] - offset[step] * dz / run;
            zs[step] = reach.zs()[point] + offset[step] * dx / run;
            furthest = Math.max(furthest, Math.abs(offset[step]));
        }
        return new Line(first, xs, zs, offset, half, deep, furthest);
    }

    private static double mix(double from, double to, double share) {
        return from + share * (to - from);
    }

    private static double smoothStep(double value) {
        double share = Math.clamp(value, 0D, 1D);
        return share * share * (3D - 2D * share);
    }

    private static final class Nearest {
        private double distance;
        private double halfWidth;
    }

    /** One line of water, with a point for every point of the reach from {@code first} on. */
    private record Line(int first, double[] xs, double[] zs, double[] offset, double[] halfWidth, double deep, double furthest) {
        /** Writes the nearest place on this line. Returns false where the line does not run beside the column. */
        boolean nearest(ReachCursor.Choice choice, double[] along, double at, Nearest result) {
            double window = choice.distance + 2D * furthest + 1D;
            // A search that cannot pass the arm's first or last point would clamp to an empty interval.
            int last = first + xs.length - 1;
            if (choice.segment < first && along[first] - at >= window
                    || choice.segment >= last && at - along[last] >= window) {
                return false;
            }
            int from = choice.segment - first;
            int to = from + 1;
            while (from > 0 && at - along[first + from] < window) {
                from--;
            }
            while (to < xs.length - 1 && along[first + to] - at < window) {
                to++;
            }
            from = Math.clamp(from, 0, xs.length - 1);
            to = Math.clamp(to, 0, xs.length - 1);
            if (from == to) {
                return false;
            }
            int best = from;
            double bestSquared = Double.POSITIVE_INFINITY;
            for (int point = from; point <= to; point += COARSE_STEP) {
                double squared = squared(point, choice);
                if (squared < bestSquared) {
                    bestSquared = squared;
                    best = point;
                }
            }
            refine(choice, Math.max(from, best - COARSE_STEP), Math.min(to, best + COARSE_STEP), result);
            return true;
        }

        private double squared(int point, ReachCursor.Choice choice) {
            double dx = choice.x - xs[point];
            double dz = choice.z - zs[point];
            return dx * dx + dz * dz;
        }

        private void refine(ReachCursor.Choice choice, int from, int to, Nearest result) {
            double bestSquared = Double.POSITIVE_INFINITY;
            double width = 0D;
            for (int segment = from; segment < to; segment++) {
                double dx = xs[segment + 1] - xs[segment];
                double dz = zs[segment + 1] - zs[segment];
                double length = dx * dx + dz * dz;
                double t = length == 0D ? 0D : Math.clamp(((choice.x - xs[segment]) * dx + (choice.z - zs[segment]) * dz) / length, 0D, 1D);
                double offX = choice.x - xs[segment] - t * dx;
                double offZ = choice.z - zs[segment] - t * dz;
                double squared = offX * offX + offZ * offZ;
                if (squared < bestSquared) {
                    bestSquared = squared;
                    width = halfWidth[segment] + t * (halfWidth[segment + 1] - halfWidth[segment]);
                }
            }
            result.distance = Math.sqrt(bestSquared);
            result.halfWidth = width;
        }
    }
}
