package art.arcane.iris.generation.datapack.terrain;

import art.arcane.iris.generation.datapack.height.Heights;
import art.arcane.iris.generation.datapack.pack.DataFile;
import art.arcane.iris.generation.datapack.pack.DataFiles;
import art.arcane.iris.generation.datapack.pack.DatapackException;
import art.arcane.iris.generation.datapack.pack.Json;

/**
 * One file of the registry {@code worldgen/noise_settings}. Fields that the game does not know are ignored as it does,
 * among them {@code aquifers_enabled} and {@code ore_veins_enabled} of older versions.
 */
public record NoiseSettings(String origin, int minY, int height, int seaLevel, Json defaultFluid, Json router, Json materialRule, Json aquifers,
                            boolean legacyRandom) {
    public static final String REGISTRY = "worldgen/noise_settings";
    private static final int LOWEST = -2032;
    private static final int ABOVE_HIGHEST = 2032;

    /** Reads the settings that a dimension names, or those written inside of its file. */
    public static NoiseSettings read(DataFiles files, Json settings, String origin) {
        if (settings.isString()) {
            DataFile file = files.get(REGISTRY, DataFiles.fullId(settings.asString()));
            return read(files, file.json(), file.origin());
        }
        try {
            Json noise = settings.need("noise");
            int minY = noise.need("min_y").asInt();
            int height = noise.need("height").asInt();
            check(minY, height);
            return new NoiseSettings(origin, minY, height, settings.need("sea_level").asInt(), settings.need("default_fluid"),
                    settings.need("noise_router"), settings.need("material_rule"), settings.get("aquifers"),
                    settings.need("legacy_random_source").asBoolean());
        } catch (IllegalArgumentException error) {
            throw new DatapackException(origin + ": " + error.getMessage(), error);
        }
    }

    /** Refuses what is outside of the limits that the game has for every dimension. */
    static void check(int minY, int height) {
        if (minY < LOWEST || height < 0 || height > ABOVE_HIGHEST - minY || minY % 16 != 0 || height % 16 != 0) {
            throw new IllegalArgumentException("a height of " + height + " from " + minY + " is not possible");
        }
    }

    /** The heights that files refer to when they say {@code above_bottom}, {@code below_top} or {@code relative_to_sea_level}. */
    public Heights anchors(int worldMinY, int worldHeight) {
        return new Heights(Math.max(worldMinY, minY), Math.min(worldHeight, height), seaLevel);
    }
}
