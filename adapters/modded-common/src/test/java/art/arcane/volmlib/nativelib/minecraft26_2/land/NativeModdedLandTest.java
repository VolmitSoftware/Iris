package art.arcane.volmlib.nativelib.minecraft26_2.land;

import art.arcane.volmlib.nativelib.minecraft26_2.modded.NativeModdedLand;
import art.arcane.volmlib.nativelib.minecraft26_2.modded.NativeModdedLoader;
import art.arcane.volmlib.nativelib.minecraft26_2.modded.NativeModdedServer;
import art.arcane.volmlib.nativelib.terrain.land.NativeLandDimension;
import art.arcane.volmlib.nativelib.terrain.land.LandPart;
import art.arcane.volmlib.nativelib.terrain.land.LandTerrain;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerChunkCache;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.dimension.LevelStem;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import org.junit.BeforeClass;
import org.junit.Test;

import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

public class NativeModdedLandTest {
    private static GameRegistries game;
    private final MinecraftServer server = mock(MinecraftServer.class);

    @BeforeClass
    public static void load() {
        game = GameRegistries.load();
    }

    @Test
    public void terrain_isTheOneOfTheLevel() {
        ServerLevel nether = level(LevelStem.NETHER, Level.NETHER);
        NativeModdedLand land = land(List.of(level(LevelStem.OVERWORLD, Level.OVERWORLD), nether));
        List<NativeLandDimension> dimensions = land.dimensions();
        assertEquals(List.of("minecraft:overworld", "minecraft:the_nether", "minecraft:overworld", "minecraft:the_nether",
                "minecraft:the_end"), dimensions.stream().map(NativeLandDimension::id).toList());
        assertSame(nether, dimensions.get(1).source());
        LandTerrain terrain = land.terrain(dimensions.get(1));
        assertEquals(List.of(), terrain.losses());
        assertTrue(terrain.json(), terrain.json().contains("minecraft:the_nether"));
        assertEquals(5, terrain.biomes().size());
        LandPart settings = land.element("worldgen/noise_settings", "minecraft:nether");
        assertNotNull(settings.json());
    }

    @Test
    public void dimensions_sameLevel_isTheSameKey_andAReloadIsSeen() {
        NativeModdedLand land = land(List.of(level(LevelStem.OVERWORLD, Level.OVERWORLD)));
        assertEquals(land.dimensions(), land.dimensions());
        assertEquals(land.dimensions().hashCode(), land.dimensions().hashCode());
        ResourceManager before = mock(ResourceManager.class);
        when(server.getResourceManager()).thenReturn(before);
        assertSame(before, land.datapacks());
        when(server.getResourceManager()).thenReturn(mock(ResourceManager.class));
        assertNotSame(before, land.datapacks());
    }

    private NativeModdedLand land(List<ServerLevel> levels) {
        RegistryAccess.Frozen registries = LandStemsTest.started(game, game.access().lookupOrThrow(Registries.WORLD_PRESET)
                .getOrThrow(WorldPresets.NORMAL).value().createWorldDimensions(), List.of(), null);
        when(server.registryAccess()).thenReturn(registries);
        when(server.getAllLevels()).thenReturn(levels);
        return new NativeModdedLand(NativeModdedServer.fromHandle(server), mock(NativeModdedLoader.class));
    }

    private static ServerLevel level(ResourceKey<LevelStem> dimension, ResourceKey<Level> key) {
        LevelStem stem = game.access().lookupOrThrow(Registries.WORLD_PRESET).getOrThrow(WorldPresets.NORMAL).value()
                .createWorldDimensions().dimensions().get(dimension);
        ServerChunkCache chunks = mock(ServerChunkCache.class);
        when(chunks.getGenerator()).thenReturn(stem.generator());
        ServerLevel level = mock(ServerLevel.class);
        when(level.dimension()).thenReturn(key);
        when(level.dimensionTypeRegistration()).thenReturn(stem.type());
        when(level.getChunkSource()).thenReturn(chunks);
        return level;
    }
}
