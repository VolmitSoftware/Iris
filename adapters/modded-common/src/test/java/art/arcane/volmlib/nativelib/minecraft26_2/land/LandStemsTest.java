package art.arcane.volmlib.nativelib.minecraft26_2.land;

import art.arcane.iris.generation.datapack.biome.LandBiome;
import art.arcane.iris.generation.datapack.terrain.LandDimension;
import art.arcane.iris.platform.land.ServerLands;
import art.arcane.iris.spi.PlatformLand;
import art.arcane.iris.studio.land.LandDimensions;
import art.arcane.volmlib.nativelib.minecraft26_2.modded.NativeGeneratorHandle;
import art.arcane.volmlib.nativelib.minecraft26_2.modded.NativeGeneratorOwner;
import art.arcane.volmlib.nativelib.minecraft26_2.modded.NativeModdedLand;
import art.arcane.volmlib.nativelib.minecraft26_2.modded.NativeModdedLoader;
import art.arcane.volmlib.nativelib.minecraft26_2.modded.NativeModdedServer;
import art.arcane.volmlib.nativelib.terrain.land.LandLoss;
import art.arcane.volmlib.nativelib.terrain.land.LandTerrain;
import art.arcane.volmlib.nativelib.terrain.land.NativeLand;
import art.arcane.volmlib.nativelib.terrain.land.NativeLandDimension;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.datafixers.util.Pair;
import com.mojang.serialization.JsonOps;
import com.mojang.serialization.Lifecycle;
import net.minecraft.core.MappedRegistry;
import net.minecraft.core.Registry;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.RegistryOps;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerChunkCache;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.packs.PackLocationInfo;
import net.minecraft.server.packs.PackResources;
import net.minecraft.server.packs.PackType;
import net.minecraft.server.packs.PathPackResources;
import net.minecraft.server.packs.repository.PackSource;
import net.minecraft.server.packs.resources.MultiPackResourceManager;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.biome.Climate;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.dimension.LevelStem;
import net.minecraft.world.level.levelgen.NoiseGeneratorSettings;
import net.minecraft.world.level.levelgen.WorldDimensions;
import net.minecraft.world.level.levelgen.WorldGenSettings;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPreset;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import org.junit.After;
import org.junit.BeforeClass;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import terrablender.api.MaterialRuleManager;
import terrablender.api.Region;
import terrablender.api.Regions;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.UnaryOperator;
import java.util.stream.Stream;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.withSettings;

/** A server without a loaded world of the game: every level is from Iris. */
public class LandStemsTest {
    private static final String DESERT = "{\"type\":\"minecraft:overworld\",\"generator\":{\"type\":\"minecraft:noise\","
            + "\"settings\":\"minecraft:amplified\",\"biome_source\":{\"type\":\"minecraft:fixed\",\"biome\":\"minecraft:desert\"}}}";
    private static GameRegistries game;
    @Rule
    public final TemporaryFolder folder = new TemporaryFolder();
    private final MinecraftServer server = mock(MinecraftServer.class);
    private final List<PackResources> packs = new ArrayList<>();
    private final LevelStem iris = new LevelStem(preset(WorldPresets.NORMAL).get(LevelStem.OVERWORLD).type(), irisGenerator());
    private WorldDimensions saved = new WorldDimensions(preset(WorldPresets.NORMAL));

    @BeforeClass
    public static void load() {
        game = GameRegistries.load();
    }

    @After
    public void forgetMods() {
        Regions.registered = List.of();
        MaterialRuleManager.mods = UnaryOperator.identity();
    }

    private static Map<ResourceKey<LevelStem>, LevelStem> preset(ResourceKey<WorldPreset> key) {
        return game.access().lookupOrThrow(Registries.WORLD_PRESET).getOrThrow(key).value().createWorldDimensions().dimensions();
    }

    private static ChunkGenerator irisGenerator() {
        ChunkGenerator generator = mock(ChunkGenerator.class, withSettings().extraInterfaces(NativeGeneratorHandle.class));
        when(((NativeGeneratorHandle) generator).owner()).thenReturn(mock(NativeGeneratorOwner.class));
        return generator;
    }

    private void pack(String name, String overworld) throws IOException {
        Path file = folder.getRoot().toPath().resolve(name + "/data/minecraft/dimension/overworld.json");
        Files.createDirectories(file.getParent());
        Files.writeString(file, overworld);
        packs.add(new PathPackResources(new PackLocationInfo(name, Component.literal(name), PackSource.DEFAULT, Optional.empty()),
                folder.getRoot().toPath().resolve(name)));
    }

    /** The registries of a started server, which has the dimensions of its world and over them those of its datapacks. */
    static RegistryAccess.Frozen started(GameRegistries game, WorldDimensions world, List<ResourceKey<LevelStem>> replaced, LevelStem by) {
        MappedRegistry<LevelStem> files = new MappedRegistry<>(Registries.LEVEL_STEM, Lifecycle.stable());
        replaced.forEach(key -> Registry.register(files, key, by));
        return new RegistryAccess.ImmutableRegistryAccess(Stream.concat(game.access().registries(),
                world.bake(files.freeze()).dimensionsRegistryAccess().registries())).freeze();
    }

    /** Every level is from Iris, and so is what the datapacks hold for the {@code replaced} dimensions. */
    private NativeModdedLand land(List<ResourceKey<LevelStem>> replaced, ServerLevel... levels) {
        RegistryAccess.Frozen registries = started(game, saved, replaced, iris);
        when(server.registryAccess()).thenReturn(registries);
        when(server.getAllLevels()).thenReturn(List.of(levels));
        for (ServerLevel level : levels) {
            ResourceKey<Level> key = level.dimension();
            when(server.getLevel(key)).thenReturn(level);
        }
        when(server.getResourceManager()).thenReturn(new MultiPackResourceManager(PackType.SERVER_DATA, packs));
        when(server.getWorldGenSettings()).thenReturn(new WorldGenSettings(WorldOptions.testWorldWithRandomSeed(), saved));
        return new NativeModdedLand(NativeModdedServer.fromHandle(server), mock(NativeModdedLoader.class));
    }

    private ServerLevel irisLevel(ResourceKey<Level> key) {
        ServerChunkCache chunks = mock(ServerChunkCache.class);
        when(chunks.getGenerator()).thenReturn(iris.generator());
        ServerLevel level = mock(ServerLevel.class);
        when(level.dimension()).thenReturn(key);
        when(level.getChunkSource()).thenReturn(chunks);
        return level;
    }

    private static PlatformLand platform(NativeModdedLand land) {
        return new PlatformLand() {
            @Override
            public NativeLand game() {
                return land;
            }

            @Override
            public boolean madeByIris(NativeLandDimension candidate) {
                return NativeModdedLand.generator(candidate, NativeGeneratorOwner.class) != null;
            }
        };
    }

    private static Map<String, LandTerrain> shown(NativeModdedLand land) {
        Map<String, LandTerrain> shown = new LinkedHashMap<>();
        for (NativeLandDimension dimension : new LandDimensions(platform(land)).all()) {
            shown.put(dimension.id(), land.terrain(dimension));
        }
        return shown;
    }

    private static JsonObject generator(LandTerrain terrain) {
        return JsonParser.parseString(terrain.json()).getAsJsonObject().getAsJsonObject("generator");
    }

    @Test
    public void onlyIrisWorlds_theRegistryStillHasTheOthers() {
        Map<String, LandTerrain> shown = shown(land(List.of(LevelStem.OVERWORLD), irisLevel(Level.OVERWORLD),
                irisLevel(ResourceKey.create(Registries.DIMENSION, Identifier.parse("irisworldgen:islands")))));
        assertEquals(List.of("minecraft:overworld", "minecraft:the_nether", "minecraft:the_end"), List.copyOf(shown.keySet()));
        LandTerrain overworld = shown.get("minecraft:overworld");
        assertEquals("minecraft:overworld", generator(overworld).get("settings").getAsString());
        assertTrue(overworld.biomes().size() > 50);
        assertEquals(5, shown.get("minecraft:the_nether").biomes().size());
        shown.values().forEach(terrain -> {
            assertEquals(List.of(), terrain.losses());
            assertNull(terrain.placement());
            assertNull(terrain.settings());
        });
    }

    @Test
    public void replacedOverworld_isTheFileBelowTheOneOfIris() throws IOException {
        pack("terralith", DESERT);
        pack("broken", "{\"type\":\"minecraft:overworld\"}");
        LandTerrain overworld = shown(land(List.of(LevelStem.OVERWORLD), irisLevel(Level.OVERWORLD))).get("minecraft:overworld");
        assertEquals(List.of("minecraft:desert"), overworld.biomes());
        assertEquals("minecraft:amplified", generator(overworld).get("settings").getAsString());
        assertEquals(1, overworld.losses().size());
        assertTrue(overworld.losses().get(0).reason(), overworld.losses().get(0).reason().startsWith("The dimension file of broken cannot be read: "));
    }

    @Test
    public void replacedOverworld_isLandThatAnIrisWorldCanRead() throws IOException {
        pack("terralith", DESERT);
        NativeModdedLand land = land(List.of(LevelStem.OVERWORLD), irisLevel(Level.OVERWORLD));
        assertEquals("terralith", land.datapack("dimension", "minecraft:overworld"));
        assertEquals("", land.datapack("dimension", "minecraft:the_end"));
        ServerLands lands = new ServerLands(platform(land), folder.getRoot().toPath().resolve("world"));
        assertEquals(List.of("minecraft:desert"), biomes(lands, "minecraft:overworld"));
        assertEquals(5, biomes(lands, "minecraft:the_nether").size());
    }

    private static List<String> biomes(ServerLands lands, String dimension) {
        return LandDimension.load(lands.files(dimension), dimension, LandDimension.NORMAL, 1L).biomes().stream().map(LandBiome::id).toList();
    }

    @Test
    public void replacedOverworld_withoutAFile_isWhatTheWorldRemembers() {
        saved = new WorldDimensions(preset(WorldPresets.AMPLIFIED));
        LandTerrain overworld = shown(land(List.of(LevelStem.OVERWORLD))).get("minecraft:overworld");
        assertEquals("minecraft:amplified", generator(overworld).get("settings").getAsString());
        assertEquals(List.of(), overworld.losses());
    }

    @Test
    public void overworldThatWasAlwaysFromIris_isTheDefaultWorldTypeAndSaysSo() {
        Map<ResourceKey<LevelStem>, LevelStem> created = new LinkedHashMap<>(preset(WorldPresets.NORMAL));
        created.put(LevelStem.OVERWORLD, iris);
        saved = new WorldDimensions(created);
        LandTerrain overworld = shown(land(List.of(), irisLevel(Level.OVERWORLD))).get("minecraft:overworld");
        assertEquals("minecraft:overworld", generator(overworld).get("settings").getAsString());
        assertEquals(List.of("dimension"), overworld.losses().stream().map(LandLoss::part).toList());
    }

    @Test
    public void dimensionThatOnlyIrisHas_isNotShown() {
        ResourceKey<LevelStem> own = ResourceKey.create(Registries.LEVEL_STEM, Identifier.parse("pack:islands"));
        assertEquals(List.of("minecraft:overworld", "minecraft:the_nether", "minecraft:the_end"),
                List.copyOf(shown(land(List.of(own))).keySet()));
    }

    @Test
    public void replacedOverworld_hasTheBiomesAndRulesThatTerraBlenderGaveTheOthers() {
        Climate.ParameterPoint point = Climate.parameters(0.5F, 0.0F, 0.0F, 0.0F, 0.0F, 0.0F, 0.0F);
        Regions.registered = List.of(new Region("minecraft:overworld", 10, List.of()),
                new Region("mod:land", 7, List.of(Pair.of(point, Biomes.CHERRY_GROVE))),
                new Region("mod:empty", 2, List.of()));
        NativeModdedLand land = land(List.of(LevelStem.OVERWORLD), irisLevel(Level.OVERWORLD));
        LandGame version = new NativeLandGame();
        JsonObject nether = JsonParser.parseString(land.element("worldgen/noise_settings", "minecraft:nether").json()).getAsJsonObject();
        JsonElement netherRule = nether.get(version.ruleField());
        if (netherRule.isJsonPrimitive()) {
            netherRule = JsonParser.parseString(land.element("worldgen/material_rule", netherRule.getAsString()).json());
            nether.add(version.ruleField(), netherRule);
        }
        Object modRule = version.rule(NoiseGeneratorSettings.DIRECT_CODEC.parse(RegistryOps.create(JsonOps.INSTANCE, game.access()), nether)
                .getOrThrow());
        MaterialRuleManager.mods = fallback -> modRule;
        LandTerrain overworld = shown(land).get("minecraft:overworld");
        assertEquals(List.of(), overworld.losses());
        JsonObject regions = JsonParser.parseString(overworld.placement()).getAsJsonObject().getAsJsonObject("regions");
        assertEquals(3, regions.get("size").getAsInt());
        assertEquals(2, regions.getAsJsonArray("list").size());
        assertNull(regions.getAsJsonArray("list").get(0).getAsJsonObject().get("biomes"));
        assertEquals("minecraft:cherry_grove", regions.getAsJsonArray("list").get(1).getAsJsonObject().getAsJsonArray("biomes").get(0)
                .getAsJsonObject().get("biome").getAsString());

        assertEquals("minecraft:overworld", generator(overworld).get("settings").getAsString());
        assertEquals(List.of(), overworld.settings().losses());
        JsonObject expected = JsonParser.parseString(land.element("worldgen/noise_settings", "minecraft:overworld").json()).getAsJsonObject();
        expected.add(version.ruleField(), netherRule);
        assertEquals(expected, JsonParser.parseString(overworld.settings().json()));

        LandTerrain registered = shown(land(List.of())).get("minecraft:overworld");
        assertNull("TerraBlender has set this one up itself", registered.placement());
        assertNull(registered.settings());
    }
}
