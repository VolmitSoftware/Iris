package art.arcane.iris.probe;

import com.google.common.collect.ImmutableSet;
import net.minecraft.core.Holder;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.WorldGenRegion;
import net.minecraft.util.context.ContextMap;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.NoiseBiomeResolver;
import net.minecraft.world.level.chunk.CarvingMask;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.chunk.PalettedContainerFactory;
import net.minecraft.world.level.chunk.ProtoChunk;
import net.minecraft.world.level.chunk.UpgradeData;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.dimension.LevelStem;
import net.minecraft.world.level.levelgen.Beardifier;
import net.minecraft.world.level.levelgen.ChunkTerrainBuilder;
import net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator;
import net.minecraft.world.level.levelgen.NoiseChunk;
import net.minecraft.world.level.levelgen.NoiseColumn;
import net.minecraft.world.level.levelgen.NoiseGeneratorSettings;
import net.minecraft.world.level.levelgen.NoiseSettings;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.VerticalAnchor;
import net.minecraft.world.level.levelgen.blending.Blender;
import net.minecraft.world.level.levelgen.densityfunction.DensityVolume;
import net.minecraft.world.level.levelgen.densityfunction.SamplerContext;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** The land that the game itself makes of one dimension, before features. */
final class LandGameTerrain {
    private static final Method NOISE_BIOMES = method(ChunkGenerator.class, "doCreateNoiseBiomes", Blender.class, RandomState.class,
            ProtoChunk.class, PalettedContainerFactory.class);
    private static final Method NOISE_CHUNK = method(NoiseBasedChunkGenerator.class, "createNoiseChunk", RandomState.class,
            DensityVolume.class, ContextMap.class);
    private static final Method CARVING_MASK = method(NoiseBasedChunkGenerator.class, "generateCarvingMask", ChunkAccess.class,
            Blender.class, RandomState.class, WorldGenRegion.class, NoiseBiomeResolver.class, LevelHeightAccessor.class,
            VerticalAnchor.Context.class);

    // Paper asks a world whether its bedrock is flat.
    private static final ServerLevel LEVEL = WorldgenStageBench.paperConfiguredLevel();

    private final NoiseBasedChunkGenerator generator;
    private final LevelHeightAccessor heights;
    private final PalettedContainerFactory containers;
    private final RandomState random;
    private final Set<Holder<Biome>> possibleBiomes;
    private final Map<Long, Holder<Biome>> carverBiomes = new HashMap<>();
    private boolean remembersCarverBiomes;
    private long carved;

    LandGameTerrain(RegistryAccess registries, LevelStem stem, long seed) {
        generator = (NoiseBasedChunkGenerator) stem.generator();
        heights = LevelHeightAccessor.create(stem.type().value().minY(), stem.type().value().height());
        containers = PalettedContainerFactory.create(registries);
        random = RandomState.createForGenerator(registries.lookupOrThrow(Registries.NOISE), seed, generator, heights);
        possibleBiomes = ImmutableSet.copyOf(generator.getBiomeSource().possibleBiomes());
    }

    /** The dimension of its own file, or else of a world preset. */
    static LevelStem stem(RegistryAccess registries, String dimension, String preset) {
        ResourceKey<LevelStem> key = ResourceKey.create(Registries.LEVEL_STEM, Identifier.parse(dimension));
        return registries.lookup(Registries.LEVEL_STEM).flatMap(stems -> stems.get(key)).map(Holder.Reference::value)
                .orElseGet(() -> registries.lookupOrThrow(Registries.WORLD_PRESET)
                        .getOrThrow(ResourceKey.create(Registries.WORLD_PRESET, Identifier.parse(preset))).value()
                        .createWorldDimensions().get(key).orElseThrow());
    }

    private static Method method(Class<?> owner, String name, Class<?>... parameters) {
        try {
            Method method = owner.getDeclaredMethod(name, parameters);
            method.setAccessible(true);
            return method;
        } catch (NoSuchMethodException failure) {
            throw new IllegalStateException(owner.getSimpleName() + " has no " + name, failure);
        }
    }

    private Object invoke(Method method, Object... arguments) {
        try {
            return method.invoke(generator, arguments);
        } catch (InvocationTargetException failure) {
            throw new IllegalStateException(method.getName() + " failed", failure.getCause());
        } catch (IllegalAccessException failure) {
            throw new IllegalStateException(method.getName() + " is not accessible", failure);
        }
    }

    /** A chunk with its noise biomes only. */
    ProtoChunk noiseBiomes(int chunkX, int chunkZ) {
        ProtoChunk chunk = new ProtoChunk(new ChunkPos(chunkX, chunkZ), UpgradeData.EMPTY, heights, containers, null);
        invoke(NOISE_BIOMES, Blender.empty(), random, chunk, containers);
        return chunk;
    }

    /**
     * A chunk with biomes and terrain. The game keeps the biome that a thread found last, and of two equally near biomes
     * takes that one, so each chunk gets a thread of its own to make its result repeatable.
     */
    ProtoChunk chunk(int chunkX, int chunkZ) {
        return chunk(chunkX, chunkZ, Beardifier.EMPTY);
    }

    /** @param structures what the structures around the chunk do to its ground */
    ProtoChunk chunk(int chunkX, int chunkZ, Beardifier structures) {
        Map<Long, ProtoChunk> chunks = new HashMap<>();
        for (int x = chunkX - 1; x <= chunkX + 1; x++) {
            for (int z = chunkZ - 1; z <= chunkZ + 1; z++) {
                int neighbourX = x;
                int neighbourZ = z;
                inNewThread(() -> chunks.put(ChunkPos.pack(neighbourX, neighbourZ), noiseBiomes(neighbourX, neighbourZ)));
            }
        }
        ProtoChunk chunk = chunks.get(ChunkPos.pack(chunkX, chunkZ));
        inNewThread(() -> finish(chunk, (quartX, quartY, quartZ) -> chunks.get(ChunkPos.pack(quartX >> 2, quartZ >> 2)).getNoiseBiomeChunk()
                .getNoiseBiome(quartX, quartY, quartZ), structures));
        return chunk;
    }

    /** The bare column that structures look at before a chunk exists. */
    NoiseColumn column(int blockX, int blockZ) {
        return generator.getBaseColumn(blockX, blockZ, heights, random);
    }

    /** The biome that structures find at a block before a chunk exists. */
    Holder<Biome> biome(int blockX, int landY, int blockZ) {
        List<Holder<Biome>> found = new ArrayList<>(1);
        inNewThread(() -> found.add(generator.getBiomeSource().createResolver(random.createClimateSampler(SamplerContext.EMPTY_UNCACHED))
                .getNoiseBiome(blockX >> 2, landY >> 2, blockZ >> 2)));
        return found.getFirst();
    }

    private static void inNewThread(Runnable task) {
        Throwable[] failure = new Throwable[1];
        Thread thread = new Thread(task, "land");
        thread.setUncaughtExceptionHandler((ignored, error) -> failure[0] = error);
        thread.start();
        try {
            thread.join();
        } catch (InterruptedException interrupted) {
            throw new IllegalStateException(interrupted);
        }
        if (failure[0] != null) {
            throw new IllegalStateException(failure[0]);
        }
    }

    /** Finds the biome that decides about carvers once for each chunk, as a server does. Belongs to measurements. */
    void rememberCarverBiomes() {
        remembersCarverBiomes = true;
    }

    private NoiseBiomeResolver remembered(NoiseBiomeResolver resolver) {
        return !remembersCarverBiomes ? resolver : (quartX, quartY, quartZ) -> carverBiomes.computeIfAbsent(
                ChunkPos.pack(quartX, quartZ), key -> resolver.getNoiseBiome(quartX, quartY, quartZ));
    }

    private static long count(CarvingMask mask, NoiseSettings noise) {
        long count = 0L;
        for (int column = 0; mask != null && column < 256; column++) {
            CarvingMask.Column blocks = mask.getColumn(column >> 4, column & 15);
            for (int y = noise.minY(); y < noise.minY() + noise.height(); y++) {
                count += blocks.isCarved(y) ? 1L : 0L;
            }
        }
        return count;
    }

    /** How many blocks the carvers of the game took in all chunks so far. */
    long carved() {
        return carved;
    }

    /** Gives a chunk its biomes and terrain as the game does, on this thread. */
    void finish(ProtoChunk chunk, NoiseBiomeResolver neighbours) {
        finish(chunk, neighbours, Beardifier.EMPTY);
    }

    private void finish(ProtoChunk chunk, NoiseBiomeResolver neighbours, Beardifier structures) {
        generator.createBiomes(neighbours, random, chunk).join();
        chunk.setPersistedStatus(ChunkStatus.BIOMES);
        NoiseGeneratorSettings settings = generator.generatorSettings().value();
        NoiseSettings noise = settings.noiseSettings().clampToHeightAccessor(chunk.getHeightAccessorForGeneration());
        if (noise.height() <= 0) {
            return;
        }
        DensityVolume volume = new DensityVolume(16, noise.height(), 16, chunk.getPos().getMinBlockX(), noise.minY(), chunk.getPos().getMinBlockZ());
        ContextMap context = ContextMap.builder().set(Beardifier.CONTEXT_KEY, structures).build();
        try (NoiseChunk noiseChunk = (NoiseChunk) invoke(NOISE_CHUNK, random, volume, context)) {
            NoiseBiomeResolver resolver = generator.getBiomeSource().createResolver(settings.noiseRouter().createClimateSampler(noiseChunk.cachingSamplers()));
            CarvingMask mask = (CarvingMask) invoke(CARVING_MASK, chunk, Blender.empty(), random, null, remembered(resolver),
                    chunk.getHeightAccessorForGeneration(), random.verticalAnchors());
            carved += remembersCarverBiomes ? 0L : count(mask, noise);
            new ChunkTerrainBuilder(random, noiseChunk.cachingSamplers(), noiseChunk.volumeWithBlocks(), settings.materialRule().value(),
                    chunk, possibleBiomes, LEVEL).fillChunk(chunk, noiseChunk, mask, LEVEL, null);
        }
    }
}
