package art.arcane.volmlib.nativelib.minecraft26_2.modded;

import com.mojang.serialization.Lifecycle;
import net.minecraft.core.Holder;
import net.minecraft.core.MappedRegistry;
import net.minecraft.core.RegistrationInfo;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ChunkMap;
import net.minecraft.server.level.ServerChunkCache;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ThreadedLevelLightEngine;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.StructureManager;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeGenerationSettings;
import net.minecraft.world.level.biome.BiomeSpecialEffects;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.biome.MobSpawnSettings;
import net.minecraft.world.level.chunk.ImposterProtoChunk;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.PalettedContainerFactory;
import net.minecraft.world.level.chunk.UpgradeData;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.structure.StructureCheck;
import net.minecraft.world.ticks.LevelChunkTicks;

import java.lang.reflect.Field;
import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.Mockito.RETURNS_DEEP_STUBS;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.when;

/** A level of one section, blocks 0 to 15. */
final class RegenerationFixture {
    final ServerLevel level = mock(ServerLevel.class, RETURNS_DEEP_STUBS);
    final ServerChunkCache chunks = mock(ServerChunkCache.class);
    final ThreadedLevelLightEngine lights = mock(ThreadedLevelLightEngine.class);
    final Holder<Biome> desert;

    RegenerationFixture() throws ReflectiveOperationException {
        MappedRegistry<Biome> biomes = new MappedRegistry<>(Registries.BIOME, Lifecycle.stable());
        biomes.register(Biomes.PLAINS, biome(), RegistrationInfo.BUILT_IN);
        desert = biomes.register(Biomes.DESERT, biome(), RegistrationInfo.BUILT_IN);
        RegistryAccess registries = new RegistryAccess.ImmutableRegistryAccess(List.of(biomes.freeze()));
        when(level.registryAccess()).thenReturn(registries);
        PalettedContainerFactory containers = PalettedContainerFactory.create(registries);
        when(level.palettedContainerFactory()).thenReturn(containers);
        when(level.getHeight()).thenReturn(16);
        when(level.getMaxY()).thenReturn(15);
        when(level.getSectionsCount()).thenReturn(1);
        when(level.getChunkSource()).thenReturn(chunks);
        MinecraftServer server = mock(MinecraftServer.class);
        doAnswer(call -> {
            call.<Runnable>getArgument(0).run();
            return null;
        }).when(server).execute(any());
        when(level.getServer()).thenReturn(server);
        when(level.structureManager()).thenReturn(
                new StructureManager(level, mock(WorldOptions.class), mock(StructureCheck.class)));
        when(chunks.randomState()).thenReturn(mock(RandomState.class, RETURNS_DEEP_STUBS));
        when(chunks.getLightEngine()).thenReturn(lights);
        ChunkMap tracking = mock(ChunkMap.class);
        when(tracking.getPlayers(any(), anyBoolean())).thenReturn(List.of());
        Field chunkMap = ServerChunkCache.class.getDeclaredField("chunkMap");
        chunkMap.setAccessible(true);
        chunkMap.set(chunks, tracking);
    }

    LevelChunk load(int chunkX, int chunkZ) {
        LevelChunk chunk = spy(new LevelChunk(level, new ChunkPos(chunkX, chunkZ), UpgradeData.EMPTY,
                new LevelChunkTicks<>(), new LevelChunkTicks<>(), 0L, null, null, null));
        chunk.setLoaded(true);
        when(chunks.getChunkNow(chunkX, chunkZ)).thenReturn(chunk);
        ImposterProtoChunk finished = mock(ImposterProtoChunk.class);
        when(finished.getWrapped()).thenReturn(chunk);
        when(chunks.getChunkForLighting(chunkX, chunkZ)).thenReturn(finished);
        when(level.getChunk(chunkX, chunkZ)).thenReturn(chunk);
        return chunk;
    }

    private static Biome biome() {
        return new Biome.BiomeBuilder().temperature(0.5F).downfall(0.5F)
                .specialEffects(mock(BiomeSpecialEffects.class))
                .mobSpawnSettings(MobSpawnSettings.EMPTY)
                .generationSettings(BiomeGenerationSettings.EMPTY)
                .build();
    }
}
