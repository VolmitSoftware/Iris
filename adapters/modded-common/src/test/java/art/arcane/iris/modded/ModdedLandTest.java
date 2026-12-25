package art.arcane.iris.modded;

import art.arcane.iris.pack.catalog.CatalogBiome;
import art.arcane.iris.pack.catalog.WorldgenCatalog;
import art.arcane.iris.spi.PlatformLand.LiveBiome;
import art.arcane.volmlib.nativelib.minecraft26_2.modded.ModdedPlatformWorld;
import art.arcane.volmlib.nativelib.minecraft26_2.modded.NativeGeneratorHandle;
import art.arcane.volmlib.nativelib.terrain.land.NativeLandDimension;
import art.arcane.volmlib.nativelib.terrain.land.NativeLand;
import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import net.minecraft.server.level.ServerChunkCache;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.dimension.LevelStem;
import org.junit.BeforeClass;
import org.junit.Test;
import org.mockito.Mockito;

import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

public class ModdedLandTest {
    private final NativeLand game = Mockito.mock(NativeLand.class);

    @BeforeClass
    public static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @Test
    public void biome_hasTheFeaturesOfTheCatalog() {
        List<List<String>> features = List.of(List.of(), List.of("mod:ore"));
        WorldgenCatalog catalog = new WorldgenCatalog(WorldgenCatalog.FORMAT, "26.4.1", "fabric", 0L, "", List.of(),
                List.of(new CatalogBiome("mod:glade", 0.3F, 0.4F, false, List.of(), features, List.of(), null)),
                List.of(), List.of(), List.of(), List.of(), Map.of());
        ModdedLand land = new ModdedLand(game, CompletableFuture.completedFuture(catalog));
        assertEquals(new LiveBiome(0.3F, false, features), land.biome("mod:glade"));
        assertNull(land.biome("mod:other"));
    }

    @Test
    public void madeByIris_onlyTheLevelsOfIris() {
        ModdedLand land = new ModdedLand(game, new CompletableFuture<>());
        IrisModdedChunkGenerator owner = Mockito.mock(IrisModdedChunkGenerator.class);
        ChunkGenerator iris = Mockito.mock(ChunkGenerator.class, Mockito.withSettings().extraInterfaces(NativeGeneratorHandle.class));
        Mockito.when(((NativeGeneratorHandle) iris).owner()).thenReturn(owner);
        assertTrue(land.madeByIris(level(iris)));
        assertFalse(land.madeByIris(level(Mockito.mock(ChunkGenerator.class))));
        assertTrue(land.madeByIris(unloaded(iris)));
        assertFalse(land.madeByIris(unloaded(Mockito.mock(ChunkGenerator.class))));
    }

    private static NativeLandDimension unloaded(ChunkGenerator generator) {
        return new NativeLandDimension("mod:land", new LevelStem(null, generator));
    }

    private static NativeLandDimension level(ChunkGenerator generator) {
        ServerChunkCache chunks = Mockito.mock(ServerChunkCache.class);
        Mockito.when(chunks.getGenerator()).thenReturn(generator);
        ServerLevel level = Mockito.mock(ServerLevel.class);
        Mockito.when(level.getChunkSource()).thenReturn(chunks);
        return new NativeLandDimension("mod:land", new ModdedPlatformWorld(level));
    }

    @Test
    public void biome_catalogThatFailed_isNotHidden() {
        ModdedLand land = new ModdedLand(game, CompletableFuture.failedFuture(new IllegalStateException("broken mod")));
        assertThrows(CompletionException.class, () -> land.biome("mod:glade"));
    }
}
