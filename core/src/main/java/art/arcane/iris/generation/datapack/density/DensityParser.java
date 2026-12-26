package art.arcane.iris.generation.datapack.density;

import art.arcane.iris.generation.datapack.height.Anchor;
import art.arcane.iris.generation.datapack.noise.BlendedNoise;
import art.arcane.iris.generation.datapack.pack.DataFile;
import art.arcane.iris.generation.datapack.pack.DataFiles;
import art.arcane.iris.generation.datapack.pack.DatapackException;
import art.arcane.iris.generation.datapack.pack.Json;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** Reads density functions: the entries of a registry by id, and those written inside of other files. */
final class DensityParser {
    static final String REGISTRY = "worldgen/density_function";
    private static final float LIMIT = 1000000F;

    private final DataFiles files;
    private final DensityNodes nodes;
    private final Map<String, DensityNode> read = new HashMap<>();
    private final Set<String> open = new LinkedHashSet<>();

    DensityParser(DataFiles files, DensityNodes nodes) {
        this.files = files;
        this.nodes = nodes;
    }

    /** A number, the id of an entry, or an object with a type. */
    DensityNode parse(Json json) {
        if (json.isNumber()) {
            return nodes.constant(value(json));
        }
        return json.isString() ? reference(DataFiles.fullId(json.asString())) : typed(json);
    }

    private DensityNode reference(String id) {
        DensityNode known = read.get(id);
        if (known != null) {
            return known;
        }
        if (!open.add(id)) {
            throw new IllegalArgumentException("density functions refer to each other in a circle: " + String.join(" > ", open) + " > " + id);
        }
        DataFile file = files.get(REGISTRY, id);
        DensityNode node;
        try {
            node = nodes.node(DensityOp.REFERENCE, new DensityDetail.File(id), parse(file.json()));
        } catch (IllegalArgumentException error) {
            throw new DatapackException(file.origin() + ": " + error.getMessage(), error);
        }
        open.remove(id);
        read.put(id, node);
        return node;
    }

    private DensityNode typed(Json json) {
        String type = DataFiles.fullId(json.need("type").asString());
        DensityOp op = DensityOp.ofType(type);
        if (op == null) {
            throw new IllegalArgumentException("unknown density function type " + type);
        }
        try {
            return read(op, json);
        } catch (IllegalArgumentException error) {
            throw error instanceof InsideType ? error : new InsideType(type + ": " + error.getMessage(), error);
        }
    }

    private DensityNode read(DensityOp op, Json json) {
        return switch (op) {
            case CONSTANT -> nodes.constant(value(json.need("value")));
            case BLEND_ALPHA, BLEND_OFFSET, BEARDIFIER, END_OUTER_ISLANDS -> nodes.node(op);
            case NOISE -> nodes.node(op, new DensityDetail.Noise(noise(json), json.need("xz_scale").asDouble(), json.need("y_scale").asDouble()),
                    optional(json, "shift_x", 0F), optional(json, "shift_y", 0F), optional(json, "shift_z", 0F));
            case SHIFT, SHIFT_A, SHIFT_B -> nodes.node(op, new DensityDetail.Noise(noise(json), 0D, 0D));
            case DISTANCE_TO_POINT -> distance(json);
            case GRADIENT -> gradient(json);
            case OLD_BLENDED_NOISE -> nodes.node(op, new DensityDetail.Blended(new BlendedNoise.Shape(scale(json, "xz_scale"),
                    scale(json, "y_scale"), scale(json, "xz_factor"), scale(json, "y_factor"),
                    within(json, "smear_scale_multiplier", 1D, 8D))));
            case ABS, SQUARE, CUBE, SQRT, HALF_NEGATIVE, QUARTER_NEGATIVE, RECIPROCAL, NEGATE, SQUEEZE, LOG, SIGN, CACHE,
                 BLEND_DENSITY -> nodes.node(op, field(json, "input"));
            case FLOOR, ROUND, CEIL, TRUNCATE -> nodes.node(op, field(json, "input"), optional(json, "multiple", 1F));
            case ADD, SUB, MUL, DIV, MIN, MAX -> nodes.node(op, field(json, "left"), field(json, "right"));
            case POW -> nodes.node(op, field(json, "base"), field(json, "exponent"));
            case SPLINE -> spline(json.need("spline"));
            case LERP -> nodes.node(op, field(json, "alpha"), field(json, "first"), field(json, "second"));
            case CLAMP -> clamp(json);
            case RANGE_CHOICE -> nodes.node(op, new DensityDetail.Bounds(value(json.need("min_inclusive")), value(json.need("max_exclusive"))),
                    field(json, "input"), field(json, "when_in_range"), field(json, "when_out_of_range"));
            case INTERVAL_SELECT -> intervals(json);
            case UPSCALE -> upscale(json);
            case SLICE -> nodes.slice(choice(DensityDetail.Axis.values(), json.need("axis")), json.need("coordinate").asInt(),
                    field(json, "input"));
            case FIND_TOP_SURFACE -> search(json);
            case DOMAIN_WARP -> warp(json);
            case REFERENCE, CELL -> throw new IllegalStateException("Not a type: " + op);
        };
    }

    private DensityNode field(Json json, String name) {
        return parse(json.need(name));
    }

    private DensityNode optional(Json json, String name, float missing) {
        return json.has(name) ? parse(json.get(name)) : nodes.constant(missing);
    }

    private static String noise(Json json) {
        return DataFiles.fullId(json.need("noise").asString());
    }

    private static float value(Json json) {
        float value = json.asFloat();
        if (!(value >= -LIMIT && value <= LIMIT)) {
            throw new IllegalArgumentException("value " + json + " is outside [-1000000, 1000000]");
        }
        return value;
    }

    private static double scale(Json json, String name) {
        return within(json, name, 0.001D, 1000D);
    }

    private static double within(Json json, String name, double min, double max) {
        double value = json.need(name).asDouble();
        if (!(value >= min && value <= max)) {
            throw new IllegalArgumentException(name + " " + value + " is outside [" + min + ", " + max + "]");
        }
        return value;
    }

    static <E extends Enum<E>> E choice(E[] values, Json json) {
        String name = json.asString();
        for (E value : values) {
            if (value.name().toLowerCase(Locale.ROOT).equals(name)) {
                return value;
            }
        }
        throw new IllegalArgumentException("unknown value " + json);
    }

    private DensityNode distance(Json json) {
        List<Json> point = json.need("point").elements();
        if (point.size() != 3) {
            throw new IllegalArgumentException("a point has three coordinates");
        }
        return nodes.node(DensityOp.DISTANCE_TO_POINT, new DensityDetail.Distance(point.get(0).asInt(), point.get(1).asInt(),
                point.get(2).asInt(), choice(DensityDetail.Metric.values(), json.need("metric"))));
    }

    private DensityNode gradient(Json json) {
        DensityDetail.Axis axis = choice(DensityDetail.Axis.values(), json.need("axis"));
        DensityDetail.Tiling tiling = json.has("tiling") ? choice(DensityDetail.Tiling.values(), json.get("tiling"))
                : DensityDetail.Tiling.CLAMP_TO_EDGE;
        Json from = json.need("from_coordinate");
        Json to = json.need("to_coordinate");
        if (axis != DensityDetail.Axis.Y && !(from.isNumber() && to.isNumber())) {
            throw new IllegalArgumentException("only the y axis has heights such as " + (from.isNumber() ? to : from));
        }
        Anchor start = coordinate(from);
        Anchor end = coordinate(to);
        if (from.isNumber() == to.isNumber() && start.equals(end)) {
            throw new IllegalArgumentException("from_coordinate and to_coordinate are both " + from);
        }
        return nodes.node(DensityOp.GRADIENT, new DensityDetail.Gradient(axis, tiling, start, end, value(json.need("from_value")),
                value(json.need("to_value"))));
    }

    private static Anchor coordinate(Json json) {
        return json.isNumber() ? new Anchor(Anchor.From.ABSOLUTE, json.asInt()) : Anchor.read(json);
    }

    private DensityNode clamp(Json json) {
        float min = value(json.need("min"));
        float max = value(json.need("max"));
        if (max < min) {
            throw new IllegalArgumentException("min " + min + " is greater than max " + max);
        }
        return nodes.node(DensityOp.CLAMP, new DensityDetail.Bounds(min, max), field(json, "input"));
    }

    private DensityNode intervals(Json json) {
        List<Float> thresholds = new ArrayList<>();
        for (Json threshold : json.need("thresholds").elements()) {
            float value = value(threshold);
            if (!thresholds.isEmpty() && value < thresholds.getLast()) {
                throw new IllegalArgumentException("thresholds are not in ascending order");
            }
            thresholds.add(value);
        }
        List<Json> functions = json.need("functions").elements();
        if (functions.size() < 2 || thresholds.size() != functions.size() - 1) {
            throw new IllegalArgumentException(functions.size() + " functions do not fit " + thresholds.size() + " thresholds");
        }
        DensityNode[] inputs = new DensityNode[functions.size() + 1];
        inputs[0] = field(json, "input");
        for (int i = 0; i < functions.size(); i++) {
            inputs[i + 1] = parse(functions.get(i));
        }
        return nodes.node(DensityOp.INTERVAL_SELECT, new DensityDetail.Thresholds(List.copyOf(thresholds)), inputs);
    }

    private DensityNode upscale(Json json) {
        Json x = json.need("x");
        Json y = json.need("y");
        Json z = json.need("z");
        return nodes.node(DensityOp.UPSCALE, new DensityDetail.Upscale(mode(x), cellSize(x), mode(y), cellSize(y), mode(z), cellSize(z)),
                field(json, "input"));
    }

    private static UpscaleMode mode(Json axis) {
        return choice(UpscaleMode.values(), axis.need("mode"));
    }

    private static int cellSize(Json axis) {
        return (int) within(axis, "cell_size", 1D, 64D);
    }

    private DensityNode search(Json json) {
        int cellHeight = json.need("cell_height").asInt();
        if (cellHeight <= 0) {
            throw new IllegalArgumentException("cell_height " + cellHeight + " is not positive");
        }
        return nodes.node(DensityOp.FIND_TOP_SURFACE, new DensityDetail.Search((int) within(json, "lower_bound", -4064D, 4062D), cellHeight),
                field(json, "density"), field(json, "upper_bound"));
    }

    private DensityNode warp(Json json) {
        DensityNode x = optional(json, "offset_x", 0F);
        DensityNode y = optional(json, "offset_y", 0F);
        DensityNode z = optional(json, "offset_z", 0F);
        if (x.isZero() && y.isZero() && z.isZero()) {
            throw new IllegalArgumentException("one of offset_x, offset_y and offset_z has to be set");
        }
        return nodes.node(DensityOp.DOMAIN_WARP, field(json, "input"), x, y, z);
    }

    private DensityNode spline(Json json) {
        List<DensityNode> inputs = new ArrayList<>();
        Spline spline = spline(json, inputs);
        return spline instanceof Spline.Flat flat ? nodes.constant(flat.value())
                : nodes.node(DensityOp.SPLINE, new DensityDetail.Curve(spline), inputs.toArray(new DensityNode[0]));
    }

    private Spline spline(Json json, List<DensityNode> inputs) {
        if (json.isNumber()) {
            return new Spline.Flat(json.asFloat());
        }
        DensityNode coordinate = field(json, "coordinate");
        int input = inputs.indexOf(coordinate);
        if (input < 0) {
            input = inputs.size();
            inputs.add(coordinate);
        }
        List<Spline.Point> points = new ArrayList<>();
        for (Json point : json.need("points").elements()) {
            points.add(new Spline.Point(point.need("location").asFloat(), point.need("derivative").asFloat(),
                    spline(point.need("value"), inputs)));
        }
        if (points.isEmpty()) {
            throw new IllegalArgumentException("a spline has no points");
        }
        return new Spline.Points(input, List.copyOf(points));
    }

    /** Names the innermost type that is wrong, so that outer ones do not repeat it. */
    private static final class InsideType extends IllegalArgumentException {
        private static final long serialVersionUID = 1L;

        private InsideType(String message, Throwable cause) {
            super(message, cause);
        }
    }
}
