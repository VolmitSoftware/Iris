package art.arcane.iris.generation.datapack.upgrade;

import art.arcane.iris.generation.datapack.pack.Json;

import java.util.Map;
import java.util.function.UnaryOperator;

/** Finds the noise settings that a dimension or a world preset holds itself instead of naming a file. */
final class InlineSettings {
    private InlineSettings() {
    }

    /** @param registry {@code dimension} or {@code worldgen/world_preset} */
    static Json upgrade(String registry, Json file, UnaryOperator<Json> settings) {
        return registry.equals("dimension") ? dimension(file, settings) : replaced(file, "dimensions", dimensions -> {
            Json upgraded = Json.object();
            for (Map.Entry<String, Json> dimension : dimensions.members().entrySet()) {
                upgraded.with(dimension.getKey(), dimension(dimension.getValue(), settings));
            }
            return upgraded;
        });
    }

    private static Json dimension(Json dimension, UnaryOperator<Json> settings) {
        return replaced(dimension, "generator", generator -> generator.has("settings") && generator.get("settings").has("noise_router")
                ? replaced(generator, "settings", settings) : generator);
    }

    private static Json replaced(Json object, String name, UnaryOperator<Json> change) {
        if (!object.has(name)) {
            return object;
        }
        Json copy = Json.object();
        object.members().forEach((member, value) -> copy.with(member, member.equals(name) ? change.apply(value) : value));
        return copy;
    }
}
