package art.arcane.iris.generation.datapack.upgrade;

import art.arcane.iris.generation.datapack.pack.DataFiles;
import art.arcane.iris.generation.datapack.pack.Json;

import java.util.Map;

/** The surface rules and block states before 26.3. */
final class MaterialUpgrade {
    private MaterialUpgrade() {
    }

    static Json rule(Json old) {
        String type = DataFiles.fullId(old.need("type").asString());
        return switch (type) {
            case "minecraft:block" -> block(state(old.need("result_state")));
            case "minecraft:bandlands" -> old;
            case "minecraft:condition" -> Json.typed(type).with("if_true", condition(old.need("if_true"))).with("then_run", rule(old.need("then_run")));
            case "minecraft:sequence" -> {
                Json rules = Json.array();
                old.need("sequence").elements().forEach(rule -> rules.add(rule(rule)));
                yield sequence(rules);
            }
            default -> throw new IllegalArgumentException("unknown surface rule " + type);
        };
    }

    private static Json condition(Json old) {
        String type = DataFiles.fullId(old.need("type").asString());
        return switch (type) {
            case "minecraft:not" -> Json.typed(type).with("invert", condition(old.need("invert")));
            case "minecraft:biome", "minecraft:noise_threshold", "minecraft:vertical_gradient", "minecraft:y_above", "minecraft:water",
                 "minecraft:temperature", "minecraft:steep", "minecraft:hole", "minecraft:above_preliminary_surface", "minecraft:stone_depth" -> old;
            default -> throw new IllegalArgumentException("unknown condition of a surface rule " + type);
        };
    }

    static Json block(Json state) {
        return Json.typed("minecraft:block").with("result_state", state);
    }

    static Json sequence(Json rules) {
        return Json.typed("minecraft:sequence").with("sequence", rules);
    }

    static Json state(Json old) {
        Json name = old.need("Name");
        Json properties = old.get("Properties");
        if (properties == null || properties.members().isEmpty()) {
            return name;
        }
        Json copy = Json.object();
        for (Map.Entry<String, Json> property : properties.members().entrySet()) {
            copy.with(property.getKey(), property.getValue());
        }
        return Json.object().with("id", name).with("properties", copy);
    }
}
