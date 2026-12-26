package art.arcane.iris.generation.datapack.pack;

import art.arcane.iris.generation.datapack.upgrade.FormatSteps;

import java.util.List;

/** What Iris asks the files of a land for by a name in its code. No file leads there, so whoever copies a dimension has to add it. */
public final class FixedNames {
    public static final String SURFACE = "minecraft:surface";
    public static final String SURFACE_SECONDARY = "minecraft:surface_secondary";
    public static final String CLAY_BANDS = "minecraft:clay_bands_offset";
    public static final String BADLANDS_PILLAR = "minecraft:badlands_pillar";
    public static final String BADLANDS_PILLAR_ROOF = "minecraft:badlands_pillar_roof";
    public static final String BADLANDS_SURFACE = "minecraft:badlands_surface";
    public static final String ICEBERG_PILLAR = "minecraft:iceberg_pillar";
    public static final String ICEBERG_PILLAR_ROOF = "minecraft:iceberg_pillar_roof";
    public static final String ICEBERG_SURFACE = "minecraft:iceberg_surface";

    public static final String UNCARVABLE = "minecraft:uncarvable";
    public static final String BLOCKS_MOTION = "minecraft:blocks_motion_in_heightmap";
    /** Together the opposite of {@link #UNCARVABLE}, which games before 26.3 do not have. */
    public static final String OVERWORLD_CARVABLE = "minecraft:overworld_carver_replaceables";
    public static final String NETHER_CARVABLE = "minecraft:nether_carver_replaceables";

    public static final String IS_OCEAN = "minecraft:is_ocean";
    public static final String IS_DEEP_OCEAN = "minecraft:is_deep_ocean";
    public static final String IS_RIVER = "minecraft:is_river";
    public static final String IS_BEACH = "minecraft:is_beach";

    private static final List<String> NOISES = List.of(SURFACE, SURFACE_SECONDARY, CLAY_BANDS, BADLANDS_PILLAR, BADLANDS_PILLAR_ROOF,
            BADLANDS_SURFACE, ICEBERG_PILLAR, ICEBERG_PILLAR_ROOF, ICEBERG_SURFACE);
    // Their order is the one that biome numbers of the End follow.
    private static final List<String> END_BIOMES = List.of("minecraft:the_end", "minecraft:end_highlands", "minecraft:end_midlands",
            "minecraft:small_end_islands", "minecraft:end_barrens");
    private static final List<String> BIOME_TAGS = List.of(IS_OCEAN, IS_DEEP_OCEAN, IS_RIVER, IS_BEACH);

    private FixedNames() {
    }

    /** Entries of {@code worldgen/noise}, needed by every dimension. */
    public static List<String> noises() {
        return NOISES;
    }

    /** Entries of {@code worldgen/biome}, needed by dimensions with the biome source {@code the_end}. */
    public static List<String> endBiomes() {
        return END_BIOMES;
    }

    /** Tags of {@code block}, needed by every dimension of a game with this format. Without its file the dimension does not load. */
    public static List<String> blockTags(PackFormat game) {
        return game.before(FormatSteps.REWRITE) ? List.of(OVERWORLD_CARVABLE, NETHER_CARVABLE) : List.of(UNCARVABLE, BLOCKS_MOTION);
    }

    /** Tags of {@code worldgen/biome}. The land does not need them, they tell its seas and shores apart. */
    public static List<String> biomeTags() {
        return BIOME_TAGS;
    }
}
