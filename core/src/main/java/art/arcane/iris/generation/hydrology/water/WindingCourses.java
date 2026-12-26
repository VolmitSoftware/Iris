package art.arcane.iris.generation.hydrology.water;

import art.arcane.iris.generation.hydrology.config.IrisMeanderShape;
import art.arcane.iris.generation.hydrology.grid.CellHash;
import art.arcane.iris.generation.hydrology.grid.ClosedGround;
import art.arcane.iris.generation.hydrology.grid.DemGrid;
import art.arcane.iris.generation.hydrology.plan.WindowKey;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Draws the rivers whose tier has meander shape WINDING. A river is taken whole, from its source down through every place where a smaller
 * one joins it, instead of reach by reach. Its valley line is smoothed first, so the drainage grid does not show, and then swung in bends
 * whose length follows its width. Smaller rivers end where the drawn line of the bigger one now runs.
 */
final class WindingCourses {
    private static final double SPACING = ReachFitter.SPACING;
    private static final double WIDTH_SMOOTHING = 40D;
    private static final double SLOPE_SMOOTHING = 25D;
    private static final double STEEP_CALM = 0.25D;
    private static final double MIN_ANCHOR_GAP = 0.75D;
    private static final double END_CALM = 0.25D;
    private static final double PINNED_LENGTH = 2D;
    private static final double JOIN_LENGTH = 50D;
    private static final double JOIN_PER_WIDTH = 2D;
    private static final double SHORE_MARGIN = 2D;
    private static final double SHORE_RAMP = 16D;
    private static final double KERNEL_REACH = 3D;
    private static final double NUDGE_LENGTH = 32D;
    private static final double WINDOW_MARGIN = 0.5D;
    private static final long SALT_ANCHOR = 0x57494e44414e43L;

    private final DemGrid grid;
    private final List<ReachTracer.Chain> chains;
    private final int[] downstream;
    private final float[][] catchments;
    private final HydrologyTier[] tiers;
    private final PondLookup ponds;
    private final ClosedGround closed;
    private final long seed;
    private final int[] main;
    private final Course[] courses;

    private WindingCourses(DemGrid grid, List<ReachTracer.Chain> chains, float[][] catchments, HydrologyTier[] tiers, PondLookup ponds, ClosedGround closed,
                                          long seed) {
        this.grid = grid;
        this.chains = chains;
        this.downstream = ReachTracer.downstream(chains);
        this.catchments = catchments;
        this.tiers = tiers;
        this.ponds = ponds;
        this.closed = closed;
        this.seed = seed;
        this.main = mainFeeders();
        this.courses = new Course[chains.size()];
    }

    /** The line of one reach, about {@link ReachFitter#SPACING} blocks between points. */
    record Course(float[] xs, float[] zs, float[] heights, float[] catchment) {
    }

    /** The course of every chain, null for chains whose tier does not wind. */
    static Course[] draw(DemGrid grid, List<ReachTracer.Chain> chains, float[][] catchments, HydrologyTier[] tiers, PondLookup ponds, ClosedGround closed,
                                          long seed) {
        WindingCourses winding = new WindingCourses(grid, chains, catchments, tiers, ponds, closed, seed);
        for (int chain = 0; chain < tiers.length; chain++) {
            if (winding.winds(chain) && winding.courses[chain] == null) {
                winding.drawRiver(winding.mouthOf(chain));
            }
        }
        return winding.courses;
    }

    private boolean winds(int chain) {
        return tiers[chain].form().meander().shape() == IrisMeanderShape.WINDING;
    }

    private int[] mainFeeders() {
        int[] largest = new int[chains.size()];
        Arrays.fill(largest, -1);
        for (int feeder = 0; feeder < downstream.length; feeder++) {
            int receiver = downstream[feeder];
            if (receiver >= 0 && (largest[receiver] < 0 || bigger(feeder, largest[receiver]))) {
                largest[receiver] = feeder;
            }
        }
        return largest;
    }

    private boolean bigger(int feeder, int held) {
        float catchment = last(catchments[feeder]);
        float heldCatchment = last(catchments[held]);
        return catchment > heldCatchment || catchment == heldCatchment && chains.get(feeder).start() < chains.get(held).start();
    }

    /** The lowest chain of the river this chain belongs to. */
    private int mouthOf(int chain) {
        int mouth = chain;
        while (downstream[mouth] >= 0 && winds(downstream[mouth]) && main[downstream[mouth]] == mouth) {
            mouth = downstream[mouth];
        }
        return mouth;
    }

    private void drawRiver(int mouth) {
        int receiver = downstream[mouth];
        if (receiver >= 0 && winds(receiver) && courses[receiver] == null) {
            drawRiver(mouthOf(receiver));
        }
        List<Integer> river = new ArrayList<>(List.of(mouth));
        while (main[river.get(0)] >= 0 && winds(main[river.get(0)])) {
            river.add(0, main[river.get(0)]);
        }
        Valley valley = valley(river);
        double[] lateral = lateral(valley, river, tiers[mouth].form().meander());
        double[] xs = valley.xs().clone();
        double[] zs = valley.zs().clone();
        for (int point = 0; point < xs.length; point++) {
            double[] normal = valley.normal(point);
            xs[point] += lateral[point] * normal[0];
            zs[point] += lateral[point] * normal[1];
        }
        if (receiver >= 0 && courses[receiver] != null) {
            meet(valley, xs, zs, courses[receiver], tiers[mouth].halfWidth(last(catchments[mouth])));
        }
        for (int joint = 1; joint < river.size(); joint++) {
            keepInItsWindow(valley, xs, zs, valley.joints()[joint], chains.get(river.get(joint)).start());
        }
        for (int piece = 0; piece < river.size(); piece++) {
            Course course = cut(valley, xs, zs, valley.joints()[piece], valley.joints()[piece + 1]);
            clampInto(course, 0, chains.get(river.get(piece)).start());
            clampInto(course, course.xs().length - 1, chains.get(river.get(piece)).last());
            courses[river.get(piece)] = course;
        }
    }

    /**
     * Pulls the river back where smoothing or a bend carried a joint into another window than its drainage cell. A reach belongs to the
     * window its last point lies in, so a joint that changed sides would leave the reach to nobody.
     */
    private void keepInItsWindow(Valley valley, double[] xs, double[] zs, double joint, int cell) {
        WindowKey window = window(cell);
        double x = valley.at(xs, joint);
        double z = valley.at(zs, joint);
        double shiftX = inside(x, window.wx()) - x;
        double shiftZ = inside(z, window.wz()) - z;
        if (shiftX == 0D && shiftZ == 0D) {
            return;
        }
        double reach = NUDGE_LENGTH + Math.hypot(shiftX, shiftZ);
        int first = Math.max(0, (int) Math.floor((joint - reach) / valley.step()));
        int last = Math.min(xs.length - 1, (int) Math.ceil((joint + reach) / valley.step()));
        for (int point = first; point <= last; point++) {
            double share = smoothstep((reach - Math.abs(point * valley.step() - joint)) / (reach - valley.step()));
            xs[point] += share * shiftX;
            zs[point] += share * shiftZ;
        }
    }

    private void clampInto(Course course, int point, int cell) {
        WindowKey window = window(cell);
        course.xs()[point] = (float) inside(course.xs()[point], window.wx());
        course.zs()[point] = (float) inside(course.zs()[point], window.wz());
    }

    private static double inside(double block, int window) {
        double start = (double) window * WindowKey.SIZE;
        return Math.clamp(block, start, start + WindowKey.SIZE - WINDOW_MARGIN);
    }

    /** The river's drainage path every {@link #SPACING} blocks, smoothed by a share of its bend length. */
    private Valley valley(List<Integer> river) {
        int vertices = 1;
        for (int chain : river) {
            vertices += chains.get(chain).cells().length - 1;
        }
        double[][] raw = new double[4][vertices];
        double[] distance = new double[vertices];
        int[] jointVertex = new int[river.size() + 1];
        int vertex = 0;
        for (int piece = 0; piece < river.size(); piece++) {
            int[] cells = chains.get(river.get(piece)).cells();
            for (int cell = piece == 0 ? 0 : 1; cell < cells.length; cell++) {
                raw[0][vertex] = grid.blockX(cells[cell]);
                raw[1][vertex] = grid.blockZ(cells[cell]);
                raw[2][vertex] = grid.values()[cells[cell]];
                raw[3][vertex] = catchments[river.get(piece)][cell];
                distance[vertex] = vertex == 0 ? 0D : distance[vertex - 1] + Math.hypot(raw[0][vertex] - raw[0][vertex - 1], raw[1][vertex] - raw[1][vertex - 1]);
                vertex++;
            }
            jointVertex[piece + 1] = vertex - 1;
        }
        double length = distance[vertices - 1];
        int segments = Math.max(1, (int) Math.round(length / SPACING));
        double step = length / segments;
        double[][] even = new double[raw.length][];
        for (int value = 0; value < raw.length; value++) {
            even[value] = resampled(raw[value], distance, segments, step);
        }
        double[] joints = new double[jointVertex.length];
        for (int joint = 0; joint < joints.length; joint++) {
            joints[joint] = distance[jointVertex[joint]];
        }
        HydrologyTier.Meander meander = tiers[river.get(river.size() - 1)].form().meander();
        double[] bendLength = bendLengths(river, joints, even[3], step, meander);
        double[] sigma = new double[segments + 1];
        for (int point = 0; point <= segments; point++) {
            sigma[point] = meander.smoothing() * bendLength[point];
        }
        double[] xs = pinned(even[0], smoothed(even[0], sigma, step), sigma, step);
        double[] zs = pinned(even[1], smoothed(even[1], sigma, step), sigma, step);
        return new Valley(xs, zs, even[2], even[3], bendLength, joints, step);
    }

    private double[] bendLengths(List<Integer> river, double[] joints, double[] catchment, double step, HydrologyTier.Meander meander) {
        double[] lengths = new double[catchment.length];
        int piece = 0;
        for (int point = 0; point < lengths.length; point++) {
            while (piece < river.size() - 1 && point * step > joints[piece + 1]) {
                piece++;
            }
            double width = 2D * tiers[river.get(piece)].halfWidth((float) catchment[point]);
            lengths[point] = Math.clamp(meander.wavelength() * width, meander.shortestBend(), meander.longestBend());
        }
        double[] sigma = new double[lengths.length];
        Arrays.fill(sigma, WIDTH_SMOOTHING);
        return smoothed(lengths, sigma, step);
    }

    private double[] lateral(Valley valley, List<Integer> river, HydrologyTier.Meander meander) {
        int count = valley.xs().length;
        double length = valley.length();
        double[] calm = calm(valley, meander);
        List<WindingBends.Crossing> crossings = crossings(valley, river);
        WindingBends bends = new WindingBends(meander, along -> valley.at(calm, along));
        double[] lateral = new double[count];
        for (int index = 0; index + 1 < crossings.size(); index++) {
            WindingBends.Crossing start = crossings.get(index);
            WindingBends.Crossing end = crossings.get(index + 1);
            WindingBends.Swing swing = bends.between(start, end, valley.meanBendLength(start.along(), end.along()));
            for (int point = (int) Math.ceil(start.along() / valley.step()); point < count && point * valley.step() <= end.along(); point++) {
                lateral[point] = swing.at(point * valley.step());
            }
        }
        double[] open = roomToWind(valley, river);
        for (int point = 0; point < count; point++) {
            double ramp = Math.min(length / 2D, END_CALM * valley.bendLength()[point]);
            double along = point * valley.step();
            lateral[point] *= smoothstep(along / ramp) * smoothstep((length - along) / ramp) * open[point];
        }
        return lateral;
    }

    private static double[] calm(Valley valley, HydrologyTier.Meander meander) {
        double[] sigma = new double[valley.heights().length];
        Arrays.fill(sigma, SLOPE_SMOOTHING);
        double[] heights = smoothed(valley.heights(), sigma, valley.step());
        double[] calm = new double[heights.length];
        for (int point = 0; point < calm.length; point++) {
            int before = Math.max(0, point - 1);
            int after = Math.min(calm.length - 1, point + 1);
            double slope = Math.abs(heights[after] - heights[before]) / Math.max(1e-6D, (after - before) * valley.step());
            calm[point] = 1D - (1D - STEEP_CALM) * Math.min(1D, slope / meander.steepSlope());
        }
        return calm;
    }

    private List<WindingBends.Crossing> crossings(Valley valley, List<Integer> river) {
        List<WindingBends.Crossing> crossings = new ArrayList<>();
        crossings.add(new WindingBends.Crossing(0D, anchorHash(chains.get(river.get(0)).start()), false));
        for (int piece = 1; piece < river.size(); piece++) {
            int cell = chains.get(river.get(piece)).start();
            int[] above = chains.get(river.get(piece - 1)).cells();
            if (!window(above[above.length - 2]).equals(window(cell))) {
                keepApart(crossings, new WindingBends.Crossing(valley.joints()[piece], anchorHash(cell), true), valley);
            }
        }
        keepApart(crossings, new WindingBends.Crossing(valley.length(), anchorHash(chains.get(river.get(river.size() - 1)).last()), false), valley);
        return crossings;
    }

    /** Drops the anchor with the lower hash where two are too close for a bend. The free ends of the river always stay. */
    private static void keepApart(List<WindingBends.Crossing> crossings, WindingBends.Crossing next, Valley valley) {
        while (crossings.size() > 1) {
            WindingBends.Crossing held = crossings.get(crossings.size() - 1);
            double gap = MIN_ANCHOR_GAP * valley.at(valley.bendLength(), held.along());
            if (next.along() - held.along() >= gap) {
                break;
            }
            if (next.anchored() && next.hash() < held.hash()) {
                return;
            }
            crossings.remove(crossings.size() - 1);
        }
        crossings.add(next);
    }

    private long anchorHash(int cell) {
        return CellHash.mix(seed, SALT_ANCHOR, grid.blockX(cell), grid.blockZ(cell));
    }

    private WindowKey window(int cell) {
        return WindowKey.containing(grid.blockX(cell), grid.blockZ(cell));
    }

    private double[] roomToWind(Valley valley, List<Integer> river) {
        int count = valley.xs().length;
        double[] open = new double[count];
        Arrays.fill(open, 1D);
        if (ponds.isEmpty() && closed == ClosedGround.NONE) {
            return open;
        }
        int ramp = (int) Math.ceil(SHORE_RAMP / valley.step());
        double halfWidth = tiers[river.get(river.size() - 1)].halfWidth(last(catchments[river.get(river.size() - 1)]));
        for (int point = 0; point < count; point++) {
            if (!hemmedIn(valley, point, valley.bendLength()[point] / 4D + halfWidth + SHORE_MARGIN)) {
                continue;
            }
            for (int near = Math.max(0, point - ramp); near <= Math.min(count - 1, point + ramp); near++) {
                open[near] = Math.min(open[near], smoothstep(Math.abs(near - point) / (double) ramp));
            }
        }
        return open;
    }

    private boolean hemmedIn(Valley valley, int point, double reach) {
        double[] normal = valley.normal(point);
        for (double aside = -reach; aside <= reach; aside += SPACING) {
            int x = (int) Math.round(valley.xs()[point] + aside * normal[0]);
            int z = (int) Math.round(valley.zs()[point] + aside * normal[1]);
            if (ponds.at(x, z) >= 0 || closed.contains(x, z)) {
                return true;
            }
        }
        return false;
    }

    /** Leads the end of a river onto the start of the course it joins. */
    private static void meet(Valley valley, double[] xs, double[] zs, Course receiver, double halfWidth) {
        int end = xs.length - 1;
        double shiftX = receiver.xs()[0] - xs[end];
        double shiftZ = receiver.zs()[0] - zs[end];
        double reach = Math.min(valley.length(), JOIN_LENGTH + JOIN_PER_WIDTH * halfWidth + Math.hypot(shiftX, shiftZ));
        for (int point = 1; point <= end; point++) {
            double share = smoothstep(1D - (valley.length() - point * valley.step()) / reach);
            xs[point] += share * shiftX;
            zs[point] += share * shiftZ;
        }
        xs[end] = receiver.xs()[0];
        zs[end] = receiver.zs()[0];
    }

    private static Course cut(Valley valley, double[] xs, double[] zs, double start, double end) {
        int first = (int) Math.floor(start / valley.step()) + 1;
        int last = Math.max(first - 1, (int) Math.ceil(end / valley.step()) - 1);
        int size = last - first + 3;
        double[] along = new double[size];
        along[0] = start;
        for (int point = first; point <= last; point++) {
            along[point - first + 1] = point * valley.step();
        }
        along[size - 1] = end;
        double[][] line = new double[4][size];
        double[] drawn = new double[size];
        for (int point = 0; point < size; point++) {
            line[0][point] = valley.at(xs, along[point]);
            line[1][point] = valley.at(zs, along[point]);
            line[2][point] = valley.at(valley.heights(), along[point]);
            line[3][point] = valley.at(valley.catchment(), along[point]);
            drawn[point] = point == 0 ? 0D : drawn[point - 1] + Math.hypot(line[0][point] - line[0][point - 1], line[1][point] - line[1][point - 1]);
        }
        int segments = Math.max(1, (int) Math.round(drawn[size - 1] / SPACING));
        double step = drawn[size - 1] / segments;
        return new Course(floats(resampled(line[0], drawn, segments, step)), floats(resampled(line[1], drawn, segments, step)),
                floats(resampled(line[2], drawn, segments, step)), floats(resampled(line[3], drawn, segments, step)));
    }

    private static double[] resampled(double[] values, double[] distance, int segments, double step) {
        double[] even = new double[segments + 1];
        int segment = 0;
        for (int point = 0; point <= segments; point++) {
            double along = point * step;
            while (segment < values.length - 2 && distance[segment + 1] < along) {
                segment++;
            }
            double span = distance[segment + 1] - distance[segment];
            double share = span <= 0D ? 0D : Math.clamp((along - distance[segment]) / span, 0D, 1D);
            even[point] = values[segment] + share * (values[segment + 1] - values[segment]);
        }
        even[0] = values[0];
        even[segments] = values[values.length - 1];
        return even;
    }

    private static double[] smoothed(double[] values, double[] sigma, double step) {
        double[] smoothed = new double[values.length];
        for (int point = 0; point < values.length; point++) {
            double spread = sigma[point] / step;
            int reach = (int) Math.ceil(KERNEL_REACH * spread);
            double total = values[point];
            double weights = 1D;
            for (int offset = 1; offset <= reach; offset++) {
                double weight = Math.exp(-0.5D * offset * offset / (spread * spread));
                total += weight * (values[Math.max(0, point - offset)] + values[Math.min(values.length - 1, point + offset)]);
                weights += 2D * weight;
            }
            smoothed[point] = total / weights;
        }
        return smoothed;
    }

    /** Eases a smoothed line back onto its first and last point, which other water depends on. */
    private static double[] pinned(double[] raw, double[] smoothed, double[] sigma, double step) {
        int end = raw.length - 1;
        double length = end * step;
        double startShift = raw[0] - smoothed[0];
        double endShift = raw[end] - smoothed[end];
        double startReach = Math.min(length, Math.max(step, PINNED_LENGTH * sigma[0]));
        double endReach = Math.min(length, Math.max(step, PINNED_LENGTH * sigma[end]));
        double[] line = new double[raw.length];
        for (int point = 0; point <= end; point++) {
            double along = point * step;
            line[point] = smoothed[point] + startShift * smoothstep(1D - along / startReach) + endShift * smoothstep(1D - (length - along) / endReach);
        }
        return line;
    }

    private static double smoothstep(double value) {
        double share = Math.clamp(value, 0D, 1D);
        return share * share * (3D - 2D * share);
    }

    private static float[] floats(double[] values) {
        float[] floats = new float[values.length];
        for (int index = 0; index < values.length; index++) {
            floats[index] = (float) values[index];
        }
        return floats;
    }

    private static float last(float[] values) {
        return values[values.length - 1];
    }

    /** A river's smoothed valley line in even steps, with where each of its reaches starts and ends along it. */
    private record Valley(double[] xs, double[] zs, double[] heights, double[] catchment, double[] bendLength, double[] joints, double step) {
        double length() {
            return (xs.length - 1) * step;
        }

        double at(double[] values, double along) {
            double position = Math.clamp(along / step, 0D, values.length - 1D);
            int below = Math.min(values.length - 2, (int) position);
            return values[below] + (position - below) * (values[below + 1] - values[below]);
        }

        double[] normal(int point) {
            int before = Math.max(0, point - 1);
            int after = Math.min(xs.length - 1, point + 1);
            double dx = xs[after] - xs[before];
            double dz = zs[after] - zs[before];
            double run = Math.max(1e-6D, Math.hypot(dx, dz));
            return new double[]{-dz / run, dx / run};
        }

        double meanBendLength(double from, double to) {
            double total = 0D;
            int count = 0;
            for (double along = from; along <= to; along += step) {
                total += at(bendLength, along);
                count++;
            }
            return total / count;
        }
    }
}
