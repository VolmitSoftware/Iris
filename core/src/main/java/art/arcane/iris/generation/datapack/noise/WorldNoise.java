package art.arcane.iris.generation.datapack.noise;

import art.arcane.iris.generation.datapack.pack.DataFile;
import art.arcane.iris.generation.datapack.pack.DataFiles;
import art.arcane.iris.generation.datapack.pack.DatapackException;
import art.arcane.iris.generation.datapack.random.GameRandom;
import art.arcane.iris.generation.datapack.random.LegacyRandom;
import art.arcane.iris.generation.datapack.random.PositionalRandom;

import java.util.HashMap;
import java.util.Map;

/** Everything in a dimension that its seed decides: the noises by id and the random numbers by name. For one thread, while loading. */
public final class WorldNoise {
    private static final String REGISTRY = "worldgen/noise";
    private static final String NETHER_TEMPERATURE = "minecraft:nether/temperature";
    private static final String NETHER_VEGETATION = "minecraft:nether/vegetation";

    private final DataFiles files;
    private final long seed;
    private final boolean legacy;
    private final PositionalRandom random;
    private final Map<String, NoiseParameters> parameters = new HashMap<>();
    private final Map<String, NormalNoise> noises = new HashMap<>();
    private final Map<String, PositionalRandom> randoms = new HashMap<>();
    private EndIslands islands;

    public WorldNoise(DataFiles files, long seed, boolean legacyRandomSource) {
        this.files = files;
        this.seed = seed;
        legacy = legacyRandomSource;
        random = GameRandom.create(legacyRandomSource, seed).forkPositional();
    }

    public long seed() {
        return seed;
    }

    public PositionalRandom random() {
        return random;
    }

    public PositionalRandom random(String name) {
        return randoms.computeIfAbsent(DataFiles.fullId(name), id -> random.fromHashOf(id).forkPositional());
    }

    public NoiseParameters parameters(String id) {
        NoiseParameters known = parameters.get(id);
        if (known == null) {
            DataFile file = files.get(REGISTRY, id);
            try {
                known = NoiseParameters.read(file.json());
            } catch (IllegalArgumentException error) {
                throw new DatapackException(file.origin() + ": " + error.getMessage(), error);
            }
            parameters.put(id, known);
        }
        return known;
    }

    public NormalNoise noise(String id) {
        return noises.computeIfAbsent(DataFiles.fullId(id), name -> NormalNoise.create(parameters(name), random.fromHashOf(name)));
    }

    /** The noise as density functions see it: two of the Nether keep their old seeds in every dimension. */
    public NormalNoise densityNoise(String id) {
        return switch (id) {
            case NETHER_TEMPERATURE -> NormalNoise.createLegacyNether(parameters(id), new LegacyRandom(seed));
            case NETHER_VEGETATION -> NormalNoise.createLegacyNether(parameters(id), new LegacyRandom(seed + 1L));
            default -> noise(id);
        };
    }

    public BlendedNoise blended(BlendedNoise.Shape shape) {
        return new BlendedNoise(legacy ? new LegacyRandom(seed) : random.fromHashOf(BlendedNoise.SEED), shape);
    }

    public EndIslands islands() {
        if (islands == null) {
            islands = new EndIslands(seed);
        }
        return islands;
    }
}
