package art.arcane.iris.generation.land;

import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.iris.generation.datapack.pack.DataFiles;
import art.arcane.iris.generation.datapack.terrain.LandBeard;
import art.arcane.iris.generation.datapack.terrain.LandColumn;
import art.arcane.iris.generation.datapack.terrain.LandDimension;
import art.arcane.iris.generation.datapack.terrain.PackedLand;
import art.arcane.iris.generation.memory.MemoryBudget;

import java.util.concurrent.atomic.AtomicInteger;

/** One dimension with the chunks that were made of it. The runtimes of an engine share it. */
final class LandChunks implements AutoCloseable {
    private final String dimension;
    private final LandDimension source;
    private final IrisBiome[] biomes;
    private final LandPalette palette;
    private final LandGenerators generators;
    private final LandCache<PackedLand> chunks;
    private final LandCache<LandHeights> heights;
    private final AtomicInteger age = new AtomicInteger();
    private volatile Beards beards;

    LandChunks(String dimension, DataFiles files, long seed, MemoryBudget budget) {
        this.dimension = dimension;
        source = LandDimension.load(files, dimension, LandDimension.NORMAL, seed);
        generators = new LandGenerators(source, budget);
        biomes = LandBiomes.of(source, files);
        palette = new ServerPalette(dimension, source);
        chunks = new LandCache<>("Land chunks", budget, land -> (int) land.bytes(), this::make);
        heights = new LandCache<>("Land heights", budget, made -> LandHeights.BYTES,
                (chunkX, chunkZ) -> generators.use(generator -> LandHeights.of(source, generator, chunkX, chunkZ)));
    }

    String dimension() {
        return dimension;
    }

    LandDimension source() {
        return source;
    }

    IrisBiome[] biomes() {
        return biomes;
    }

    LandPalette palette() {
        return palette;
    }

    PackedLand chunk(int chunkX, int chunkZ) {
        return chunks.get(chunkX, chunkZ);
    }

    /** Structures do not change it, so it can plan the ground of chunks that wait for them. */
    LandHeights heights(int chunkX, int chunkZ) {
        return heights.get(chunkX, chunkZ);
    }

    LandColumn column(int blockX, int blockZ) {
        return generators.use(generator -> generator.column(blockX, blockZ).copy());
    }

    int biome(int blockX, int landY, int blockZ) {
        return generators.use(generator -> generator.biome(blockX, landY, blockZ));
    }

    /** Changes whenever the chunks made before are no longer right. */
    int age() {
        return age.get();
    }

    void beards(Beards beards) {
        this.beards = beards;
        age.incrementAndGet();
        chunks.clear();
    }

    private PackedLand make(int chunkX, int chunkZ) {
        Beards beards = this.beards;
        LandBeard beard = beards == null ? null : beards.of(chunkX, chunkZ);
        return generators.use(generator -> generator.chunk(chunkX, chunkZ, beard).pack());
    }

    @Override
    public void close() {
        chunks.close();
        heights.close();
        generators.close();
        // They hold on to the world.
        beards = null;
    }

    @FunctionalInterface
    interface Beards {
        LandBeard of(int chunkX, int chunkZ);
    }
}
