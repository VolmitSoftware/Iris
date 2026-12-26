package art.arcane.iris.generation.datapack.density;

import art.arcane.iris.generation.datapack.density.DensityProgram.Step;
import art.arcane.iris.generation.datapack.height.Heights;
import art.arcane.iris.generation.datapack.noise.BlendedNoise;
import art.arcane.iris.generation.datapack.noise.Interval;
import art.arcane.iris.generation.datapack.noise.WorldNoise;
import art.arcane.iris.generation.datapack.pack.DataFiles;
import art.arcane.iris.generation.datapack.pack.Json;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

/**
 * Turns density functions into a {@link DensityProgram}. It simplifies exactly as the game does, because a step that the
 * game leaves out or replaces can change the last digit.
 */
public final class DensityCompiler {
    private static final int NOTHING = -1;

    private final DensityNodes nodes;
    private final DensityParser parser;
    private final WorldNoise noise;
    private final Heights heights;
    private final Map<DensityNode, DensityNode> cells = new IdentityHashMap<>();
    private final Map<DensityNode, DensityNode> inlined = new IdentityHashMap<>();
    private final List<Map<DensityNode, DensityNode>> sliced = new ArrayList<>();
    private final Map<DensityNode, Integer> lowered = new IdentityHashMap<>();
    private final Map<Step, Integer> known = new HashMap<>();
    private final List<Step> steps = new ArrayList<>();
    private final List<DensityProgram.ScaledNoise> noises = new ArrayList<>();
    private final List<BlendedNoise> blended = new ArrayList<>();
    private final List<DensityDetail.Distance> distances = new ArrayList<>();
    private final List<Ramp> ramps = new ArrayList<>();
    private final List<SplineCurve> splines = new ArrayList<>();
    private final List<DensityProgram.Branches> branches = new ArrayList<>();
    private final List<Upscaler> upscalers = new ArrayList<>();
    private final List<DensityDetail.Upscale> cellSizes = new ArrayList<>();
    private boolean usesIslands;

    public DensityCompiler(DataFiles files, WorldNoise noise, Heights heights) {
        nodes = new DensityNodes(noise::parameters);
        parser = new DensityParser(files, nodes);
        this.noise = noise;
        this.heights = heights;
        for (int axes = 0; axes <= DensityNode.ALL_AXES; axes++) {
            sliced.add(new IdentityHashMap<>());
        }
    }

    /** A function as other files hold it: a number, an id or an object. */
    public DensityNode parse(Json json) {
        return parser.parse(json);
    }

    public Interval range(DensityNode node) {
        return nodes.range(node);
    }

    /** Whether a function can change with the height. */
    public static boolean hasHeight(DensityNode node) {
        return (node.axes & DensityNode.Y) != 0;
    }

    /** The step of the program that gives the function. */
    public int compile(DensityNode node) {
        return lower(optimize(node));
    }

    public DensityProgram finish() {
        DensityProgram.Tables tables = new DensityProgram.Tables(noises.toArray(new DensityProgram.ScaledNoise[0]),
                blended.toArray(new BlendedNoise[0]), usesIslands ? noise.islands() : null,
                distances.toArray(new DensityDetail.Distance[0]), ramps.toArray(new Ramp[0]), splines.toArray(new SplineCurve[0]),
                branches.toArray(new DensityProgram.Branches[0]), upscalers.toArray(new Upscaler[0]),
                cellSizes.toArray(new DensityDetail.Upscale[0]));
        return new DensityProgram(steps.toArray(new Step[0]), tables, cells.size());
    }

    private DensityNode optimize(DensityNode node) {
        return slice(inline(node), DensityNode.ALL_AXES);
    }

    private DensityNode inline(DensityNode node) {
        DensityNode done = inlined.get(node);
        if (done == null) {
            done = switch (node.op) {
                case REFERENCE -> inline(node.input());
                case CACHE -> cell(node.input());
                default -> withInputs(node, Arrays.stream(node.inputs).map(this::inline).toArray(DensityNode[]::new));
            };
            inlined.put(node, done);
        }
        return done;
    }

    private DensityNode cell(DensityNode input) {
        DensityNode cell = cells.get(input);
        if (cell == null) {
            DensityNode optimized = optimize(input);
            cell = nodes.node(DensityOp.CELL, new DensityDetail.Cell(cells.size()), optimized);
            cells.put(input, cell);
        }
        return cell;
    }

    /** Takes a function at 0 along the axes that it does not depend on, so that it is sampled there once. */
    private DensityNode slice(DensityNode node, int outerAxes) {
        if (node.isConstant()) {
            return node;
        }
        DensityNode done = sliced.get(outerAxes).get(node);
        if (done != null) {
            return done;
        }
        int axes = node.axes;
        done = node.op == DensityOp.CELL ? node
                : withInputs(node, Arrays.stream(node.inputs).map(input -> slice(input, axes)).toArray(DensityNode[]::new));
        int removed = outerAxes & ~axes;
        for (DensityNode inner = done; inner.op == DensityOp.SLICE; inner = inner.input()) {
            removed &= ~((DensityDetail.Slice) inner.detail).axis().bit();
        }
        done = removed(done, removed, DensityDetail.Axis.X);
        done = removed(done, removed, DensityDetail.Axis.Z);
        done = removed(done, removed, DensityDetail.Axis.Y);
        sliced.get(outerAxes).put(node, done);
        return done;
    }

    private DensityNode removed(DensityNode node, int axes, DensityDetail.Axis axis) {
        return (axes & axis.bit()) == 0 ? node : nodes.slice(axis, 0, node);
    }

    private DensityNode withInputs(DensityNode node, DensityNode[] inputs) {
        return inputs.length == 0 ? node : nodes.node(node.op, node.detail, inputs);
    }

    private int lower(DensityNode node) {
        Integer done = lowered.get(node);
        if (done == null) {
            done = step(node);
            lowered.put(node, done);
        }
        return done;
    }

    private int add(Step step) {
        Integer same = known.putIfAbsent(step, steps.size());
        if (same != null) {
            return same;
        }
        steps.add(step);
        return steps.size() - 1;
    }

    private int step(DensityNode node) {
        DensityNode[] inputs = node.inputs;
        return switch (node.op) {
            case CONSTANT -> constant(node.value());
            case BLEND_ALPHA -> constant(1F);
            case BLEND_OFFSET -> constant(0F);
            case BEARDIFIER -> add(Step.of(DensityProgram.BEARD, NOTHING));
            case NOISE -> noise(node);
            case SHIFT -> shift(node, 0.25D);
            case SHIFT_A -> shift(node, 0D);
            case SHIFT_B -> add(Step.of(DensityProgram.TURNED_NOISE, NOTHING, NOTHING, NOTHING, noise(node, 0.25D, 0.25D)));
            case END_OUTER_ISLANDS -> {
                usesIslands = true;
                yield add(Step.of(DensityProgram.ISLANDS, NOTHING));
            }
            case DISTANCE_TO_POINT -> table(DensityProgram.DISTANCE, distances, (DensityDetail.Distance) node.detail);
            case GRADIENT -> table(DensityProgram.RAMP, ramps, Ramp.of((DensityDetail.Gradient) node.detail, heights));
            case OLD_BLENDED_NOISE -> {
                blended.add(noise.blended(((DensityDetail.Blended) node.detail).shape()));
                yield add(Step.of(DensityProgram.BLENDED, NOTHING, NOTHING, NOTHING, blended.size() - 1));
            }
            case ABS, SQUARE, CUBE, SQRT, HALF_NEGATIVE, QUARTER_NEGATIVE, RECIPROCAL, NEGATE, SQUEEZE, LOG, SIGN ->
                    unary(node.op, lower(inputs[0]));
            case FLOOR, ROUND, CEIL, TRUNCATE -> inputs[1].isConstant() && inputs[1].value() == 1F
                    ? add(new Step(DensityProgram.ROUND, node.op, lower(inputs[0]), NOTHING, NOTHING, NOTHING, 0F, 0F))
                    : combine(node.op, inputs, 0F);
            case ADD, SUB, MUL, DIV -> arithmetic(node);
            case MIN, MAX -> bound(node);
            case POW -> power(node);
            case SPLINE -> spline(node);
            case LERP -> lerp(inputs);
            case CLAMP -> clamp(node);
            case RANGE_CHOICE -> {
                DensityDetail.Bounds bounds = (DensityDetail.Bounds) node.detail;
                yield add(new Step(DensityProgram.CHOICE, null, lower(inputs[0]), lower(inputs[1]), lower(inputs[2]), NOTHING,
                        bounds.min(), bounds.max()));
            }
            case INTERVAL_SELECT -> intervals(node);
            case CELL -> add(Step.of(DensityProgram.CELL, lower(inputs[0]), NOTHING, NOTHING, ((DensityDetail.Cell) node.detail).number()));
            case BLEND_DENSITY -> lower(inputs[0]);
            case UPSCALE -> upscale(node);
            case SLICE -> slice(node);
            case FIND_TOP_SURFACE -> {
                DensityDetail.Search search = (DensityDetail.Search) node.detail;
                int surface = add(Step.of(DensityProgram.TOP_SURFACE, lower(inputs[0]), lower(inputs[1]), search.cellHeight(),
                        search.lowerBound()));
                yield add(Step.of(DensityProgram.SLICE_Y, surface, NOTHING, NOTHING, 0));
            }
            case DOMAIN_WARP -> warp(inputs);
            case CACHE, REFERENCE -> throw new IllegalStateException(node.op + " has to be resolved before");
        };
    }

    private int constant(float value) {
        return add(Step.of(DensityProgram.CONSTANT, NOTHING, value, 0F));
    }

    private int unary(DensityOp op, int input) {
        return add(new Step(DensityProgram.UNARY, op, input, NOTHING, NOTHING, NOTHING, 0F, 0F));
    }

    private int combine(DensityOp op, DensityNode[] inputs, float limit) {
        return add(new Step(DensityProgram.COMBINE, op, lower(inputs[0]), lower(inputs[1]), NOTHING, NOTHING, limit, 0F));
    }

    private int calculate(int code, DensityNode input, float constant) {
        return add(Step.of(code, lower(input), constant, 0F));
    }

    private <T> int table(int code, List<T> table, T entry) {
        int index = table.indexOf(entry);
        if (index < 0) {
            index = table.size();
            table.add(entry);
        }
        return add(Step.of(code, NOTHING, NOTHING, NOTHING, index));
    }

    private int noise(DensityNode node, double scaleXz, double scaleY) {
        String id = ((DensityDetail.Noise) node.detail).id();
        for (int i = 0; i < noises.size(); i++) {
            DensityProgram.ScaledNoise other = noises.get(i);
            if (other.id().equals(id) && other.scaleXz() == scaleXz && other.scaleY() == scaleY) {
                return i;
            }
        }
        noises.add(new DensityProgram.ScaledNoise(id, noise.densityNoise(id), scaleXz, scaleY));
        return noises.size() - 1;
    }

    private int noise(DensityNode node) {
        DensityDetail.Noise detail = (DensityDetail.Noise) node.detail;
        int entry = noise(node, detail.scaleXz(), detail.scaleY());
        DensityNode[] shifts = node.inputs;
        if (shifts[0].isZero() && shifts[1].isZero() && shifts[2].isZero()) {
            return add(Step.of(DensityProgram.NOISE, NOTHING, NOTHING, NOTHING, entry));
        }
        return add(Step.of(DensityProgram.SHIFTED_NOISE, lower(shifts[0]), shifts[1].isZero() ? NOTHING : lower(shifts[1]),
                lower(shifts[2]), entry));
    }

    private int shift(DensityNode node, double scaleY) {
        int plain = add(Step.of(DensityProgram.NOISE, NOTHING, NOTHING, NOTHING, noise(node, 0.25D, scaleY)));
        return add(Step.of(DensityProgram.MULTIPLY, plain, 4F, 0F));
    }

    private int arithmetic(DensityNode node) {
        DensityNode left = node.inputs[0];
        DensityNode right = node.inputs[1];
        if (left.isConstant()) {
            return calculate(switch (node.op) {
                case ADD -> DensityProgram.ADD;
                case SUB -> DensityProgram.SUBTRACT_FROM;
                case MUL -> DensityProgram.MULTIPLY;
                default -> DensityProgram.DIVIDE;
            }, right, left.value());
        }
        if (right.isConstant()) {
            float value = right.value();
            return switch (node.op) {
                case ADD -> calculate(DensityProgram.ADD, left, value);
                case SUB -> calculate(DensityProgram.ADD, left, -value);
                case MUL -> calculate(DensityProgram.MULTIPLY, left, value);
                default -> calculate(DensityProgram.MULTIPLY, left, 1F / value);
            };
        }
        return combine(node.op, node.inputs, 0F);
    }

    private int bound(DensityNode node) {
        boolean min = node.op == DensityOp.MIN;
        DensityNode left = node.inputs[0];
        DensityNode right = node.inputs[1];
        Interval first = nodes.range(left);
        Interval second = nodes.range(right);
        if (min ? first.max() < second.min() : first.min() > second.max()) {
            return lower(left);
        }
        if (min ? second.max() < first.min() : second.min() > first.max()) {
            return lower(right);
        }
        int code = min ? DensityProgram.LOWER : DensityProgram.RAISE;
        if (left.isConstant()) {
            return calculate(code, right, left.value());
        }
        return right.isConstant() ? calculate(code, left, right.value())
                : combine(node.op, node.inputs, min ? second.min() : second.max());
    }

    private int power(DensityNode node) {
        DensityNode base = node.inputs[0];
        DensityNode exponent = node.inputs[1];
        if (base.isConstant()) {
            return calculate(DensityProgram.POWER_OF, exponent, base.value());
        }
        if (!exponent.isConstant()) {
            return combine(node.op, node.inputs, 0F);
        }
        float value = exponent.value();
        int input = lower(base);
        float size = Math.abs(value);
        if (size != 0.5F && size != 1F && size != 2F && size != 3F) {
            return add(Step.of(DensityProgram.POWER, input, value, 0F));
        }
        int result = size == 1F ? input
                : unary(size == 0.5F ? DensityOp.SQRT : size == 2F ? DensityOp.SQUARE : DensityOp.CUBE, input);
        return value >= 0F ? result : unary(DensityOp.RECIPROCAL, result);
    }

    private int clamp(DensityNode node) {
        DensityDetail.Bounds bounds = (DensityDetail.Bounds) node.detail;
        Interval input = nodes.range(node.input());
        boolean low = bounds.min() <= input.min();
        boolean high = bounds.max() >= input.max();
        if (low && high) {
            return lower(node.input());
        }
        if (high) {
            return calculate(DensityProgram.RAISE, node.input(), bounds.min());
        }
        return low ? calculate(DensityProgram.LOWER, node.input(), bounds.max())
                : add(Step.of(DensityProgram.CLAMP, lower(node.input()), bounds.min(), bounds.max()));
    }

    private int lerp(DensityNode[] inputs) {
        int alpha = lower(inputs[0]);
        if (inputs[1].isConstant()) {
            return add(new Step(DensityProgram.LERP, null, alpha, NOTHING, lower(inputs[2]), NOTHING, inputs[1].value(), 0F));
        }
        return inputs[2].isConstant()
                ? add(new Step(DensityProgram.LERP, null, alpha, lower(inputs[1]), NOTHING, NOTHING, 0F, inputs[2].value()))
                : add(Step.of(DensityProgram.LERP, alpha, lower(inputs[1]), lower(inputs[2]), NOTHING));
    }

    private int spline(DensityNode node) {
        int[] inputs = new int[node.inputs.length];
        for (int i = 0; i < inputs.length; i++) {
            inputs[i] = lower(node.inputs[i]);
        }
        splines.add(new SplineCurve((Spline.Points) ((DensityDetail.Curve) node.detail).spline(), inputs));
        return add(Step.of(DensityProgram.SPLINE, NOTHING, NOTHING, NOTHING, splines.size() - 1));
    }

    private int intervals(DensityNode node) {
        List<Float> values = ((DensityDetail.Thresholds) node.detail).values();
        float[] thresholds = new float[values.size()];
        int[] targets = new int[values.size() + 1];
        for (int i = 0; i < targets.length; i++) {
            targets[i] = lower(node.inputs[i + 1]);
            if (i < thresholds.length) {
                thresholds[i] = values.get(i);
            }
        }
        branches.add(new DensityProgram.Branches(thresholds, targets));
        return add(Step.of(DensityProgram.INTERVALS, lower(node.input()), NOTHING, NOTHING, branches.size() - 1));
    }

    private int upscale(DensityNode node) {
        DensityDetail.Upscale upscale = (DensityDetail.Upscale) node.detail;
        int index = cellSizes.indexOf(upscale);
        if (index < 0) {
            index = cellSizes.size();
            cellSizes.add(upscale);
            upscalers.add(Upscaler.of(upscale));
        }
        return add(Step.of(upscale.isNearest() ? DensityProgram.NEAREST : DensityProgram.UPSCALE, lower(node.input()), NOTHING, NOTHING, index));
    }

    private int slice(DensityNode node) {
        DensityDetail.Slice slice = (DensityDetail.Slice) node.detail;
        DensityNode input = node.input();
        if (input.op == DensityOp.SLICE && slice.axis() != DensityDetail.Axis.Y) {
            DensityDetail.Slice inner = (DensityDetail.Slice) input.detail;
            if (inner.axis() != DensityDetail.Axis.Y && inner.axis() != slice.axis()) {
                boolean outerX = slice.axis() == DensityDetail.Axis.X;
                return add(Step.of(DensityProgram.SLICE_XZ, lower(input.input()), outerX ? inner.coordinate() : slice.coordinate(), NOTHING,
                        outerX ? slice.coordinate() : inner.coordinate()));
            }
        }
        int code = switch (slice.axis()) {
            case X -> DensityProgram.SLICE_X;
            case Y -> DensityProgram.SLICE_Y;
            case Z -> DensityProgram.SLICE_Z;
        };
        return add(Step.of(code, lower(input), NOTHING, NOTHING, slice.coordinate()));
    }

    private int warp(DensityNode[] inputs) {
        int input = lower(inputs[0]);
        if (inputs[1].isConstant() && inputs[2].isConstant() && inputs[3].isConstant()) {
            return add(Step.of(DensityProgram.MOVE, input, (int) inputs[1].value(), (int) inputs[2].value(), (int) inputs[3].value()));
        }
        int x = lower(inputs[1]);
        int z = lower(inputs[3]);
        return (inputs[0].axes & DensityNode.Y) == 0 ? add(Step.of(DensityProgram.WARP_FLAT, input, x, NOTHING, z))
                : add(Step.of(DensityProgram.WARP, input, x, lower(inputs[2]), z));
    }
}
