package art.arcane.iris.generation.datapack.upgrade;

import art.arcane.iris.generation.datapack.pack.DataFiles;
import art.arcane.iris.generation.datapack.pack.FixedNames;
import art.arcane.iris.generation.datapack.pack.Json;
import art.arcane.iris.generation.datapack.pack.PackFormat;

import java.util.List;
import java.util.Set;
import java.util.function.Consumer;

/**
 * Brings files of older formats to {@link PackFormat#CURRENT}. Land from upgraded files is close to that of the older
 * game and never bit for bit the same, because the game itself changed how it adds and interpolates.
 */
public final class FormatSteps {
    static final PackFormat OLDEST = PackFormat.of(15);
    /** Minecraft 26.3, which rewrote world generation. */
    public static final PackFormat REWRITE = PackFormat.of(121);
    private static final List<FormatStep> STEPS = List.of(new RewriteStep(), new UpscaleStep());
    private static final String BLOCKS = "block";
    private static final Set<String> FLUIDS_AND_AIR = Set.of("minecraft:air", "minecraft:cave_air", "minecraft:void_air", "minecraft:water",
            "minecraft:lava");

    private FormatSteps() {
    }

    /** @param notes gets a sentence for everything that the current format cannot say and the land therefore lacks */
    public static Json upgrade(PackFormat format, String registry, String id, Json file, Consumer<String> notes) {
        if (format.before(OLDEST)) {
            throw new IllegalArgumentException("format " + format + " is older than " + OLDEST + " and is not supported");
        }
        Json current = file;
        for (FormatStep step : STEPS) {
            if (format.before(step.until())) {
                current = step.upgrade(format, registry, id, current, notes);
            }
        }
        return current;
    }

    /** The folder that a pack of this format keeps a registry in. */
    public static String folder(PackFormat format, String registry) {
        if (!format.before(REWRITE)) {
            return registry;
        }
        return switch (registry) {
            case "block", "fluid", "item", "entity_type", "game_event" ->
                    format.before(PackFormat.of(48)) ? registry + "s" : registry;
            case "worldgen/feature" -> "worldgen/configured_feature";
            case "worldgen/carver" -> "worldgen/configured_carver";
            default -> registry;
        };
    }

    /** An entry that upgraded files refer to and a game of this format does not have, or null. */
    public static Json added(PackFormat game, String registry, String id) {
        return game.before(REWRITE) && registry.equals(NoiseUpgrade.REGISTRY) ? NoiseUpgrade.nether(id) : null;
    }

    /** Whether a tag holds a block, for tags that a game of this format does not have, or null when the files tell it. */
    public static Boolean tagged(PackFormat game, DataFiles files, String registry, String tag, String entry) {
        if (!game.before(REWRITE) || !registry.equals(BLOCKS)) {
            return null;
        }
        return switch (tag) {
            // Carvers named the blocks that they dig through.
            case FixedNames.UNCARVABLE -> !files.tag(BLOCKS, FixedNames.OVERWORLD_CARVABLE).contains(entry)
                    && !files.tag(BLOCKS, FixedNames.NETHER_CARVABLE).contains(entry);
            // The game asked the block itself. Land has no other blocks that a player can walk through.
            case FixedNames.BLOCKS_MOTION -> !FLUIDS_AND_AIR.contains(entry);
            default -> null;
        };
    }
}
