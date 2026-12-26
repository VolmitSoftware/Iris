package art.arcane.iris.generation.datapack.density;

import art.arcane.iris.generation.datapack.noise.EndIslands;
import art.arcane.iris.generation.datapack.noise.Interval;
import art.arcane.iris.generation.datapack.noise.NoiseParameters;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

/** Makes the nodes of all density functions of a dimension and keeps equal ones together. */
final class DensityNodes {
    private static final DensityDetail NONE = new DensityDetail.None();

    private final Function<String, NoiseParameters> noises;
    private final Map<Integer, List<DensityNode>> nodes = new HashMap<>();

    DensityNodes(Function<String, NoiseParameters> noises) {
        this.noises = noises;
    }

    DensityNode constant(float value) {
        return node(DensityOp.CONSTANT, new DensityDetail.Value(value));
    }

    DensityNode node(DensityOp op, DensityNode... inputs) {
        return node(op, NONE, inputs);
    }

    DensityNode node(DensityOp op, DensityDetail detail, DensityNode... inputs) {
        DensityNode node = new DensityNode(op, detail, inputs, axes(op, detail, inputs));
        List<DensityNode> known = nodes.computeIfAbsent(node.hash(), hash -> new ArrayList<>(1));
        for (DensityNode other : known) {
            if (node.matches(other)) {
                return other;
            }
        }
        known.add(node);
        return node;
    }

    DensityNode slice(DensityDetail.Axis axis, int coordinate, DensityNode input) {
        return node(DensityOp.SLICE, new DensityDetail.Slice(axis, coordinate), input);
    }

    private static int axes(DensityOp op, DensityDetail detail, DensityNode[] inputs) {
        int axes = DensityNode.NO_AXES;
        for (DensityNode input : inputs) {
            axes |= input.axes;
        }
        return switch (op) {
            case BLEND_ALPHA, BLEND_OFFSET, SHIFT_A, SHIFT_B, END_OUTER_ISLANDS -> DensityNode.X | DensityNode.Z;
            case BEARDIFIER, SHIFT, DISTANCE_TO_POINT, OLD_BLENDED_NOISE -> DensityNode.ALL_AXES;
            case NOISE -> {
                DensityDetail.Noise noise = (DensityDetail.Noise) detail;
                int own = noise.scaleY() == 0D ? DensityNode.X | DensityNode.Z : DensityNode.ALL_AXES;
                yield axes | (noise.scaleXz() == 0D ? own & DensityNode.Y : own);
            }
            case GRADIENT -> ((DensityDetail.Gradient) detail).axis().bit();
            case SLICE -> axes & ~((DensityDetail.Slice) detail).axis().bit();
            case FIND_TOP_SURFACE -> axes & ~DensityNode.Y;
            default -> axes;
        };
    }

    Interval range(DensityNode node) {
        if (node.range == null) {
            node.range = find(node.op, node.detail, node.inputs);
        }
        return node.range;
    }

    private Interval find(DensityOp op, DensityDetail detail, DensityNode[] inputs) {
        return switch (op) {
            case CONSTANT -> Interval.exact(((DensityDetail.Value) detail).value());
            case BLEND_ALPHA -> Interval.of(0F, 1F);
            case BLEND_OFFSET, BEARDIFIER -> Interval.INFINITE;
            case NOISE -> noises.apply(((DensityDetail.Noise) detail).id()).range();
            case SHIFT, SHIFT_A, SHIFT_B -> Interval.mul(noises.apply(((DensityDetail.Noise) detail).id()).range(), Interval.exact(4F));
            case END_OUTER_ISLANDS -> EndIslands.RANGE;
            case DISTANCE_TO_POINT -> Interval.of(0F, Float.POSITIVE_INFINITY);
            case GRADIENT -> {
                DensityDetail.Gradient gradient = (DensityDetail.Gradient) detail;
                yield Interval.between(gradient.fromValue(), gradient.toValue());
            }
            case OLD_BLENDED_NOISE -> ((DensityDetail.Blended) detail).shape().range();
            case SPLINE -> {
                List<Interval> ranges = new ArrayList<>();
                for (DensityNode input : inputs) {
                    ranges.add(range(input));
                }
                yield ((DensityDetail.Curve) detail).spline().range(ranges);
            }
            case INTERVAL_SELECT -> {
                List<Interval> ranges = new ArrayList<>();
                for (int i = 1; i < inputs.length; i++) {
                    ranges.add(range(inputs[i]));
                }
                yield Interval.around(ranges);
            }
            case UPSCALE -> {
                DensityDetail.Upscale upscale = (DensityDetail.Upscale) detail;
                Interval alongZ = upscale.modeZ().range(range(inputs[0]), upscale.sizeZ());
                yield upscale.modeY().range(upscale.modeX().range(alongZ, upscale.sizeX()), upscale.sizeY());
            }
            case CACHE, BLEND_DENSITY, SLICE, DOMAIN_WARP, REFERENCE, CELL -> range(inputs[0]);
            default -> calculated(op, detail, inputs);
        };
    }

    private Interval calculated(DensityOp op, DensityDetail detail, DensityNode[] inputs) {
        Interval first = range(inputs[0]);
        return switch (op) {
            case ABS -> Interval.abs(first);
            case SQUARE -> Interval.square(first);
            case CUBE -> Interval.rising(first, value -> value * value * value);
            case SQRT -> Interval.pow(first, Interval.exact(0.5F));
            case HALF_NEGATIVE -> Interval.rising(first, value -> DensityMath.softened(value, 0.5F));
            case QUARTER_NEGATIVE -> Interval.rising(first, value -> DensityMath.softened(value, 0.25F));
            case RECIPROCAL -> Interval.reciprocal(first);
            case NEGATE -> Interval.sub(Interval.exact(0F), first);
            case SQUEEZE -> Interval.rising(first, DensityMath::squeezed);
            case LOG -> Interval.log(first);
            case SIGN -> Interval.sign(first);
            case FLOOR, ROUND, CEIL, TRUNCATE -> {
                Interval multiple = range(inputs[1]);
                yield Interval.mul(Interval.rising(Interval.div(first, multiple), value -> DensityMath.rounded(op, value)), multiple);
            }
            case ADD -> Interval.add(first, range(inputs[1]));
            case SUB -> Interval.sub(first, range(inputs[1]));
            case MUL -> Interval.mul(first, range(inputs[1]));
            case DIV -> Interval.div(first, range(inputs[1]));
            case MIN -> Interval.min(first, range(inputs[1]));
            case MAX -> Interval.max(first, range(inputs[1]));
            case POW -> Interval.pow(first, range(inputs[1]));
            case LERP -> Interval.lerp(first, range(inputs[1]), range(inputs[2]));
            case CLAMP -> {
                DensityDetail.Bounds bounds = (DensityDetail.Bounds) detail;
                yield Interval.clamp(first, bounds.min(), bounds.max());
            }
            case RANGE_CHOICE -> Interval.around(List.of(range(inputs[1]), range(inputs[2])));
            case FIND_TOP_SURFACE -> {
                int lowest = ((DensityDetail.Search) detail).lowerBound();
                yield Interval.of(lowest, Math.max(lowest, range(inputs[1]).max()));
            }
            default -> throw new IllegalStateException("No range for " + op);
        };
    }
}
