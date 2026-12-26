package art.arcane.iris.generation.land;

import art.arcane.iris.generation.datapack.terrain.ColumnMove;
import art.arcane.iris.generation.datapack.terrain.LandBeard;
import art.arcane.iris.generation.datapack.terrain.LandBlocks;
import art.arcane.iris.generation.datapack.terrain.LandColumn;
import art.arcane.iris.generation.memory.MemoryBudget;
import art.arcane.iris.generation.terrain.IrisDimension;

import java.util.List;
import java.util.function.DoubleBinaryOperator;

/** All land of other dimensions in one Iris dimension. Thread-safe. */
public interface LandRuntime extends AutoCloseable {
    /**
     * @param regions    null when no region has land
     * @param irisHeight the world Y of Iris' ground as it is without any land
     * @param shared     a runtime of the same engine whose dimensions and finished chunks are used again, or null
     */
    record Options(IrisDimension dimension, long seed, LandRegions regions, DoubleBinaryOperator irisHeight, MemoryBudget budget,
                   LandSource source, LandRuntime shared) {
    }

    /** Null when no region of the dimension has land. */
    static LandRuntime create(Options options) {
        return options.regions() == null ? null : new RegionLands(options);
    }

    List<Land> lands();

    LandPlan plan();

    LandBiomes biomes();

    /** The final ground of a chunk, or null for a chunk that is all Iris. */
    LandColumns columns(int chunkX, int chunkZ);

    /** Whether the final ground of a chunk, land and Iris beside it, comes back at once. Making it can take seconds. */
    default boolean isMade(int chunkX, int chunkZ) {
        return true;
    }

    /** The land as the game makes it, before the offset and the bend. */
    LandBlocks chunk(Land land, int chunkX, int chunkZ);

    /** One column as structures of the game see it, before surface rules and carvers. */
    LandColumn column(Land land, int blockX, int blockZ);

    /**
     * The first free land Y above the ground before surface rules and carvers, or the bottom of the dimension where a
     * column is empty. For planning, because it never waits for a structure.
     */
    default int floor(Land land, int blockX, int blockZ) {
        return column(land, blockX, blockZ).floor();
    }

    /** The biome of a block as a number of the land's {@code biomes()}, without making the chunk. */
    int biome(Land land, int blockX, int landY, int blockZ);

    /** What the bend does to a land column, without the offset. Its floor is that of the finished chunk. */
    ColumnMove move(int blockX, int blockZ);

    LandPalette palette(Land land);

    /** Installed by the game's side. Forgets every chunk made before. Without it no ground follows a structure. */
    void beards(Beards beards);

    @Override
    void close();

    /**
     * Names what structures of the game do to the ground of a land chunk, null for nothing. It may ask only
     * {@link #column} and {@link #biome}, because the chunk waits for the answer.
     */
    @FunctionalInterface
    interface Beards {
        LandBeard of(Land land, int chunkX, int chunkZ);
    }
}
