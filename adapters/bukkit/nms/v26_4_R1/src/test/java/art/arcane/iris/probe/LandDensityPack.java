package art.arcane.iris.probe;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Small density functions that use every type, among them those that vanilla leaves out. */
final class LandDensityPack {
    private static final String WAVES = noise("minecraft:erosion", 1.5D, 0.75D);
    private static final String HILLS = noise("minecraft:ridge", 0.5D, 0D);
    private static final String CAVES = noise("minecraft:cave_layer", 1D, 8D);
    private static final List<String> MODES = List.of("nearest_neighbor", "interpolate_linear", "interpolate_cosine", "interpolate_cubic", "b_spline_cubic");

    private LandDensityPack() {
    }

    static Map<String, String> functions() {
        Map<String, String> functions = new LinkedHashMap<>();
        for (String type : List.of("abs", "square", "cube", "sqrt", "half_negative", "quarter_negative", "reciprocal", "negate", "squeeze", "log",
                "sign", "cache", "blend_density", "floor", "round", "ceil", "truncate")) {
            functions.put("unary/" + type, unary(type, WAVES));
            functions.put("unary/" + type + "_flat", unary(type, unary("cube", HILLS)));
        }
        for (String type : List.of("floor", "round", "ceil", "truncate")) {
            functions.put("multiple/" + type, "{\"type\":\"" + type + "\",\"input\":" + WAVES + ",\"multiple\":0.3}");
            functions.put("multiple/" + type + "_wild", "{\"type\":\"" + type + "\",\"input\":" + WAVES + ",\"multiple\":" + HILLS + "}");
        }
        for (String type : List.of("add", "sub", "mul", "div", "min", "max")) {
            functions.put("binary/" + type, binary(type, WAVES, CAVES));
            functions.put("binary/" + type + "_flat", binary(type, HILLS, WAVES));
            functions.put("binary/" + type + "_constant", binary(type, WAVES, "0.35"));
            functions.put("binary/" + type + "_constant_first", binary(type, "-1.7", WAVES));
            functions.put("binary/" + type + "_same", binary(type, WAVES, WAVES));
        }
        functions.put("pow/noise", "{\"type\":\"pow\",\"base\":" + unary("abs", WAVES) + ",\"exponent\":" + HILLS + "}");
        functions.put("pow/constant", "{\"type\":\"pow\",\"base\":" + WAVES + ",\"exponent\":3}");
        functions.put("pow/half", "{\"type\":\"pow\",\"base\":" + unary("abs", WAVES) + ",\"exponent\":0.5}");
        functions.put("pow/base", "{\"type\":\"pow\",\"base\":2,\"exponent\":" + WAVES + "}");
        functions.put("noise/shifted", "{\"type\":\"noise\",\"noise\":\"minecraft:erosion\",\"xz_scale\":0.25,\"y_scale\":0.5,\"shift_x\":"
                + shift("shift_a") + ",\"shift_y\":" + shift("shift") + ",\"shift_z\":" + shift("shift_b") + "}");
        functions.put("noise/shifted_flat", "{\"type\":\"noise\",\"noise\":\"minecraft:erosion\",\"xz_scale\":0.25,\"y_scale\":0,\"shift_x\":"
                + shift("shift_a") + ",\"shift_z\":" + shift("shift_b") + "}");
        functions.put("noise/shift", shift("shift"));
        functions.put("noise/still", noise("minecraft:erosion", 0D, 0D));
        functions.put("noise/column", noise("minecraft:erosion", 0D, 2D));
        functions.put("islands", "{\"type\":\"end_outer_islands\"}");
        functions.put("blended", "{\"type\":\"old_blended_noise\",\"xz_scale\":0.5,\"y_scale\":0.25,\"xz_factor\":70,\"y_factor\":120,\"smear_scale_multiplier\":4}");
        for (String metric : List.of("euclidean", "euclidean_squared", "manhattan", "chebyshev")) {
            functions.put("distance/" + metric, "{\"type\":\"distance_to_point\",\"point\":[15,40,-7],\"metric\":\"" + metric + "\"}");
        }
        gradients(functions);
        choices(functions);
        volumes(functions);
        functions.put("blend/all", binary("add", "{\"type\":\"blend_offset\"}", binary("mul", "{\"type\":\"blend_alpha\"}", "{\"type\":\"beardifier\"}")));
        return functions;
    }

    private static void gradients(Map<String, String> functions) {
        for (String axis : List.of("x", "y", "z")) {
            for (String tiling : List.of("clamp_to_edge", "repeat", "mirrored_repeat")) {
                functions.put("gradient/" + axis + "_" + tiling, "{\"type\":\"gradient\",\"axis\":\"" + axis + "\",\"tiling\":\"" + tiling
                        + "\",\"from_coordinate\":-13,\"to_coordinate\":44,\"from_value\":-0.7,\"to_value\":1.9}");
            }
        }
        functions.put("gradient/falling", "{\"type\":\"gradient\",\"axis\":\"y\",\"from_coordinate\":90,\"to_coordinate\":20,\"from_value\":3,\"to_value\":-1}");
        functions.put("gradient/anchors", "{\"type\":\"gradient\",\"axis\":\"y\",\"from_coordinate\":{\"above_bottom\":12},"
                + "\"to_coordinate\":{\"relative_to_sea_level\":-20},\"from_value\":0,\"to_value\":1}");
        functions.put("gradient/top", "{\"type\":\"gradient\",\"axis\":\"y\",\"from_coordinate\":{\"below_top\":60},"
                + "\"to_coordinate\":{\"absolute\":5},\"from_value\":0,\"to_value\":1}");
    }

    private static void choices(Map<String, String> functions) {
        functions.put("choice/lerp", "{\"type\":\"lerp\",\"alpha\":" + HILLS + ",\"first\":" + WAVES + ",\"second\":" + CAVES + "}");
        functions.put("choice/lerp_constant", "{\"type\":\"lerp\",\"alpha\":" + WAVES + ",\"first\":-2,\"second\":0.75}");
        functions.put("choice/lerp_first", "{\"type\":\"lerp\",\"alpha\":" + CAVES + ",\"first\":" + WAVES + ",\"second\":0.75}");
        functions.put("choice/clamp", "{\"type\":\"clamp\",\"input\":" + WAVES + ",\"min\":-0.1,\"max\":0.4}");
        functions.put("choice/range", "{\"type\":\"range_choice\",\"input\":" + WAVES
                + ",\"min_inclusive\":-0.2,\"max_exclusive\":0.3,\"when_in_range\":" + CAVES + ",\"when_out_of_range\":" + HILLS + "}");
        functions.put("choice/range_flat", "{\"type\":\"range_choice\",\"input\":" + HILLS
                + ",\"min_inclusive\":-0.2,\"max_exclusive\":0.3,\"when_in_range\":" + CAVES + ",\"when_out_of_range\":" + WAVES + "}");
        functions.put("choice/intervals", "{\"type\":\"interval_select\",\"input\":" + WAVES + ",\"thresholds\":[-0.3,0,0.25],\"functions\":["
                + HILLS + ",1.5," + CAVES + "," + WAVES + "]}");
        functions.put("choice/intervals_flat", "{\"type\":\"interval_select\",\"input\":" + HILLS + ",\"thresholds\":[0,0,0.25],\"functions\":["
                + WAVES + ",1.5," + CAVES + "," + HILLS + "]}");
        functions.put("spline/nested", "{\"type\":\"spline\",\"spline\":{\"coordinate\":" + HILLS + ",\"points\":["
                + point("-0.5", "-1.5", "0.4") + "," + point("0", "{\"coordinate\":" + WAVES + ",\"points\":[" + point("-0.2", "2", "0") + ","
                + point("0.5", "-1", "-0.3") + "]}", "0") + "," + point("0.6", "1.25", "2") + "]}}");
        functions.put("spline/single", "{\"type\":\"spline\",\"spline\":{\"coordinate\":" + WAVES + ",\"points\":[" + point("0.1", "2", "0.5") + "]}}");
        functions.put("spline/constant", "{\"type\":\"spline\",\"spline\":0.625}");
    }

    private static void volumes(Map<String, String> functions) {
        for (String mode : MODES) {
            functions.put("upscale/" + mode, upscale(WAVES, mode, 4, mode, 8, mode, 4));
            functions.put("upscale/" + mode + "_odd", upscale(CAVES, mode, 5, mode, 3, mode, 7));
            functions.put("upscale/" + mode + "_mixed", upscale(WAVES, mode, 8, "interpolate_linear", 1, "nearest_neighbor", 2));
            functions.put("upscale/" + mode + "_flat", upscale(HILLS, "interpolate_linear", 16, mode, 4, mode, 16));
        }
        functions.put("upscale/twice", upscale(upscale(WAVES, "interpolate_linear", 4, "interpolate_linear", 4, "interpolate_linear", 4),
                "interpolate_cubic", 8, "interpolate_cosine", 8, "b_spline_cubic", 8));
        for (String axis : List.of("x", "y", "z")) {
            functions.put("slice/" + axis, "{\"type\":\"slice\",\"axis\":\"" + axis + "\",\"coordinate\":37,\"input\":" + WAVES + "}");
        }
        functions.put("slice/inside", binary("add", "{\"type\":\"slice\",\"axis\":\"y\",\"coordinate\":-9,\"input\":"
                + upscale(WAVES, "interpolate_linear", 4, "interpolate_linear", 8, "interpolate_linear", 4) + "}", WAVES));
        functions.put("search/top", "{\"type\":\"find_top_surface\",\"density\":" + binary("add", WAVES,
                "{\"type\":\"gradient\",\"axis\":\"y\",\"from_coordinate\":-30,\"to_coordinate\":120,\"from_value\":0.8,\"to_value\":-0.8}")
                + ",\"upper_bound\":" + binary("add", "110", binary("mul", "40", HILLS)) + ",\"lower_bound\":-40,\"cell_height\":6}");
        functions.put("warp/noise", "{\"type\":\"domain_warp\",\"input\":" + CAVES + ",\"offset_x\":" + binary("mul", "9", HILLS)
                + ",\"offset_y\":" + binary("mul", "12", WAVES) + ",\"offset_z\":3}");
        functions.put("warp/gradient", "{\"type\":\"domain_warp\",\"input\":\"land_test:gradient/y_repeat\",\"offset_y\":" + binary("mul", "12", WAVES) + "}");
        functions.put("warp/upscaled", "{\"type\":\"domain_warp\",\"input\":\"land_test:upscale/interpolate_linear\",\"offset_x\":" + binary("mul", "12", WAVES) + "}");
        functions.put("cache/shared", binary("add", unary("cache", WAVES), binary("mul", unary("cache", WAVES), unary("cache", HILLS))));
    }

    private static String noise(String id, double scaleXz, double scaleY) {
        return "{\"type\":\"noise\",\"noise\":\"" + id + "\",\"xz_scale\":" + scaleXz + ",\"y_scale\":" + scaleY + "}";
    }

    private static String shift(String type) {
        return "{\"type\":\"" + type + "\",\"noise\":\"minecraft:offset\"}";
    }

    private static String unary(String type, String input) {
        return "{\"type\":\"" + type + "\",\"input\":" + input + "}";
    }

    private static String binary(String type, String left, String right) {
        return "{\"type\":\"" + type + "\",\"left\":" + left + ",\"right\":" + right + "}";
    }

    private static String point(String location, String value, String derivative) {
        return "{\"location\":" + location + ",\"value\":" + value + ",\"derivative\":" + derivative + "}";
    }

    private static String upscale(String input, String x, int sizeX, String y, int sizeY, String z, int sizeZ) {
        return "{\"type\":\"upscale\",\"input\":" + input + ",\"x\":" + axis(x, sizeX) + ",\"y\":" + axis(y, sizeY) + ",\"z\":" + axis(z, sizeZ) + "}";
    }

    private static String axis(String mode, int size) {
        return "{\"mode\":\"" + mode + "\",\"cell_size\":" + size + "}";
    }
}
