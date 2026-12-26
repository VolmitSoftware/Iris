package art.arcane.iris.generation.datapack.carve;

import art.arcane.iris.generation.datapack.biome.LandBiome;
import art.arcane.iris.generation.datapack.height.Heights;
import art.arcane.iris.generation.datapack.pack.DataFile;
import art.arcane.iris.generation.datapack.pack.DataFiles;
import art.arcane.iris.generation.datapack.pack.DatapackException;
import art.arcane.iris.generation.datapack.pack.Json;
import art.arcane.iris.generation.datapack.random.LegacyRandom;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** The carvers of every biome of a dimension. */
public final class Carvers {
    private static final String REGISTRY = "worldgen/carver";
    private static final int RANGE = 8;
    private static final int PROTECTED_TOP = 7;

    private final Carver[][] ofBiomes;
    private final long seed;
    private final int minY;
    private final int maxY;
    private final boolean empty;

    private Carvers(Carver[][] ofBiomes, long seed, int minY, int maxY) {
        this.ofBiomes = ofBiomes;
        this.seed = seed;
        this.minY = minY;
        this.maxY = maxY;
        boolean none = true;
        for (Carver[] carvers : ofBiomes) {
            none &= carvers.length == 0;
        }
        empty = none;
    }

    /** @param heights the heights that the noise settings and the dimension have in common */
    public static Carvers read(DataFiles files, List<LandBiome> biomes, Heights heights, long seed) {
        Map<String, Carver> known = new HashMap<>();
        Carver[][] ofBiomes = new Carver[biomes.size()][];
        for (int i = 0; i < ofBiomes.length; i++) {
            List<Json> listed = biomes.get(i).carvers();
            ofBiomes[i] = new Carver[listed.size()];
            for (int j = 0; j < listed.size(); j++) {
                ofBiomes[i][j] = read(files, listed.get(j), heights, known, biomes.get(i).id());
            }
        }
        return new Carvers(ofBiomes, seed, heights.minY() + 1, heights.maxY() - PROTECTED_TOP);
    }

    private static Carver read(DataFiles files, Json carver, Heights heights, Map<String, Carver> known, String biome) {
        if (!carver.isString()) {
            try {
                return Carver.read(carver, heights);
            } catch (IllegalArgumentException error) {
                throw new DatapackException("a carver of the biome " + biome + ": " + error.getMessage(), error);
            }
        }
        String id = DataFiles.fullId(carver.asString());
        Carver read = known.get(id);
        if (read == null) {
            DataFile file = files.get(REGISTRY, id);
            try {
                read = Carver.read(file.json(), heights);
            } catch (IllegalArgumentException error) {
                throw new DatapackException(file.origin() + ": " + error.getMessage(), error);
            }
            known.put(id, read);
        }
        return read;
    }

    /** Whether no biome has a carver. */
    public boolean isEmpty() {
        return empty;
    }

    public CarvingMask mask() {
        return new CarvingMask(minY, maxY);
    }

    /** The biome whose carvers begin in a chunk. */
    public interface Biomes {
        int at(int chunkX, int chunkZ);
    }

    public void carve(int chunkX, int chunkZ, Biomes biomes, CarvingMask mask) {
        mask.clear(chunkX, chunkZ);
        LegacyRandom random = new LegacyRandom(0L);
        for (int x = chunkX - RANGE; x <= chunkX + RANGE; x++) {
            for (int z = chunkZ - RANGE; z <= chunkZ + RANGE; z++) {
                Carver[] carvers = ofBiomes[biomes.at(x, z)];
                for (int i = 0; i < carvers.length; i++) {
                    random.setLargeFeatureSeed(seed + i, x, z);
                    if (random.nextFloat() <= carvers[i].probability()) {
                        carvers[i].carve(random, x, z, mask);
                    }
                }
            }
        }
    }
}
