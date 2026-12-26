package art.arcane.iris.probe;

import art.arcane.iris.generation.datapack.biome.LandBiome;
import art.arcane.iris.generation.datapack.pack.DataFiles;
import art.arcane.iris.generation.datapack.terrain.LandDimension;
import art.arcane.iris.platform.bukkit.BukkitPlatform;
import art.arcane.iris.platform.generation.PlatformChunkGenerator;
import art.arcane.iris.platform.land.ServerLands;
import art.arcane.iris.spi.PlatformLand;
import art.arcane.iris.studio.land.LandCapture;
import art.arcane.iris.studio.land.LandDimensions;
import art.arcane.volmlib.nativelib.NativeAdapters;
import art.arcane.volmlib.nativelib.terrain.land.NativeLand;
import art.arcane.volmlib.nativelib.terrain.land.NativeLandDimension;
import art.arcane.volmlib.nativelib.v26_4_R1.terrain.NativeLandImpl;
import com.google.gson.JsonParser;
import com.mojang.serialization.Lifecycle;
import net.minecraft.core.MappedRegistry;
import net.minecraft.core.Registry;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.dimension.LevelStem;
import net.minecraft.world.level.levelgen.WorldDimensions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import org.bukkit.craftbukkit.CraftWorld;
import org.bukkit.generator.ChunkGenerator;
import org.junit.ClassRule;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.mockito.MockedStatic;
import org.mockito.Mockito;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.SortedMap;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;

/** A server whose worlds are all from Iris, with the main world among them. */
public final class LandServer264Test {
    @ClassRule
    public static final PaperRegistryIsolation registryIsolation = new PaperRegistryIsolation();

    @Rule
    public final TemporaryFolder world = new TemporaryFolder();

    private static final String OVERWORLD = HeadlessLand.VANILLA.get(0);
    /** What Iris puts into the registry for each of its worlds. */
    private static final String IRIS = "{\"type\":\"minecraft:overworld\",\"generator\":{\"type\":\"minecraft:flat\",\"settings\":"
            + "{\"biome\":\"minecraft:the_void\",\"layers\":[{\"block\":\"minecraft:air\",\"height\":1}],\"structure_overrides\":[]}}}";

    private static ServerLevel level(String id, ChunkGenerator generator) {
        CraftWorld world = Mockito.mock(CraftWorld.class);
        Mockito.when(world.getGenerator()).thenReturn(generator);
        ServerLevel level = Mockito.mock(ServerLevel.class);
        Mockito.when(level.dimension()).thenReturn(ResourceKey.create(Registries.DIMENSION, Identifier.parse(id)));
        Mockito.when(level.getWorld()).thenReturn(world);
        return level;
    }

    private static RegistryAccess.Frozen started(RegistryAccess files) {
        MappedRegistry<LevelStem> stems = new MappedRegistry<>(Registries.LEVEL_STEM, Lifecycle.stable());
        files.lookupOrThrow(Registries.LEVEL_STEM).listElements().forEach(stem -> Registry.register(stems, stem.key(), stem.value()));
        WorldDimensions world = files.lookupOrThrow(Registries.WORLD_PRESET).getOrThrow(WorldPresets.NORMAL).value().createWorldDimensions();
        return new RegistryAccess.ImmutableRegistryAccess(Stream.concat(
                files.registries().filter(entry -> !entry.key().equals(Registries.LEVEL_STEM)),
                world.bake(stems.freeze()).dimensionsRegistryAccess().registries())).freeze();
    }

    private static Set<String> read(DataFiles files, String dimension) {
        return LandDimension.load(files, dimension, LandDimension.NORMAL, 1L).biomes().stream().map(LandBiome::id)
                .collect(Collectors.toCollection(TreeSet::new));
    }

    @Test
    public void capture_onlyIrisWorlds_hasTheDimensionsOfTheRegistry() throws Exception {
        ChunkGenerator iris = Mockito.mock(ChunkGenerator.class, Mockito.withSettings().extraInterfaces(PlatformChunkGenerator.class));
        try (HeadlessLand vanilla = HeadlessLand.vanilla();
             HeadlessLand game = HeadlessLand.datapack(new TreeMap<>(Map.of("data/iris/dimension/survival.json", JsonParser.parseString(IRIS))));
             MockedStatic<MinecraftServer> servers = Mockito.mockStatic(MinecraftServer.class);
             MockedStatic<NativeAdapters> adapters = Mockito.mockStatic(NativeAdapters.class)) {
            MinecraftServer server = Mockito.mock(MinecraftServer.class);
            servers.when(MinecraftServer::getServer).thenReturn(server);
            RegistryAccess.Frozen registries = started(game.registries());
            Mockito.when(server.registryAccess()).thenReturn(registries);
            List<ServerLevel> levels = List.of(level(OVERWORLD, iris), level("iris:survival", iris));
            Mockito.when(server.getAllLevels()).thenReturn(levels);
            Mockito.when(server.getLevel(Level.OVERWORLD)).thenReturn(levels.get(0));
            ResourceManager datapacks = Mockito.mock(ResourceManager.class);
            Mockito.when(server.getResourceManager()).thenReturn(datapacks);
            Optional<NativeLand> natives = Optional.of(new NativeLandImpl());
            adapters.when(() -> NativeAdapters.find(NativeLand.class)).thenReturn(natives);
            PlatformLand land = new BukkitPlatform().land().orElseThrow();
            SortedMap<String, NativeLandDimension> shown = new TreeMap<>();
            new LandDimensions(land).all().forEach(dimension -> shown.put(dimension.id(), dimension));
            assertEquals(new TreeSet<>(HeadlessLand.VANILLA), shown.keySet());
            assertSame(registries.lookupOrThrow(Registries.LEVEL_STEM).getValueOrThrow(LevelStem.OVERWORLD),
                    shown.get(OVERWORLD).source());
            for (String dimension : HeadlessLand.VANILLA) {
                LandCapture capture = LandCapture.of(land, shown.get(dimension));
                assertEquals(List.of(), capture.missing());
                assertEquals(vanilla.capture(dimension).files(), capture.files());
                for (int start = 0; start < 2; start++) {
                    assertEquals(capture.biomes(), read(new ServerLands(land, world.getRoot().toPath()).files(dimension), dimension));
                }
            }
        }
    }
}
