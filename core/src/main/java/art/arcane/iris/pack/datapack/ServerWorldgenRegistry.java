package art.arcane.iris.pack.datapack;

import java.util.List;

/** The worldgen entries the running server has registered from the datapacks it loaded. */
public interface ServerWorldgenRegistry {
    boolean supportsDataPacks();

    boolean supportsIrisWorldGeneration();

    boolean hasBiome(String key);

    boolean missingDimensionTypes(String... keys);

    List<String> structureKeys();
}
