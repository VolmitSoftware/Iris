package art.arcane.iris.platform.bukkit;

import art.arcane.iris.platform.generation.PlatformChunkGenerator;
import art.arcane.iris.spi.PlatformLand;
import art.arcane.volmlib.nativelib.NativeAdapters;
import art.arcane.volmlib.nativelib.terrain.land.NativeLand;
import art.arcane.volmlib.nativelib.terrain.land.NativeLandDimension;
import org.bukkit.World;
import org.bukkit.generator.ChunkGenerator;
import org.junit.Test;
import org.mockito.MockedStatic;
import org.mockito.Mockito;

import java.util.Optional;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class BukkitLandTest {
    private final PlatformLand land = land();

    private static PlatformLand land() {
        try (MockedStatic<NativeAdapters> adapters = Mockito.mockStatic(NativeAdapters.class)) {
            adapters.when(() -> NativeAdapters.find(NativeLand.class)).thenReturn(Optional.of(Mockito.mock(NativeLand.class)));
            return new BukkitPlatform().land().orElseThrow();
        }
    }

    private static World world(ChunkGenerator generator) {
        World world = Mockito.mock(World.class);
        Mockito.when(world.getGenerator()).thenReturn(generator);
        return world;
    }

    @Test
    public void madeByIris_isEveryWorldOfIris() {
        ChunkGenerator iris = Mockito.mock(ChunkGenerator.class, Mockito.withSettings().extraInterfaces(PlatformChunkGenerator.class));
        assertTrue(land.madeByIris(new NativeLandDimension("minecraft:overworld", world(iris))));
        assertFalse(land.madeByIris(new NativeLandDimension("minecraft:overworld", world(null))));
        assertFalse(land.madeByIris(new NativeLandDimension("minecraft:moon", world(Mockito.mock(ChunkGenerator.class)))));
    }

    @Test
    public void madeByIris_dimensionOfTheRegistry_isOnlyTheEmptyOneOfAnIrisWorld() {
        assertTrue(land.madeByIris(new NativeLandDimension("iris:survival", "registry entry")));
        assertFalse(land.madeByIris(new NativeLandDimension("minecraft:overworld", "registry entry")));
        assertFalse(land.madeByIris(new NativeLandDimension("irisland:moon", "registry entry")));
    }
}
