package art.arcane.iris.generation.datapack.upgrade;

import art.arcane.iris.generation.datapack.pack.DataFiles;
import art.arcane.iris.generation.datapack.pack.Json;

import java.util.Set;
import java.util.function.Consumer;

/**
 * The entries of {@code worldgen/configured_carver} before 26.3. Two of their fields have no counterpart: the blocks
 * that one carver digs through, which are now the same for all, and its own height of lava, which is now that of the
 * dimension. A carver that uses them differently from the game's own gets a note.
 */
final class CarverUpgrade {
    private static final int CAVES = 14;
    private static final int NETHER_CAVES = 9;
    private static final int LAVA_ABOVE_BOTTOM = 10;
    private static final Set<String> BLOCKS = Set.of("#minecraft:overworld_carver_replaceables", "#minecraft:nether_carver_replaceables");

    private CarverUpgrade() {
    }

    static Json upgrade(Json old, Consumer<String> notes) {
        String type = DataFiles.fullId(old.need("type").asString());
        Json config = old.need("config");
        note(config, notes);
        return switch (type) {
            case "minecraft:cave" -> cave(config, CAVES, thickness(3F, 1F)).with("weird_thickness_bias", Json.of(true));
            case "minecraft:nether_cave" -> cave(config, NETHER_CAVES, thickness(6F, 2F)).with("start_vertical_radius_multiplier", Json.of(5F));
            case "minecraft:canyon" -> {
                Json shape = Json.object();
                config.need("shape").members().forEach((field, value) -> shape.with(field, provider(value)));
                yield begin(type, config).with("vertical_rotation", provider(config.need("vertical_rotation")))
                        .with("shape", shape.with("y_scale", provider(config.need("yScale"))));
            }
            default -> throw new IllegalArgumentException("unknown carver " + type);
        };
    }

    private static void note(Json config, Consumer<String> notes) {
        Json lava = config.get("lava_level");
        if (lava != null && (!lava.has("above_bottom") || lava.get("above_bottom").asInt() > LAVA_ABOVE_BOTTOM)) {
            notes.accept("the lava_level of the carver is not kept, its lava lies where the dimension has it");
        }
        Json blocks = config.get("replaceable");
        if (blocks != null && !(blocks.isString() && BLOCKS.contains(blocks.asString()))) {
            notes.accept("the list replaceable of the carver is not kept, it digs through the same blocks as the others");
        }
    }

    private static Json begin(String type, Json config) {
        return Json.typed(type).with("probability", config.need("probability")).with("y", config.need("y"));
    }

    private static Json cave(Json config, int most, Json thickness) {
        return begin("minecraft:cave", config)
                .with("count", Json.typed("minecraft:very_biased_to_bottom").with("min_inclusive", Json.of(0)).with("max_inclusive", Json.of(most)))
                .with("thickness", thickness).with("room_vertical_radius_multiplier", provider(config.need("yScale")))
                .with("horizontal_radius_multiplier", provider(config.need("horizontal_radius_multiplier")))
                .with("vertical_radius_multiplier", provider(config.need("vertical_radius_multiplier"))).with("floor_level", provider(config.need("floor_level")));
    }

    /** In 1.20.1 a float provider keeps its fields inside value. Constants already have a numeric value. */
    private static Json provider(Json source) {
        if (!source.isObject() || !source.has("value") || !source.need("value").isObject()) {
            return source;
        }
        Json flat = Json.typed(source.need("type").asString());
        source.need("value").members().forEach(flat::with);
        return flat;
    }

    private static Json thickness(float max, float plateau) {
        return Json.typed("minecraft:trapezoid").with("min", Json.of(0F)).with("max", Json.of(max)).with("plateau", Json.of(plateau));
    }
}
