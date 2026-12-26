package art.arcane.iris.generation.datapack.upgrade;

import art.arcane.iris.generation.datapack.pack.DataFiles;
import art.arcane.iris.generation.datapack.pack.Json;
import art.arcane.iris.generation.datapack.pack.PackFormat;

import java.util.Map;
import java.util.function.Consumer;

/**
 * From 26.3 to 26.4: {@code interpolated} became {@code upscale}, rules have to name the plain rock themselves, and
 * splines are read in the order of their points.
 */
final class UpscaleStep implements FormatStep {
    private static final PackFormat UNTIL = PackFormat.of(129);

    @Override
    public PackFormat until() {
        return UNTIL;
    }

    @Override
    public Json upgrade(PackFormat from, String registry, String id, Json file, Consumer<String> notes) {
        return switch (registry) {
            case "worldgen/density_function", "worldgen/material_rule", "worldgen/material_condition" -> functions(file);
            case "worldgen/noise_settings" -> settings(file);
            case "dimension", "worldgen/world_preset" -> InlineSettings.upgrade(registry, file, UpscaleStep::settings);
            default -> file;
        };
    }

    private static Json settings(Json old) {
        Json settings = Json.object();
        for (Map.Entry<String, Json> member : old.members().entrySet()) {
            switch (member.getKey()) {
                case "default_block" -> {
                }
                case "material_rule" -> settings.with("material_rule", Json.typed("minecraft:sequence").with("sequence", Json.array()
                        .add(functions(member.getValue())).add(Json.typed("minecraft:block").with("result_state", old.need("default_block")))));
                default -> settings.with(member.getKey(), functions(member.getValue()));
            }
        }
        return settings;
    }

    private static Json functions(Json json) {
        if (json.isArray()) {
            Json array = Json.array();
            json.elements().forEach(element -> array.add(functions(element)));
            return array;
        }
        if (!json.isObject()) {
            return json;
        }
        Json type = json.get("type");
        if (type != null && type.isString() && DataFiles.fullId(type.asString()).equals("minecraft:interpolated")) {
            return upscale(functions(json.need("input")), "interpolate_linear", json.need("cell_size_xz"), json.need("cell_size_y"));
        }
        boolean isSpline = type != null && type.isString() && DataFiles.fullId(type.asString()).equals("minecraft:spline");
        Json object = Json.object();
        json.members().forEach((name, value) -> object.with(name, functions(isSpline && name.equals("spline") ? SplineOrder.sorted(value) : value)));
        return object;
    }

    static Json upscale(Json input, String mode, Json cellWidth, Json cellHeight) {
        return Json.typed("minecraft:upscale").with("input", input).with("x", axis(mode, cellWidth)).with("y", axis(mode, cellHeight))
                .with("z", axis(mode, cellWidth));
    }

    private static Json axis(String mode, Json cellSize) {
        return Json.object().with("mode", Json.of(mode)).with("cell_size", cellSize);
    }
}
