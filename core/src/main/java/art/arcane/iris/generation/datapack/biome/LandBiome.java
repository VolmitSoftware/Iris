package art.arcane.iris.generation.datapack.biome;

import art.arcane.iris.generation.datapack.noise.SimplexNoise;
import art.arcane.iris.generation.datapack.pack.DataFile;
import art.arcane.iris.generation.datapack.pack.DataFiles;
import art.arcane.iris.generation.datapack.pack.DatapackException;
import art.arcane.iris.generation.datapack.pack.Json;
import art.arcane.iris.generation.datapack.random.LegacyRandom;

import java.util.List;

/** What land needs to know about a biome: its temperature and its carvers. */
public final class LandBiome {
    public static final String REGISTRY = "worldgen/biome";
    private static final String CARVERS = "worldgen/carver";
    private static final int SNOW_ABOVE_SEA = 17;
    private static final float SNOW_BELOW = 0.15F;
    private static final float MELTS_ABOVE = 0.1F;
    // These are the same in every world.
    private static final SimplexNoise HEIGHT_NOISE = new SimplexNoise(new LegacyRandom(1234L));
    private static final SimplexNoise DETAIL_NOISE = new SimplexNoise(new LegacyRandom(2345L));
    private static final LegacyRandom FROZEN_RANDOM = new LegacyRandom(3456L);
    private static final SimplexNoise FROZEN_LOW = new SimplexNoise(FROZEN_RANDOM);
    private static final SimplexNoise FROZEN_MIDDLE = new SimplexNoise(FROZEN_RANDOM);
    private static final SimplexNoise FROZEN_HIGH = new SimplexNoise(FROZEN_RANDOM);

    private final String id;
    private final float temperature;
    private final boolean frozen;
    private final List<Json> carvers;

    private LandBiome(String id, float temperature, boolean frozen, List<Json> carvers) {
        this.id = id;
        this.temperature = temperature;
        this.frozen = frozen;
        this.carvers = carvers;
    }

    static LandBiome read(DataFiles files, String id) {
        DataFile file = files.get(REGISTRY, id);
        try {
            Json biome = file.json();
            return new LandBiome(id, biome.need("temperature").asFloat(), isFrozen(biome), files.list(CARVERS, biome.need("carvers")));
        } catch (IllegalArgumentException error) {
            throw new DatapackException(file.origin() + ": " + error.getMessage(), error);
        }
    }

    private static boolean isFrozen(Json biome) {
        if (!biome.has("temperature_modifier")) {
            return false;
        }
        String modifier = biome.get("temperature_modifier").asString();
        return switch (modifier) {
            case "none" -> false;
            case "frozen" -> true;
            default -> throw new IllegalArgumentException("unknown temperature_modifier " + modifier);
        };
    }

    public String id() {
        return id;
    }

    /** Ids of carvers, or carvers written inside of the biome. */
    public List<Json> carvers() {
        return carvers;
    }

    public boolean snows(int blockX, int blockY, int blockZ, int seaLevel) {
        return temperature(blockX, blockY, blockZ, seaLevel) < SNOW_BELOW;
    }

    /** Whether icebergs of a frozen ocean are a little lower. */
    public boolean meltsIcebergs(int blockX, int blockZ, int seaLevel) {
        return temperature(blockX, seaLevel, blockZ, seaLevel) > MELTS_ABOVE;
    }

    private float temperature(int blockX, int blockY, int blockZ, int seaLevel) {
        float base = frozen && thaws(blockX, blockZ) ? 0.2F : temperature;
        int snowLevel = seaLevel + SNOW_ABOVE_SEA;
        if (blockY <= snowLevel) {
            return base;
        }
        float variation = HEIGHT_NOISE.get(blockX / 8F, blockZ / 8F) * 8F;
        return base - (variation + blockY - snowLevel) * 0.05F / 40F;
    }

    private static boolean thaws(int blockX, int blockZ) {
        double x = blockX * 0.05D;
        double z = blockZ * 0.05D;
        float large = FROZEN_LOW.get(x, z) * 0.14285715F;
        large += FROZEN_MIDDLE.get(x * 0.5D, z * 0.5D) * 0.2857143F;
        large += FROZEN_HIGH.get(x * 0.25D, z * 0.25D) * 0.5714286F;
        double edge = DETAIL_NOISE.get(blockX * 0.2D, blockZ * 0.2D);
        return large * 7F + edge < 0.3D && DETAIL_NOISE.get(blockX * 0.09D, blockZ * 0.09D) < 0.8D;
    }
}
