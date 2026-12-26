package art.arcane.iris.generation.datapack.upgrade;

import art.arcane.iris.generation.datapack.pack.Json;
import art.arcane.iris.generation.datapack.pack.PackFormat;

import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/** From any format since 1.21.1 to 26.3, which rewrote world generation and most of its files. */
final class RewriteStep implements FormatStep {
    @Override
    public PackFormat until() {
        return FormatSteps.REWRITE;
    }

    @Override
    public Json upgrade(PackFormat from, String registry, String id, Json file, Consumer<String> notes) {
        return switch (registry) {
            case NoiseUpgrade.REGISTRY -> NoiseUpgrade.upgrade(file);
            case "worldgen/density_function" -> DensityUpgrade.upgrade(file, Usage.of(id));
            case "worldgen/noise_settings" -> SettingsUpgrade.upgrade(from, file);
            case "worldgen/carver" -> CarverUpgrade.upgrade(file, notes);
            case "worldgen/biome" -> biome(file, notes);
            case "dimension", "worldgen/world_preset" -> InlineSettings.upgrade(registry, file, settings -> SettingsUpgrade.upgrade(from, settings));
            default -> file;
        };
    }

    private static Json biome(Json old, Consumer<String> notes) {
        Json carvers = old.need("carvers");
        Json listed = carvers;
        if (carvers.isObject() && !carvers.has("type")) {
            for (String step : carvers.members().keySet()) {
                if (!step.equals("air")) {
                    throw new IllegalArgumentException("unknown step " + step + " of carvers");
                }
            }
            listed = carvers.has("air") ? carvers.get("air") : Json.array();
        }
        Json biome = Json.object();
        for (Map.Entry<String, Json> member : old.members().entrySet()) {
            biome.with(member.getKey(), member.getKey().equals("carvers") ? inline(listed, notes) : member.getValue());
        }
        return biome;
    }

    private static Json inline(Json carvers, Consumer<String> notes) {
        if (carvers.isString()) {
            return carvers;
        }
        Json upgraded = Json.array();
        for (Json carver : carvers.isArray() ? carvers.elements() : List.of(carvers)) {
            upgraded.add(carver.isString() ? carver : CarverUpgrade.upgrade(carver, notes));
        }
        return upgraded;
    }
}
