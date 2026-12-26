package art.arcane.iris.probe;

import art.arcane.iris.spi.PlatformLand;
import art.arcane.iris.studio.editor.LandArchives;
import art.arcane.iris.studio.land.LandCapture;
import art.arcane.volmlib.nativelib.minecraft26_2.land.LandEncoder;
import art.arcane.volmlib.nativelib.terrain.land.NativeLandDimension;
import art.arcane.volmlib.nativelib.terrain.land.LandFormat;
import art.arcane.volmlib.nativelib.terrain.land.LandPart;
import art.arcane.volmlib.nativelib.terrain.land.LandTerrain;
import art.arcane.volmlib.nativelib.terrain.land.NativeLand;
import art.arcane.volmlib.nativelib.minecraft26_2.land.NativeLandGame;
import com.google.gson.JsonElement;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderGetter;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.StructureManager;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.NoiseBiomeResolver;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.chunk.PalettedContainerFactory;
import net.minecraft.world.level.chunk.ProtoChunk;
import net.minecraft.world.level.chunk.UpgradeData;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.dimension.LevelStem;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.blending.Blender;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import net.minecraft.world.level.levelgen.synth.NormalNoise;
import org.mockito.Mockito;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.SortedMap;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/** The registries and dimensions of a game without its server. */
final class HeadlessLand implements NativeLand, PlatformLand, AutoCloseable {
    static final List<String> VANILLA = List.of("minecraft:overworld", "minecraft:the_nether", "minecraft:the_end");
    private final HeadlessNativeRegistries loaded;
    private final Map<String, LevelStem> dimensions = new LinkedHashMap<>();
    private final Map<String, String> placements = new HashMap<>();
    private final ServerLevel paperLevel;
    private final LandEncoder encoder;

    private HeadlessLand(HeadlessNativeRegistries loaded) {
        this.loaded = loaded;
        this.paperLevel = WorldgenStageBench.paperConfiguredLevel();
        this.encoder = new LandEncoder(registries(), new NativeLandGame(), type -> type.getName().startsWith("net.minecraft.") ? "" : "testmod");
    }

    static HeadlessLand vanilla() throws IOException {
        HeadlessLand land = new HeadlessLand(load(Files.createTempDirectory("iris-land-")));
        land.registries().lookupOrThrow(Registries.WORLD_PRESET).getOrThrow(WorldPresets.NORMAL).value()
                .createWorldDimensions().dimensions().forEach((key, stem) -> land.dimensions.put(key.identifier().toString(), stem));
        return land;
    }

    /** Packs the files as Studio gets them and loads the ZIP as a datapack on top of the game's own. */
    static HeadlessLand datapack(SortedMap<String, JsonElement> files) throws IOException {
        byte[] archive = LandArchives.of(files);
        Path directory = Files.createTempDirectory("iris-land-");
        try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(archive))) {
            for (ZipEntry entry = zip.getNextEntry(); entry != null; entry = zip.getNextEntry()) {
                Path file = directory.resolve(entry.getName());
                Files.createDirectories(file.getParent());
                Files.write(file, zip.readAllBytes());
            }
        }
        HeadlessLand land = new HeadlessLand(load(directory));
        land.registries().lookupOrThrow(Registries.LEVEL_STEM).listElements()
                .forEach(stem -> land.dimensions.put(stem.key().identifier().toString(), stem.value()));
        return land;
    }

    private static HeadlessNativeRegistries load(Path directory) throws IOException {
        HeadlessNativeBootstrap.initialize();
        try (PaperRegistryScope scope = PaperRegistryScope.open()) {
            return HeadlessNativeRegistries.load(directory);
        } catch (RuntimeException failure) {
            HeadlessNativeRegistries.delete(directory);
            throw failure;
        }
    }

    RegistryAccess registries() {
        return loaded.registries();
    }

    void generator(String dimension, ChunkGenerator generator) {
        dimensions.computeIfPresent(dimension, (id, stem) -> new LevelStem(stem.type(), generator));
    }

    ChunkGenerator generator(String dimension) {
        return dimensions.get(dimension).generator();
    }

    /** The biomes that mods place in code, or null for none. */
    void placement(String dimension, String json) {
        placements.put(dimension, json);
    }

    LandCapture capture(String dimension) {
        return LandCapture.of(this, new NativeLandDimension(dimension, dimension));
    }

    /** Blocks after noise, material rules and carvers, and their biomes. */
    Chunk chunk(String dimension, long seed, int chunkX, int chunkZ) {
        LevelStem stem = dimensions.get(dimension);
        ChunkGenerator generator = stem.generator();
        LevelHeightAccessor heights = LevelHeightAccessor.create(stem.type().value().minY(), stem.type().value().height());
        HolderGetter<NormalNoise> noises = registries().lookupOrThrow(Registries.NOISE);
        RandomState random = RandomState.createForGenerator(noises, seed, generator, heights);
        PalettedContainerFactory containers = PalettedContainerFactory.create(registries());
        ProtoChunk chunk = new ProtoChunk(new ChunkPos(chunkX, chunkZ), UpgradeData.EMPTY, heights, containers, null);
        NoiseBiomeResolver resolver = generator.getBiomeSource().createCachingResolver(random);
        chunk.fillNoiseBiomesFromNoise(containers, resolver);
        generator.createBiomes(resolver, random, chunk).join();
        chunk.setPersistedStatus(ChunkStatus.BIOMES);
        LevelAccessor level = Mockito.mock(LevelAccessor.class);
        Mockito.when(level.getMinecraftWorld()).thenReturn(paperLevel);
        StructureManager structures = Mockito.mock(StructureManager.class, Mockito.withSettings().useConstructor(level, null, null));
        ChunkAccess built = generator.buildTerrain(chunk, Blender.empty(), random, structures, null,
                generator.getBiomeSource().possibleBiomes()).join();
        List<BlockState> blocks = new ArrayList<>();
        List<String> biomes = new ArrayList<>();
        for (int y = heights.getMinY(); y <= heights.getMaxY(); y++) {
            for (int column = 0; column < 256; column++) {
                int x = column & 15;
                int z = column >> 4;
                blocks.add(built.getSection(built.getSectionIndex(y)).getBlockState(x, y & 15, z));
                biomes.add(key(built.getBiome((chunkX << 4) + x, y, (chunkZ << 4) + z)));
            }
        }
        return new Chunk(blocks, biomes);
    }

    record Chunk(List<BlockState> blocks, List<String> biomes) {
    }

    static String key(Holder<Biome> biome) {
        return biome.unwrapKey().orElseThrow().identifier().toString();
    }

    Holder<Biome> gameBiome(String key) {
        return registries().lookupOrThrow(Registries.BIOME).getOrThrow(ResourceKey.create(Registries.BIOME, Identifier.parse(key)));
    }

    @Override
    public List<NativeLandDimension> dimensions() {
        return dimensions.keySet().stream().map(id -> new NativeLandDimension(id, id)).toList();
    }

    @Override
    public List<NativeLandDimension> dimensions(String id) {
        return dimensions().stream().filter(dimension -> dimension.id().equals(id)).toList();
    }

    @Override
    public String datapack(String registry, String key) {
        return "";
    }

    @Override
    public Object datapacks() {
        return loaded;
    }

    @Override
    public LandFormat format() {
        return new NativeLandGame().format();
    }

    @Override
    public LandTerrain terrain(NativeLandDimension dimension) {
        LevelStem stem = dimensions.get(dimension.id());
        LandTerrain terrain = encoder.terrain(stem.type(), stem.generator(), object -> object);
        String placement = placements.get(dimension.id());
        return placement == null ? terrain : new LandTerrain(terrain.json(), placement, terrain.settings(), terrain.biomes(), terrain.losses());
    }

    @Override
    public Set<String> keys(String registry) {
        return encoder.keys(registry);
    }

    @Override
    public LandPart element(String registry, String key) {
        return encoder.element(registry, key);
    }

    @Override
    public List<String> tag(String registry, String tag) {
        return encoder.tag(registry, tag);
    }

    @Override
    public NativeLand game() {
        return this;
    }

    @Override
    public boolean madeByIris(NativeLandDimension dimension) {
        return false;
    }

    @Override
    public void close() throws IOException {
        loaded.close();
    }
}
