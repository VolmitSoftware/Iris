package art.arcane.iris.platform.generation;

import art.arcane.iris.generation.runtime.IrisEngine;
import art.arcane.iris.generation.runtime.IrisComplex;
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.generation.hydrology.engine.HydrologyRuntime;
import org.bukkit.Chunk;
import org.bukkit.World;
import art.arcane.iris.generation.terrain.IrisDimension;
import org.junit.Test;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.CALLS_REAL_METHODS;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;
import static org.mockito.ArgumentMatchers.anyInt;

public class BukkitChunkGeneratorInitializationModeTest {
    @Test
    public void studioDemandsItsActualEntry() throws Exception {
        BukkitChunkGenerator generator = mock(BukkitChunkGenerator.class, CALLS_REAL_METHODS);
        Field studio = BukkitChunkGenerator.class.getDeclaredField("studio");
        studio.setAccessible(true);
        studio.setBoolean(generator, true);
        Field loadLock = BukkitChunkGenerator.class.getDeclaredField("loadLock");
        loadLock.setAccessible(true);
        loadLock.set(generator, new BukkitChunkGenerator.GenerationStageGate(2, generator::isClosing));
        World world = mock(World.class);
        when(world.getMinHeight()).thenReturn(-64);
        when(world.getMaxHeight()).thenReturn(320);
        when(world.getChunkAtAsync(0, 0, false)).thenReturn(CompletableFuture.completedFuture(null));
        IrisEngine engine = mock(IrisEngine.class);
        generator.setEngine(engine);
        IrisDimension dimension = mock(IrisDimension.class);
        when(engine.getDimension()).thenReturn(dimension);
        IrisComplex complex = mock(IrisComplex.class);
        HydrologyRuntime hydrology = mock(HydrologyRuntime.class);
        when(hydrology.enabled()).thenReturn(true);
        when(engine.getComplex()).thenReturn(complex);
        when(complex.getHydrologyRuntime()).thenReturn(hydrology);
        Method prefetch = BukkitChunkGenerator.class.getDeclaredMethod(
                "prefetchSpawnHydrology", Engine.class, World.class);
        prefetch.setAccessible(true);

        ((CompletableFuture<?>) prefetch.invoke(generator, engine, world)).get(5L, TimeUnit.SECONDS);

        verify(engine).startEntryHydrology(0, 0);
        verify(hydrology).enabled();
        verifyNoMoreInteractions(hydrology);
        assertEquals(0.5D, generator.getInitialSpawnLocation(world).getX(), 0D);
        assertEquals(96D, generator.getInitialSpawnLocation(world).getY(), 0D);
        assertEquals(0.5D, generator.getInitialSpawnLocation(world).getZ(), 0D);

        IrisEngine generated = mock(IrisEngine.class);
        when(generated.getComplex()).thenReturn(complex);
        when(world.getChunkAtAsync(0, 0, false)).thenReturn(CompletableFuture.completedFuture(mock(Chunk.class)));
        ((CompletableFuture<?>) prefetch.invoke(generator, generated, world)).get(5L, TimeUnit.SECONDS);
        verify(generated, never()).startEntryHydrology(anyInt(), anyInt());
    }

    @Test
    public void aFreshWorldIsCreatedAndAStudioStaysAStudio() {
        assertEquals(IrisEngine.InitializationMode.RUNTIME, BukkitChunkGenerator.selectInitializationMode(false, false));
        assertEquals(IrisEngine.InitializationMode.WORLD_CREATION, BukkitChunkGenerator.selectInitializationMode(false, true));
        assertEquals(IrisEngine.InitializationMode.STUDIO, BukkitChunkGenerator.selectInitializationMode(true, false));
        assertEquals(IrisEngine.InitializationMode.STUDIO, BukkitChunkGenerator.selectInitializationMode(true, true));
        assertFalse(IrisEngine.InitializationMode.RUNTIME.studio());
        assertFalse(IrisEngine.InitializationMode.WORLD_CREATION.studio());
        assertTrue(IrisEngine.InitializationMode.STUDIO.studio());
    }

    @Test
    public void bootstrapAndInitializationFailureSkipNativeStructureGeneration() {
        assertFalse(BukkitChunkGenerator.shouldGenerateNativeStructures(true, false));
        assertFalse(BukkitChunkGenerator.shouldGenerateNativeStructures(false, true));
        assertTrue(BukkitChunkGenerator.shouldGenerateNativeStructures(false, false));
    }

    @Test
    public void onlyAnOpenStudioRunsThePackHotloader() {
        assertFalse(BukkitChunkGenerator.shouldRunStudioHotload(false, false));
        assertFalse(BukkitChunkGenerator.shouldRunStudioHotload(true, true));
        assertTrue(BukkitChunkGenerator.shouldRunStudioHotload(true, false));
    }

    @Test
    public void transientStudioWorldsAreNotPersisted() {
        assertFalse(BukkitChunkGenerator.shouldPersistWorldRegistration(true));
        assertTrue(BukkitChunkGenerator.shouldPersistWorldRegistration(false));
    }
}
