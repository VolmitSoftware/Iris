package art.arcane.iris.generation.datapack.upgrade;

import art.arcane.iris.generation.datapack.pack.DataFiles;
import art.arcane.iris.generation.datapack.pack.Json;

import java.util.List;

/** The density functions before 26.3. */
final class DensityUpgrade {
    private static final String SHIFT = "minecraft:offset";
    private static final int QUART = 4;
    // The rarities of the old weird_scaled_sampler and the values where they change.
    private static final double[] LIMITS_IN_SPACE = {-0.5D, 0D, 0.5D};
    private static final double[] RARITIES_IN_SPACE = {0.75D, 1D, 1.5D, 2D};
    private static final double[] FLAT_LIMITS = {-0.75D, -0.5D, 0.5D, 0.75D};
    private static final double[] FLAT_RARITIES = {0.5D, 0.75D, 1D, 2D, 3D};

    private DensityUpgrade() {
    }

    static Json upgrade(Json old, Usage usage) {
        if (old.isNumber()) {
            return old;
        }
        if (old.isString()) {
            return Json.of(DataFiles.fullId(old.asString()) + usage);
        }
        String type = DataFiles.fullId(old.need("type").asString());
        return switch (type) {
            case "minecraft:abs", "minecraft:square", "minecraft:cube", "minecraft:half_negative", "minecraft:quarter_negative",
                 "minecraft:squeeze", "minecraft:blend_density" -> one(type, field(old, "argument", usage));
            case "minecraft:invert" -> one("minecraft:reciprocal", field(old, "argument", usage));
            case "minecraft:cache_2d", "minecraft:cache_once", "minecraft:cache_all_in_cell" ->
                    one("minecraft:cache", field(old, "argument", usage));
            case "minecraft:flat_cache" -> one("minecraft:cache", flat(field(old, "argument", usage.points()), usage));
            case "minecraft:interpolated" -> interpolated(field(old, "argument", usage.points()), usage);
            case "minecraft:add", "minecraft:mul", "minecraft:min", "minecraft:max" ->
                    two(type, field(old, "argument1", usage), field(old, "argument2", usage));
            case "minecraft:constant" -> old.need("argument");
            case "minecraft:blend_alpha", "minecraft:blend_offset", "minecraft:beardifier" -> Json.typed(type);
            case "minecraft:old_blended_noise" -> old;
            case "minecraft:end_islands" -> endIslands();
            case "minecraft:noise", "minecraft:shifted_noise" -> noise(old, usage);
            case "minecraft:shift", "minecraft:shift_a", "minecraft:shift_b" -> shift(type, noiseId(old.need("argument"), usage));
            case "minecraft:weird_scaled_sampler" -> rarities(old, usage);
            case "minecraft:clamp" -> Json.typed(type).with("input", field(old, "input", usage)).with("min", old.need("min"))
                    .with("max", old.need("max"));
            case "minecraft:range_choice" -> choice(field(old, "input", usage), old.need("min_inclusive"), old.need("max_exclusive"),
                    field(old, "when_in_range", usage), field(old, "when_out_of_range", usage));
            case "minecraft:interval_select" -> Json.typed(type).with("input", field(old, "input", usage))
                    .with("thresholds", old.need("thresholds")).with("functions", all(old.need("functions"), usage));
            case "minecraft:y_clamped_gradient" -> gradient(old.need("from_y"), old.need("to_y"), old.need("from_value"), old.need("to_value"));
            case "minecraft:find_top_surface" -> Json.typed(type).with("density", field(old, "density", usage.points()))
                    .with("upper_bound", field(old, "upper_bound", usage)).with("lower_bound", old.need("lower_bound"))
                    .with("cell_height", old.need("cell_height"));
            case "minecraft:spline" -> Json.typed(type).with("spline", spline(old.need("spline"), usage));
            default -> throw new IllegalArgumentException("unknown density function type " + type);
        };
    }

    private static Json field(Json old, String name, Usage usage) {
        return upgrade(old.need(name), usage);
    }

    private static Json all(Json functions, Usage usage) {
        Json upgraded = Json.array();
        functions.elements().forEach(function -> upgraded.add(upgrade(function, usage)));
        return upgraded;
    }

    static Json one(String type, Json input) {
        return Json.typed(type).with("input", input);
    }

    static Json two(String type, Json left, Json right) {
        return Json.typed(type).with("left", left).with("right", right);
    }

    static Json choice(Json input, Json min, Json max, Json inRange, Json outOfRange) {
        return Json.typed("minecraft:range_choice").with("input", input).with("min_inclusive", min).with("max_exclusive", max)
                .with("when_in_range", inRange).with("when_out_of_range", outOfRange);
    }

    static Json gradient(Json fromY, Json toY, Json fromValue, Json toValue) {
        return Json.typed("minecraft:gradient").with("axis", Json.of("y")).with("from_coordinate", fromY).with("to_coordinate", toY)
                .with("from_value", fromValue).with("to_value", toValue);
    }

    private static Json interpolated(Json input, Usage usage) {
        if (usage.isUnknown()) {
            throw new IllegalArgumentException("a file of a newer format uses this function of an older one. The size of the cells of its"
                    + " minecraft:interpolated is only known from noise settings of the older format");
        }
        return usage.isPoints() ? input : interpolated(input, usage.cellWidth(), usage.cellHeight());
    }

    static Json interpolated(Json input, int cellWidth, int cellHeight) {
        return one("minecraft:interpolated", input).with("cell_size_xz", Json.of(cellWidth)).with("cell_size_y", Json.of(cellHeight));
    }

    /** A value for each 4 x 4 blocks, taken at height 0. Only the step to 26.4 has a type for that. */
    private static Json flat(Json input, Usage usage) {
        Json slice = Json.typed("minecraft:slice").with("axis", Json.of("y")).with("coordinate", Json.of(0)).with("input", input);
        return usage.isPoints() ? slice : UpscaleStep.upscale(slice, "nearest_neighbor", Json.of(QUART), Json.of(1));
    }

    /** The main island and the outer ones, which are two functions since 26.3. */
    private static Json endIslands() {
        Json distance = Json.typed("minecraft:distance_to_point").with("metric", Json.of("euclidean"))
                .with("point", Json.array().add(Json.of(0)).add(Json.of(0)).add(Json.of(0)));
        Json height = Json.typed("minecraft:clamp").with("input", two("minecraft:sub", Json.of(100F), distance)).with("min", Json.of(-100F))
                .with("max", Json.of(80F));
        Json island = two("minecraft:mul", two("minecraft:sub", height, Json.of(8F)), Json.of(0.0078125F));
        return two("minecraft:max", Json.typed("minecraft:slice").with("axis", Json.of("y")).with("coordinate", Json.of(0)).with("input", island),
                Json.typed("minecraft:end_outer_islands"));
    }

    private static String noiseId(Json noise, Usage usage) {
        String id = DataFiles.fullId(noise.asString());
        if (usage.legacyNether()) {
            return switch (id) {
                case "minecraft:temperature" -> NoiseUpgrade.TEMPERATURE;
                case "minecraft:vegetation" -> NoiseUpgrade.VEGETATION;
                case SHIFT -> null;
                default -> id;
            };
        }
        return id;
    }

    private static Json noise(Json old, Usage usage) {
        String id = noiseId(old.need("noise"), usage);
        if (id == null) {
            return Json.of(0F);
        }
        Json noise = noise(id, old.need("xz_scale"), old.need("y_scale"));
        for (String shift : List.of("shift_x", "shift_y", "shift_z")) {
            if (old.has(shift)) {
                noise.with(shift, field(old, shift, usage));
            }
        }
        return noise;
    }

    private static Json noise(String id, Json scale, Json scaleY) {
        return Json.typed("minecraft:noise").with("noise", Json.of(id)).with("xz_scale", scale).with("y_scale", scaleY);
    }

    private static Json shift(String type, String noise) {
        return noise == null ? Json.of(0F) : Json.typed(type).with("noise", Json.of(noise));
    }

    /** Stretches a noise by one of a few rarities that another function chooses. */
    private static Json rarities(Json old, Usage usage) {
        String mapper = old.need("rarity_value_mapper").asString();
        boolean inSpace = switch (mapper) {
            case "type_1" -> true;
            case "type_2" -> false;
            default -> throw new IllegalArgumentException("unknown rarity_value_mapper " + mapper);
        };
        String noise = noiseId(old.need("noise"), usage);
        if (noise == null) {
            return Json.of(0F);
        }
        Json thresholds = Json.array();
        for (double limit : inSpace ? LIMITS_IN_SPACE : FLAT_LIMITS) {
            thresholds.add(Json.of(limit));
        }
        Json functions = Json.array();
        for (double rarity : inSpace ? RARITIES_IN_SPACE : FLAT_RARITIES) {
            Json scale = Json.of(1D / rarity);
            functions.add(two("minecraft:mul", one("minecraft:abs", noise(noise, scale, scale)), Json.of(rarity)));
        }
        return Json.typed("minecraft:interval_select").with("input", field(old, "input", usage)).with("thresholds", thresholds)
                .with("functions", functions);
    }

    private static Json spline(Json old, Usage usage) {
        if (old.isNumber()) {
            return old;
        }
        Json points = Json.array();
        for (Json point : old.need("points").elements()) {
            points.add(Json.object().with("location", point.need("location")).with("derivative", point.need("derivative"))
                    .with("value", spline(point.need("value"), usage)));
        }
        return Json.object().with("coordinate", field(old, "coordinate", usage)).with("points", points);
    }
}
