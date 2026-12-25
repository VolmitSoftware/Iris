package art.arcane.volmlib.nativelib.minecraft26_2.land;

import art.arcane.iris.spi.PlatformLand;
import art.arcane.iris.studio.land.LandCapture;
import art.arcane.volmlib.nativelib.minecraft26_2.modded.NativeModdedLand;
import art.arcane.volmlib.nativelib.minecraft26_2.modded.NativeModdedLoader;
import art.arcane.volmlib.nativelib.minecraft26_2.modded.NativeModdedServer;
import art.arcane.volmlib.nativelib.terrain.land.NativeLandDimension;
import art.arcane.volmlib.nativelib.terrain.land.NativeLand;
import com.google.gson.JsonElement;
import com.google.gson.JsonParser;
import com.mojang.serialization.JsonOps;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.RegistryOps;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerChunkCache;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.packs.PackLocationInfo;
import net.minecraft.server.packs.PathPackResources;
import net.minecraft.server.packs.repository.PackSource;
import net.minecraft.world.level.dimension.LevelStem;
import net.minecraft.world.level.levelgen.WorldDimensions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.SortedMap;
import java.util.TreeMap;

import static org.junit.Assert.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** Vanilla's land, captured, loaded as a datapack into a game without land of its own, and captured again. */
public class LandReloadTest {
    /** Hides the game's own files, so that nothing the capture forgot can come from there. The void is for flat worlds. */
    private static final String NO_LAND = "{\"block\":[{\"namespace\":\"minecraft\",\"path\":"
            + "\"^(tags/worldgen/(?!biome/)|worldgen/(?!biome/the_void|.*/void_start_platform)).*\"}]}";
    @Rule
    public final TemporaryFolder folder = new TemporaryFolder();

    @Test
    public void capture_isACompleteDatapack() throws IOException {
        GameRegistries vanilla = GameRegistries.load();
        Map<ResourceKey<LevelStem>, LevelStem> dimensions = vanilla.access().lookupOrThrow(Registries.WORLD_PRESET)
                .getOrThrow(WorldPresets.NORMAL).value().createWorldDimensions().dimensions();
        SortedMap<String, JsonElement> files = new TreeMap<>();
        dimensions.forEach((key, stem) -> files.putAll(capture(vanilla, key, stem)));

        SortedMap<String, JsonElement> pack = new TreeMap<>(files);
        JsonElement meta = pack.get("pack.mcmeta").deepCopy();
        meta.getAsJsonObject().add("filter", JsonParser.parseString(NO_LAND));
        pack.put("pack.mcmeta", meta);
        // Cats and villagers name structures, which are no part of the land.
        vanilla.access().lookupOrThrow(Registries.STRUCTURE).listTagIds().forEach(tag -> pack.put(
                "data/minecraft/tags/worldgen/structure/" + tag.location().getPath() + ".json", JsonParser.parseString("{\"values\":[]}")));
        Path directory = folder.getRoot().toPath();
        for (Map.Entry<String, JsonElement> file : pack.entrySet()) {
            Path path = directory.resolve(file.getKey());
            Files.createDirectories(path.getParent());
            Files.writeString(path, file.getValue().toString());
        }
        GameRegistries reloaded = GameRegistries.load(new PathPackResources(
                new PackLocationInfo("land", Component.literal("land"), PackSource.DEFAULT, Optional.empty()), directory));
        RegistryOps<JsonElement> reading = RegistryOps.create(JsonOps.INSTANCE, reloaded.reading());
        SortedMap<String, JsonElement> again = new TreeMap<>();
        for (ResourceKey<LevelStem> key : dimensions.keySet()) {
            JsonElement dimension = files.get("data/minecraft/dimension/" + key.identifier().getPath() + ".json");
            again.putAll(capture(reloaded, key, LevelStem.CODEC.parse(reading, dimension).getOrThrow()));
        }
        assertEquals(files.keySet(), again.keySet());
        files.forEach((path, json) -> assertEquals(path, json.toString(), again.get(path).toString()));
    }

    private static SortedMap<String, JsonElement> capture(GameRegistries game, ResourceKey<LevelStem> key, LevelStem stem) {
        ServerChunkCache chunks = mock(ServerChunkCache.class);
        when(chunks.getGenerator()).thenReturn(stem.generator());
        ServerLevel level = mock(ServerLevel.class);
        when(level.dimension()).thenReturn(ResourceKey.create(Registries.DIMENSION, key.identifier()));
        when(level.dimensionTypeRegistration()).thenReturn(stem.type());
        when(level.getChunkSource()).thenReturn(chunks);
        MinecraftServer server = mock(MinecraftServer.class);
        RegistryAccess.Frozen registries = LandStemsTest.started(game, new WorldDimensions(Map.of(LevelStem.OVERWORLD, stem)), List.of(), null);
        when(server.registryAccess()).thenReturn(registries);
        when(server.getAllLevels()).thenReturn(List.of(level));
        NativeLand land = new NativeModdedLand(NativeModdedServer.fromHandle(server), mock(NativeModdedLoader.class));
        LandCapture capture = LandCapture.of(new PlatformLand() {
            @Override
            public NativeLand game() {
                return land;
            }

            @Override
            public boolean madeByIris(NativeLandDimension dimension) {
                return false;
            }
        }, land.dimensions().getFirst());
        assertEquals(List.of(), capture.missing());
        return capture.files();
    }
}
