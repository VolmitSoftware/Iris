package art.arcane.iris.platform.generation;

import art.arcane.iris.generation.runtime.IrisEngine;
import art.arcane.iris.generation.runtime.IrisComplex;
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.generation.hydrology.engine.HydrologyRuntime;
import org.bukkit.Chunk;
import org.bukkit.World;
import art.arcane.iris.studio.StudioMode;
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
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;
import static org.mockito.ArgumentMatchers.anyInt;

public class BukkitChunkGeneratorInitializationModeTest {
    @Test
    public void normalStudioDemandsItsActualEntryAndAuthoringDoesNotPlanTerrain() throws Exception {
        BukkitChunkGenerator generator = mock(BukkitChunkGenerator.class, CALLS_REAL_METHODS);
        Field studio = BukkitChunkGenerator.class.getDeclaredField("studio");
        studio.setAccessible(true);
        studio.setBoolean(generator, true);
        Field loadLock = BukkitChunkGenerator.class.getDeclaredField("loadLock");
        loadLock.setAccessible(true);
        loadLock.set(generator, new GenerationStageGate(2, generator::isClosing));
        doReturn(false).when(generator).usesFlatStudioTerrain();
        World world = mock(World.class);
        when(world.getMinHeight()).thenReturn(-64);
        when(world.getMaxHeight()).thenReturn(320);
        when(world.getChunkAtAsync(0, 0, false)).thenReturn(CompletableFuture.completedFuture(null));
        IrisEngine engine = mock(IrisEngine.class);
        generator.setEngine(engine);
        IrisDimension dimension = mock(IrisDimension.class);
        when(engine.getDimension()).thenReturn(dimension);
        when(dimension.getStudioMode()).thenReturn(StudioMode.NORMAL);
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

        when(dimension.getStudioMode()).thenReturn(StudioMode.BIOME_BUFFET_1x1);
        ((CompletableFuture<?>) prefetch.invoke(generator, engine, world)).get(5L, TimeUnit.SECONDS);
        verify(engine, times(1)).startEntryHydrology(0, 0);
        verify(hydrology).prepareWindowsAround(-16, -16, 15, 15, 1);
        when(dimension.getStudioMode()).thenReturn(StudioMode.NORMAL);

        IrisEngine authoring = mock(IrisEngine.class);
        doReturn(true).when(generator).usesFlatStudioTerrain();
        ((CompletableFuture<?>) prefetch.invoke(generator, authoring, world)).get(5L, TimeUnit.SECONDS);
        verifyNoInteractions(authoring);

        IrisEngine generated = mock(IrisEngine.class);
        when(generated.getComplex()).thenReturn(complex);
        doReturn(false).when(generator).usesFlatStudioTerrain();
        when(world.getChunkAtAsync(0, 0, false)).thenReturn(CompletableFuture.completedFuture(mock(Chunk.class)));
        ((CompletableFuture<?>) prefetch.invoke(generator, generated, world)).get(5L, TimeUnit.SECONDS);
        verify(generated, never()).startEntryHydrology(anyInt(), anyInt());
    }

    @Test
    public void standardStudioTerrainModeTracksHotloadedDimension() {
        assertFalse(StudioGenerationRules.usesFlatStudioTerrain(true, false, StudioMode.NORMAL));
        assertTrue(StudioGenerationRules.usesFlatStudioTerrain(true, false, StudioMode.OBJECT_BUFFET));
        assertFalse(StudioGenerationRules.usesFlatStudioTerrain(true, false, StudioMode.NORMAL));
        assertTrue(StudioGenerationRules.usesFlatStudioTerrain(true, true, StudioMode.NORMAL));
        assertFalse(StudioGenerationRules.usesFlatStudioTerrain(false, false, StudioMode.OBJECT_BUFFET));
    }

    @Test
    public void authoringBaseHeightMatchesTheFloorAndEmptyShortWorlds() {
        assertEquals(65, StudioGenerationRules.authoringBaseHeight(-64, 320));
        assertEquals(129, StudioGenerationRules.authoringBaseHeight(128, 256));
        assertEquals(-64, StudioGenerationRules.authoringBaseHeight(-64, 64));
        assertEquals(-64, StudioGenerationRules.authoringBaseHeight(-64, 0));
    }

    @Test
    public void runtimeAndOrdinaryStudioWarmGenerationCaches() {
        IrisEngine.InitializationMode runtime =
                StudioGenerationRules.selectInitializationMode(false, false, false, false);
        IrisEngine.InitializationMode studio =
                StudioGenerationRules.selectInitializationMode(true, false, false, false);

        assertEquals(IrisEngine.InitializationMode.RUNTIME, runtime);
        assertFalse(runtime.studio());
        assertTrue(runtime.warmGenerationCaches());
        assertEquals(IrisEngine.InitializationMode.STUDIO, studio);
        assertTrue(studio.studio());
        assertTrue(studio.warmGenerationCaches());
    }

    @Test
    public void onlyFreshNormalWorldsUseCreationCacheWarmMode() {
        IrisEngine.InitializationMode mode =
                StudioGenerationRules.selectInitializationMode(false, false, false, true);

        assertEquals(IrisEngine.InitializationMode.WORLD_CREATION, mode);
        assertFalse(mode.studio());
        assertTrue(mode.warmGenerationCaches());
        assertEquals(IrisEngine.InitializationMode.STUDIO,
                StudioGenerationRules.selectInitializationMode(true, false, false, true));
    }

    @Test
    public void activeJigsawStudioSkipsGenerationCacheWarm() {
        IrisEngine.InitializationMode mode =
                StudioGenerationRules.selectInitializationMode(true, true, false, false);

        assertEquals(IrisEngine.InitializationMode.JIGSAW_STUDIO, mode);
        assertTrue(mode.studio());
        assertFalse(mode.warmGenerationCaches());
    }

    @Test
    public void activeObjectStudioSkipsGenerationCacheWarm() {
        IrisEngine.InitializationMode mode =
                StudioGenerationRules.selectInitializationMode(true, false, true, false);

        assertEquals(IrisEngine.InitializationMode.OBJECT_STUDIO, mode);
        assertTrue(mode.studio());
        assertFalse(mode.warmGenerationCaches());
        assertEquals(IrisEngine.InitializationMode.RUNTIME,
                StudioGenerationRules.selectInitializationMode(false, false, true, false));
    }

    @Test
    public void jigsawBootstrapAndInitializationFailureSkipNativeStructureGeneration() {
        assertFalse(StudioGenerationRules.shouldGenerateNativeStructures(true, false, false));
        assertFalse(StudioGenerationRules.shouldGenerateNativeStructures(true, true, false));
        assertFalse(StudioGenerationRules.shouldGenerateNativeStructures(false, true, false));
        assertFalse(StudioGenerationRules.shouldGenerateNativeStructures(false, false, true));
        assertTrue(StudioGenerationRules.shouldGenerateNativeStructures(false, false, false));
    }

    @Test
    public void onlyOrdinaryOpenStudioRunsThePackHotloader() {
        assertFalse(StudioGenerationRules.shouldRunStudioHotload(false, false, false));
        assertFalse(StudioGenerationRules.shouldRunStudioHotload(true, true, false));
        assertFalse(StudioGenerationRules.shouldRunStudioHotload(true, false, true));
        assertTrue(StudioGenerationRules.shouldRunStudioHotload(true, false, false));
    }

    @Test
    public void transientStudioWorldsAreNotPersisted() {
        assertFalse(StudioGenerationRules.shouldPersistWorldRegistration(true));
        assertTrue(StudioGenerationRules.shouldPersistWorldRegistration(false));
    }
}
