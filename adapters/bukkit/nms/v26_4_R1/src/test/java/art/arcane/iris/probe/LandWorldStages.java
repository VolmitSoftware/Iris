package art.arcane.iris.probe;

import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.generation.terrain.IrisDimension;
import art.arcane.iris.platform.bukkit.nms.BukkitStructureStagePolicy;
import art.arcane.iris.structure.nativegen.IrisLandPolicy;
import art.arcane.iris.structure.nativegen.NativeStructureOwnershipRecord;
import art.arcane.iris.structure.nativegen.NativeStructureStartPlan;
import art.arcane.volmlib.nativelib.minecraft26_2.land.NativeLandFeatureStage;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import art.arcane.volmlib.nativelib.terrain.structure.StructureSeaSurface;
import art.arcane.volmlib.nativelib.terrain.structure.StructureStagePolicy;
import art.arcane.volmlib.nativelib.terrain.structure.StructureStrata;
import art.arcane.volmlib.nativelib.v26_4_R1.terrain.NativeBukkitStructureStage;
import art.arcane.volmlib.nativelib.v26_4_R1.terrain.NativeLandStage;
import art.arcane.volmlib.nativelib.v26_4_R1.terrain.NativeStructureReferenceEnvelope;
import io.papermc.paper.configuration.WorldConfiguration;
import net.minecraft.core.Holder;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerChunkCache;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.WorldGenRegion;
import net.minecraft.util.datafix.DataFixers;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.StructureManager;
import net.minecraft.world.Difficulty;
import net.minecraft.world.attribute.EnvironmentAttribute;
import net.minecraft.world.attribute.EnvironmentAttributeSystem;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.chunk.ChunkGeneratorStructureState;
import net.minecraft.world.level.chunk.PalettedContainerFactory;
import net.minecraft.world.level.chunk.ProtoChunk;
import net.minecraft.world.level.chunk.UpgradeData;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.dimension.DimensionType;
import net.minecraft.world.level.dimension.LevelStem;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.WorldDimensions;
import net.minecraft.world.level.levelgen.WorldGenSettings;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructureStart;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplateManager;
import net.minecraft.world.level.storage.LevelStorageSource;
import net.minecraft.world.phys.Vec3;
import org.bukkit.NamespacedKey;
import org.bukkit.craftbukkit.block.data.CraftBlockData;
import org.bukkit.craftbukkit.util.CraftStructureTransformer;
import org.mockito.MockedConstruction;

import java.io.IOException;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.AbstractMap;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockConstruction;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.withSettings;

/** What a server does after the engine: the structures of the land and its features, without a server. */
final class LandWorldStages implements AutoCloseable {
    static final BlockState AIR = Blocks.AIR.defaultBlockState();

    private static final String OVERWORLD = "minecraft:overworld";
    private static final NamespacedKey ACTIVATION = new NamespacedKey("iris", "structure_activation");
    private static final int REACH = 8;

    private final Map<BlockState, NativeBlockState> handles = new ConcurrentHashMap<>();
    private final Map<Long, List<StructureStart>> starts = new HashMap<>();
    // A structure can start in a chunk further away, which has no ground yet.
    private final Map<Long, ProtoChunk> started = new HashMap<>();
    private final LandWorld world;
    private final RegistryAccess.Frozen registries;
    private final Path folder;
    private final LevelStorageSource.LevelStorageAccess storage;
    private final StructureTemplateManager templates;
    private final NativeLandStage<IrisDimension> land;
    private final NativeLandFeatureStage<IrisDimension> features;
    private final NativeBukkitStructureStage<Engine, IrisDimension, NativeStructureStartPlan, NativeStructureOwnershipRecord> structures;
    private final LandFeatureWorld level;
    private StructureManager manager;

    LandWorldStages(LandWorld world, Map<Long, ProtoChunk> chunks) throws IOException {
        this.world = world;
        registries = world.game().registries();
        folder = Files.createTempDirectory("iris-land-stages-");
        storage = LevelStorageSource.createDefault(folder).createAccess("templates");
        templates = new StructureTemplateManager(world.game().resources(), storage, DataFixers.getDataFixer(), BuiltInRegistries.BLOCK);
        IrisLandPolicy policy = new IrisLandPolicy(world::engine);
        LevelStem overworld = LandGameTerrain.stem(registries, OVERWORLD, "minecraft:normal");
        land = new NativeLandStage<>(server(overworld), policy, () -> true);
        land.structures().install(policy);
        features = new NativeLandFeatureStage<>(policy);
        ChunkGenerator generator = generator();
        level = new LandFeatureWorld(new LandFeatureWorld.Options(registries, type(overworld.type().value()), generator, world.seed(),
                generator::getSeaLevel, templates), new AbstractMap<>() {
            @Override
            public ProtoChunk get(Object key) {
                ProtoChunk chunk = chunks.get(key);
                return chunk != null ? chunk : started.computeIfAbsent((Long) key, LandWorldStages.this::started);
            }

            @Override
            public Set<Entry<Long, ProtoChunk>> entrySet() {
                return chunks.entrySet();
            }
        });
        BukkitStructureStagePolicy stagePolicy = new BukkitStructureStagePolicy(world.engine());
        structures = new NativeBukkitStructureStage<>(new NativeBukkitStructureStage.Configuration<>(
                generator, null, world.bottom(), withHandles(stagePolicy), stagePolicy, ACTIVATION, land));
    }

    /** A mock that remembers no calls, because there are millions. */
    private static <T> T stub(Class<T> type) {
        return mock(type, withSettings().stubOnly());
    }

    private ProtoChunk started(long key) {
        return new ProtoChunk(ChunkPos.unpack(key), UpgradeData.EMPTY, LevelHeightAccessor.create(world.bottom(), world.height()),
                PalettedContainerFactory.create(registries), null);
    }

    /** What the search for the places of structures asks a server for. */
    private ServerLevel server(LevelStem overworld) throws IOException {
        Path spigot = folder.resolve("spigot.yml");
        Files.writeString(spigot, "config-version: 13\nworld-settings:\n  default:\n    verbose: false\n");
        WorldConfiguration paper = HeadlessStructureConfiguration.load(new HeadlessStructureConfiguration.Options(
                spigot, "world", Level.OVERWORLD, registries.lookupOrThrow(Registries.STRUCTURE_SET)));
        ServerLevel level = stub(ServerLevel.class);
        MinecraftServer server = stub(MinecraftServer.class);
        ServerChunkCache cache = stub(ServerChunkCache.class);
        when(level.registryAccess()).thenReturn(registries);
        when(level.paperConfig()).thenReturn(paper);
        when(level.getServer()).thenReturn(server);
        when(level.getChunkSource()).thenReturn(cache);
        StructureManager manager = stub(StructureManager.class);
        when(level.structureManager()).thenReturn(manager);
        when(manager.shouldGenerateStructures()).thenReturn(true);
        when(server.getStructureTemplateManager()).thenReturn(templates);
        when(server.getWorldGenSettings()).thenReturn(new WorldGenSettings(new WorldOptions(world.seed(), true, false),
                new WorldDimensions(Map.of(LevelStem.OVERWORLD, overworld))));
        ChunkGenerator generator = overworld.generator();
        DimensionType type = overworld.type().value();
        RandomState random = RandomState.createForGenerator(registries.lookupOrThrow(Registries.NOISE), world.seed(), generator,
                LevelHeightAccessor.create(type.minY(), type.height()));
        ChunkGeneratorStructureState state = generator.createState(registries.lookupOrThrow(Registries.STRUCTURE_SET), random, world.seed(), paper);
        when(cache.getGeneratorState()).thenReturn(state);
        return level;
    }

    /** The generator of the world as features and structures ask for it. */
    private ChunkGenerator generator() {
        int sea = world.bottom() + world.engine().getDimension().getFluidHeight();
        ChunkGenerator generator = stub(ChunkGenerator.class);
        when(generator.getMinY()).thenReturn(world.bottom());
        when(generator.getGenDepth()).thenReturn(world.height());
        when(generator.getSeaLevel()).thenAnswer(ignored -> features.seaLevel(sea));
        when(generator.getBiomeGenerationSettings(any())).thenAnswer(call -> features.generationSettings(call.<Holder<Biome>>getArgument(0)));
        return generator;
    }

    private DimensionType type(DimensionType like) {
        return new DimensionType(like.hasFixedTime(), like.hasSkyLight(), like.hasCeiling(), like.hasEnderDragonFight(), like.coordinateScale(),
                world.bottom(), world.height(), world.height(), like.infiniburn(), like.ambientLight(), like.monsterSettings(), like.skybox(),
                like.cardinalLightType(), like.attributes(), like.timelines(), like.defaultClock());
    }

    /** The probe's platform knows blocks by name alone, and the stage wants those of the server. */
    @SuppressWarnings("unchecked")
    private StructureStagePolicy<Engine, NativeStructureStartPlan, NativeStructureOwnershipRecord> withHandles(BukkitStructureStagePolicy policy) {
        return (StructureStagePolicy<Engine, NativeStructureStartPlan, NativeStructureOwnershipRecord>) Proxy.newProxyInstance(
                LandWorldStages.class.getClassLoader(), new Class<?>[]{StructureStagePolicy.class}, (proxy, method, arguments) -> {
                    try {
                        return withHandle(method.invoke(policy, arguments));
                    } catch (InvocationTargetException failure) {
                        throw failure.getCause();
                    }
                });
    }

    private Object withHandle(Object answer) {
        return switch (answer) {
            case NativeBlockState state -> handle(state);
            case StructureSeaSurface sea when sea.fluid() != null -> new StructureSeaSurface(sea.topY(), handle(sea.fluid()));
            case StructureStrata strata -> (StructureStrata) (x, z, surfaceY, submerged) -> {
                StructureStrata.Column column = strata.column(x, z, surfaceY, submerged);
                return new StructureStrata.Column() {
                    @Override
                    public NativeBlockState block(int y) {
                        return handle(column.block(y));
                    }

                    @Override
                    public int soilDepth() {
                        return column.soilDepth();
                    }
                };
            };
            case null, default -> answer;
        };
    }

    private NativeBlockState handle(NativeBlockState state) {
        return handles.computeIfAbsent(world.state(state), known -> {
            CraftBlockData data = CraftBlockData.createData(known);
            NativeBlockState handle = stub(NativeBlockState.class);
            when(handle.placementHandle()).thenReturn(data);
            when(handle.key()).thenReturn(data.getAsString());
            return handle;
        });
    }

    String name(StructureStart start) {
        return String.valueOf(registries.lookupOrThrow(Registries.STRUCTURE).getKey(start.getStructure()));
    }

    /** The structures of the land that start in a chunk. */
    List<StructureStart> starts(int chunkX, int chunkZ) {
        return starts.computeIfAbsent(ChunkPos.pack(chunkX, chunkZ), key -> land.structures().starts(new ChunkPos(chunkX, chunkZ)).stream()
                .filter(NativeStructureReferenceEnvelope::contentFitsReferenceRange).toList());
    }

    List<StructureStart> reaching(int chunkX, int chunkZ) {
        List<StructureStart> reaching = new ArrayList<>();
        ChunkPos chunk = new ChunkPos(chunkX, chunkZ);
        for (int x = chunkX - REACH; x <= chunkX + REACH; x++) {
            for (int z = chunkZ - REACH; z <= chunkZ + REACH; z++) {
                for (StructureStart start : starts(x, z)) {
                    if (start.getBoundingBox().intersects(chunk.getMinBlockX(), chunk.getMinBlockZ(), chunk.getMaxBlockX(), chunk.getMaxBlockZ())) {
                        reaching.add(start);
                    }
                }
            }
        }
        return reaching;
    }

    WorldGenRegion region(int chunkX, int chunkZ) {
        return level.region(chunkX, chunkZ);
    }

    void decorate(int chunkX, int chunkZ) {
        placeStructures(chunkX, chunkZ);
        placeFeatures(chunkX, chunkZ);
    }

    void placeStructures(int chunkX, int chunkZ) {
        WorldGenRegion region = region(chunkX, chunkZ);
        if (manager == null) {
            ServerLevel server = region.getLevel();
            when(server.getStructureTemplateManager()).thenReturn(templates);
            when(server.getMinecraftWorld()).thenReturn(server);
            // Of a place too far away to have a chunk, which mines and the like ask for.
            Holder<Biome> plains = registries.lookupOrThrow(Registries.BIOME).getOrThrow(Biomes.PLAINS);
            when(server.getUncachedBiome(anyInt(), anyInt(), anyInt())).thenReturn(plains);
            // For the animals and people of a house.
            WorldConfiguration.Entities entities = server.paperConfig().entities;
            entities.behavior = entities.new Behavior();
            entities.spawning.spawnerMobs = entities.spawning.new SpawnerMobs();
            EnvironmentAttributeSystem environment = stub(EnvironmentAttributeSystem.class);
            when(environment.getValue(any(EnvironmentAttribute.class), any(Vec3.class))).thenAnswer(call -> call.<EnvironmentAttribute<?>>getArgument(0).defaultValue());
            when(server.environmentAttributes()).thenReturn(environment);
            when(server.getDifficulty()).thenReturn(Difficulty.NORMAL);
            manager = new Starts(server);
            when(server.structureManager()).thenReturn(manager);
        }
        // Asks the plugins of a running server about every structure.
        try (MockedConstruction<CraftStructureTransformer> events = mockConstruction(CraftStructureTransformer.class, withSettings().stubOnly())) {
            structures.placeVanillaStructures(region, world.chunk(chunkX, chunkZ), manager);
        }
    }

    void placeFeatures(int chunkX, int chunkZ) {
        ProtoChunk chunk = world.chunk(chunkX, chunkZ);
        WorldGenRegion region = region(chunkX, chunkZ);
        features.prepare(region);
        features.run(region, chunk);
        chunk.setPersistedStatus(ChunkStatus.FEATURES);
    }

    /** Knows the structures of the land without a saved world. */
    private final class Starts extends StructureManager {
        private Starts(ServerLevel level) {
            super(level, new WorldOptions(world.seed(), true, false), null);
        }

        @Override
        public List<StructureStart> startsForStructure(int chunkX, int chunkZ, Structure structure) {
            return reaching(chunkX, chunkZ).stream().filter(start -> start.getStructure() == structure).toList();
        }
    }

    @Override
    public void close() throws IOException {
        storage.close();
        HeadlessNativeRegistries.delete(folder);
    }
}
