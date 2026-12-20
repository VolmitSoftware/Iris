package art.arcane.iris.world.history;

import art.arcane.iris.configuration.IrisSettings;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.generation.runtime.IrisEngine;
import art.arcane.iris.generation.runtime.BiomeEnvironment;
import art.arcane.iris.generation.runtime.PreservationRegistry;
import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.iris.generation.terrain.IrisDimension;
import art.arcane.iris.generation.terrain.IrisRegion;
import art.arcane.iris.spi.IrisServices;
import art.arcane.iris.testsupport.Await;
import art.arcane.iris.testsupport.PlatformLeakGuard;
import org.junit.After;
import org.junit.Before;
import org.junit.ClassRule;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.IOException;
import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.locks.ReentrantReadWriteLock;
import java.util.concurrent.locks.LockSupport;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

public class SavedBiomeRuntimeTest {
    @ClassRule
    public static final PlatformLeakGuard PLATFORM_GUARD = PlatformLeakGuard.clean();

    @Rule
    public TemporaryFolder temporaryFolder = new TemporaryFolder();

    private final IrisEngine engine = mock(IrisEngine.class);
    private final GenerationHistory history = mock(GenerationHistory.class);
    private final SavedBiomeStore store = mock(SavedBiomeStore.class);
    private IrisSettings previousSettings;

    @Before
    public void prepareServices() throws Exception {
        previousSettings = IrisSettings.settings;
        IrisSettings.settings = new IrisSettings();
        IrisServices.register(PreservationRegistry.class, mock(PreservationRegistry.class));
        when(history.savedBiomes()).thenReturn(store);
        when(history.paths()).thenReturn(GenerationHistoryPaths.forDimension(temporaryFolder.newFolder().toPath()));
        String epochId = "a".repeat(64);
        GenerationManifest manifest = mock(GenerationManifest.class);
        GenerationEpoch epoch = mock(GenerationEpoch.class);
        when(history.manifest()).thenReturn(manifest);
        when(manifest.activation(1L)).thenReturn(Optional.of(GenerationActivation.initial(epochId, 1L)));
        when(manifest.activation(2L)).thenReturn(Optional.of(GenerationActivation.next(2L, epochId, 1L, 2L, 64)));
        when(manifest.epoch(epochId)).thenReturn(Optional.of(epoch));
        when(epoch.epochId()).thenReturn(epochId);
    }

    @After
    public void restoreServices() {
        IrisServices.remove(PreservationRegistry.class);
        IrisSettings.settings = previousSettings;
    }

    @Test
    public void everyCallerReceivesLoadingWithoutWaitingForDisk() throws Exception {
        CountDownLatch entered = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        when(store.get(0, 0)).thenAnswer(invocation -> {
            entered.countDown();
            assertTrue(release.await(5L, TimeUnit.SECONDS));
            return Optional.of(unresolvedChunk(1));
        });
        SavedBiomeRuntime runtime = new SavedBiomeRuntime(engine, history);
        try (ExecutorService caller = Executors.newSingleThreadExecutor()) {
            Future<SavedBiomeUnavailableException> response = caller.submit(() -> assertThrows(
                    SavedBiomeUnavailableException.class, () -> runtime.resolve(0, 0, 0, true)));
            assertTrue(entered.await(5L, TimeUnit.SECONDS));
            assertTrue(response.get(1L, TimeUnit.SECONDS).isLoading());
        } finally {
            release.countDown();
            runtime.close();
        }
    }

    @Test
    public void packWithoutDropRulesDoesNotNeedAChunkQueryForTheOnlyEpoch() throws Exception {
        IrisData current = mock(IrisData.class);
        when(engine.getData()).thenReturn(current);
        GenerationManifest manifest = history.manifest();
        GenerationEpoch active = manifest.epoch("a".repeat(64)).orElseThrow();
        when(manifest.activeEpoch()).thenReturn(active);
        when(manifest.epochs()).thenReturn(List.of(active));

        try (SavedBiomeRuntime runtime = new SavedBiomeRuntime(engine, history)) {
            assertFalse(runtime.mayHaveBlockDropRules("minecraft:stone"));
            verifyNoInteractions(store);
            when(current.hasBlockDropRules("minecraft:stone")).thenReturn(true);
            assertTrue(runtime.mayHaveBlockDropRules("minecraft:stone"));
        }
    }

    @Test
    public void unloadedHistoricalPackRetainsDropChecksWhenTheCurrentPackHasNoRules() throws Exception {
        when(engine.getData()).thenReturn(mock(IrisData.class));
        GenerationManifest manifest = history.manifest();
        GenerationEpoch previous = manifest.epoch("a".repeat(64)).orElseThrow();
        GenerationEpoch active = mock(GenerationEpoch.class);
        when(active.epochId()).thenReturn("b".repeat(64));
        when(manifest.activeEpoch()).thenReturn(active);
        when(manifest.epochs()).thenReturn(List.of(previous, active));

        try (SavedBiomeRuntime runtime = new SavedBiomeRuntime(engine, history)) {
            assertTrue(runtime.mayHaveBlockDropRules("minecraft:stone"));
            verifyNoInteractions(store);
        }
    }

    @Test
    public void chunkReadinessDoesNotRequireEveryCellToHaveAResolvedIdentity() throws Exception {
        when(store.get(0, 0)).thenReturn(Optional.of(unresolvedChunk(1)));
        try (SavedBiomeRuntime runtime = new SavedBiomeRuntime(engine, history)) {
            assertTrue(assertThrows(SavedBiomeUnavailableException.class,
                    () -> runtime.prepareChunk(0, 0)).isLoading());
            awaitIdle(runtime);
            runtime.prepareChunk(0, 0);
            SavedBiomeUnavailableException unavailable = assertThrows(SavedBiomeUnavailableException.class,
                    () -> runtime.resolve(0, 0, 0, true));
            assertEquals(false, unavailable.isLoading());
        }
    }

    @Test
    public void closeWaitsForInvalidatedWorkersAndRestoresInterruptStatus() throws Exception {
        CountDownLatch entered = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        SavedBiomeChunk chunk = unresolvedChunk(1);
        when(store.get(0, 0)).thenAnswer(invocation -> {
            entered.countDown();
            assertTrue(release.await(5L, TimeUnit.SECONDS));
            return Optional.of(chunk);
        });
        SavedBiomeRuntime runtime = new SavedBiomeRuntime(engine, history);
        assertTrue(assertThrows(SavedBiomeUnavailableException.class,
                () -> runtime.resolve(0, 0, 0, true)).isLoading());
        assertTrue(entered.await(5L, TimeUnit.SECONDS));
        runtime.capture(chunk);
        assertEquals(1, runtime.pendingQueryCount());
        try (ExecutorService closer = Executors.newSingleThreadExecutor()) {
            Future<Boolean> closed = closer.submit(() -> {
                Thread.currentThread().interrupt();
                runtime.close();
                return Thread.currentThread().isInterrupted();
            });
            try {
                assertThrows(TimeoutException.class, () -> closed.get(100L, TimeUnit.MILLISECONDS));
            } finally {
                release.countDown();
            }
            assertTrue(closed.get(5L, TimeUnit.SECONDS));
            assertEquals(0, runtime.pendingQueryCount());
            assertEquals(0, runtime.cachedQueryCount());
        } finally {
            release.countDown();
            runtime.close();
        }
    }

    @Test
    public void completedSnapshotCacheRespectsItsByteBudgetAndNegativeCacheIsBounded() throws Exception {
        when(store.get(anyInt(), anyInt())).thenReturn(Optional.of(unresolvedChunk(16)));
        try (SavedBiomeRuntime runtime = new SavedBiomeRuntime(engine, history)) {
            for (int chunkX = 0; chunkX < 110; chunkX++) {
                int blockX = chunkX * 16;
                assertTrue(assertThrows(SavedBiomeUnavailableException.class,
                        () -> runtime.resolve(blockX, 0, 0, true)).isLoading());
                awaitIdle(runtime);
                assertTrue(runtime.cachedQueryBytes() <= SavedBiomeChunk.MAXIMUM_ESTIMATED_BYTES);
            }
            assertTrue(runtime.cachedQueryCount() < 110);
        }
        when(store.get(anyInt(), anyInt())).thenReturn(Optional.empty());
        when(history.isActiveUnowned(anyInt(), anyInt())).thenReturn(true);
        when(history.semantics(anyInt(), anyInt())).thenReturn(Optional.empty());
        try (SavedBiomeRuntime runtime = new SavedBiomeRuntime(engine, history)) {
            for (int chunkX = 0; chunkX < 150; chunkX++) {
                int blockX = chunkX * 16;
                assertTrue(assertThrows(SavedBiomeUnavailableException.class,
                        () -> runtime.resolve(blockX, 0, 0, true)).isLoading());
                awaitIdle(runtime);
                assertEquals(Optional.empty(), runtime.resolve(blockX, 0, 0, true));
                assertTrue(runtime.cachedQueryCount() <= 128);
            }
        }
    }

    @Test
    public void preparedEnvironmentSurvivesLoaderEvictionWithoutReadingPackFilesAgain() throws Exception {
        String epochId = "a".repeat(64);
        Path pack = history.paths().packRoot(epochId);
        Files.createDirectories(pack.resolve("dimensions"));
        Files.createDirectories(pack.resolve("biomes"));
        Files.createDirectories(pack.resolve("regions"));
        Files.writeString(pack.resolve("dimensions/main.json"), "{}");
        Files.writeString(pack.resolve("biomes/forest.json"), "{}");
        Files.writeString(pack.resolve("regions/main.json"), "{}");
        GenerationManifest manifest = mock(GenerationManifest.class);
        GenerationEpoch epoch = mock(GenerationEpoch.class);
        GenerationEpoch.DimensionContract contract = mock(GenerationEpoch.DimensionContract.class);
        when(history.manifest()).thenReturn(manifest);
        when(history.packRoot(1L)).thenReturn(pack);
        when(history.packRoot(2L)).thenReturn(pack);
        when(manifest.activation(1L)).thenReturn(Optional.of(GenerationActivation.initial(epochId, 1L)));
        when(manifest.activation(2L)).thenReturn(Optional.of(GenerationActivation.next(2L, epochId, 1L, 2L, 64)));
        when(manifest.epoch(epochId)).thenReturn(Optional.of(epoch));
        when(epoch.epochId()).thenReturn(epochId);
        when(epoch.registryContract()).thenReturn(GenerationRegistryContract.empty());
        when(epoch.dimensionContract()).thenReturn(contract);
        when(contract.dimensionKey()).thenReturn("main");
        SavedBiomeChunk.Cell cell = new SavedBiomeChunk.Cell(1L, "forest", "main");
        SavedBiomeChunk.Cell repeatedActivation = new SavedBiomeChunk.Cell(2L, "forest", "main");
        SavedBiomeChunk.Cell removed = new SavedBiomeChunk.Cell(2L, "removed", "main");
        SavedBiomeChunk.Builder builder = SavedBiomeChunk.builder(new SavedBiomeChunk.Header(0, 0, 2L, -64, 384));
        for (int z = 0; z < 16; z++) {
            for (int x = 0; x < 16; x++) {
                SavedBiomeChunk.Cell selected = x < 8 ? cell : x < 12 ? repeatedActivation : removed;
                builder.column(x, z, new SavedBiomeChunk.Column(selected, cell,
                        List.of(new SavedBiomeChunk.Span(-64, 320, selected))));
            }
        }
        when(store.get(0, 0)).thenReturn(Optional.of(builder.build()));
        try (SavedBiomeRuntime runtime = new SavedBiomeRuntime(engine, history)) {
            assertTrue(assertThrows(SavedBiomeUnavailableException.class,
                    () -> runtime.resolve(0, 0, 0, true)).isLoading());
            awaitIdle(runtime);
            runtime.prepareChunk(0, 0);
            BiomeEnvironment environment = runtime.resolve(0, 0, 0, true).orElseThrow();
            BiomeEnvironment repeated = runtime.resolve(8, 0, 0, true).orElseThrow();
            assertEquals(2L, repeated.activationId());
            assertSame(environment.data(), repeated.data());
            SavedBiomeUnavailableException missing = assertThrows(SavedBiomeUnavailableException.class,
                    () -> runtime.resolve(12, 0, 0, true));
            assertEquals(false, missing.isLoading());
            assertTrue(missing.getMessage().contains("removed"));
            assertSame(environment, runtime.resolveCaveBase(12, 0).orElseThrow());
            environment.data().getBiomeLoader().unload("forest");
            environment.data().getRegionLoader().unload("main");
            Files.delete(pack.resolve("biomes/forest.json"));
            Files.delete(pack.resolve("regions/main.json"));
            assertSame(environment, runtime.resolve(0, 0, 0, true).orElseThrow());
            assertEquals("forest", environment.biome().getLoadKey());
            assertSame(environment, runtime.readSurfaceBiome(0, 0, Optional::orElseThrow));
        }
    }

    @Test
    public void archivedFocusedChildResolvesSurfaceCaveAndFloodedRulesWithItsAuthoredRegion() throws Exception {
        assertFocusedEnvironments(true, false, false);
    }

    @Test
    public void archivedUnownedFocusReconstructsItsRegionWithoutUsingCurrentFocusOrRemappingMissingRegions() throws Exception {
        assertFocusedEnvironments(false, false, false);
    }

    @Test
    public void archivedStackFocusReconstructsTheReferencedDimensionsRegion() throws Exception {
        assertFocusedEnvironments(false, true, false);
    }

    @Test
    public void archivedBuffetResolvesUnownedCellsWithoutAnAuthoredFocusOrNewGeneration() throws Exception {
        assertFocusedEnvironments(false, false, true);
    }

    private void assertFocusedEnvironments(boolean authoredOwner, boolean stacked, boolean buffet) throws Exception {
        String epochId = "a".repeat(64);
        Path pack = history.paths().packRoot(epochId);
        Files.createDirectories(pack.resolve("dimensions"));
        Files.createDirectories(pack.resolve("biomes"));
        Files.createDirectories(pack.resolve("regions"));
        String focusedDimension = buffet
                ? "{\"regions\":[\"tropical\"],\"studioMode\":\"BIOME_BUFFET_3x3\"}"
                : "{\"regions\":[\"tropical\"],\"focus\":\"highlands\"}";
        Files.writeString(pack.resolve("dimensions/main.json"), stacked
                ? "{\"regions\":[\"tropical\"],\"dimensionStack\":{\"dimensions\":[\"lower\",\"main\"]}}"
                : focusedDimension);
        if (stacked) {
            Files.writeString(pack.resolve("dimensions/lower.json"), focusedDimension);
        }
        Files.writeString(pack.resolve("regions/tropical.json"), "{\"landBiomes\":[\"wilds\"]}");
        Files.writeString(pack.resolve("biomes/wilds.json"), authoredOwner ? "{\"children\":[\"highlands\"]}" : "{}");
        Files.writeString(pack.resolve("biomes/highlands.json"), """
                {"carvingBiome":"chalk-gardens","hydrologyPolicy":{"shoreBiomes":["flooded"]}}
                """);
        Files.writeString(pack.resolve("biomes/chalk-gardens.json"), "{}");
        Files.writeString(pack.resolve("biomes/flooded.json"), "{}");
        GenerationEpoch epoch = history.manifest().epoch(epochId).orElseThrow();
        GenerationEpoch.DimensionContract contract = mock(GenerationEpoch.DimensionContract.class);
        when(epoch.dimensionContract()).thenReturn(contract);
        when(epoch.registryContract()).thenReturn(GenerationRegistryContract.empty());
        when(contract.dimensionKey()).thenReturn("main");
        when(history.packRoot(1L)).thenReturn(pack);
        when(engine.getDimension()).thenReturn(new IrisDimension().setFocus("current-unrelated-focus"));
        IrisData capturedData = IrisData.openRuntime(pack.toFile());
        String regionKey;
        try {
            IrisDimension dimension = capturedData.getDimensionLoader().load(stacked ? "lower" : "main");
            IrisBiome biome = capturedData.getBiomeLoader().load("highlands");
            IrisRegion region = dimension.resolveFocusRegion(biome, () -> capturedData);
            regionKey = region.getLoadKey();
        } finally {
            capturedData.close();
        }
        assertEquals(authoredOwner, regionKey.equals("tropical"));
        SavedBiomeChunk.Cell surface = new SavedBiomeChunk.Cell(1L, "highlands", regionKey);
        SavedBiomeChunk.Cell cave = new SavedBiomeChunk.Cell(1L, "chalk-gardens", regionKey);
        SavedBiomeChunk.Cell flooded = new SavedBiomeChunk.Cell(1L, "flooded", regionKey);
        SavedBiomeChunk.Cell missing = new SavedBiomeChunk.Cell(1L, "highlands", "missing-region");
        SavedBiomeChunk.Builder builder = SavedBiomeChunk.builder(new SavedBiomeChunk.Header(0, 0, 1L, 0, 128));
        for (int x = 0; x < 16; x++) {
            for (int z = 0; z < 16; z++) {
                builder.column(x, z, new SavedBiomeChunk.Column(x == 15 ? missing : surface, cave,
                        List.of(new SavedBiomeChunk.Span(0, 64, cave), new SavedBiomeChunk.Span(64, 128, flooded))));
            }
        }
        when(store.get(0, 0)).thenReturn(Optional.of(builder.build()));
        try (SavedBiomeRuntime runtime = new SavedBiomeRuntime(engine, history)) {
            assertTrue(assertThrows(SavedBiomeUnavailableException.class, () -> runtime.prepareChunk(0, 0)).isLoading());
            awaitIdle(runtime);
            BiomeEnvironment surfaceEnvironment = runtime.resolve(0, 100, 0, true).orElseThrow();
            BiomeEnvironment caveEnvironment = runtime.resolveCaveBase(0, 0).orElseThrow();
            BiomeEnvironment floodedEnvironment = runtime.resolve(0, 80, 0, false).orElseThrow();
            assertEquals("highlands", surfaceEnvironment.biome().getLoadKey());
            assertEquals("chalk-gardens", caveEnvironment.biome().getLoadKey());
            assertEquals("flooded", floodedEnvironment.biome().getLoadKey());
            for (BiomeEnvironment environment : List.of(surfaceEnvironment, caveEnvironment, floodedEnvironment)) {
                assertEquals(1L, environment.activationId());
                assertEquals(regionKey, environment.region().getLoadKey());
                assertEquals(pack.toFile(), environment.data().getDataFolder());
            }
            SavedBiomeUnavailableException unavailable = assertThrows(SavedBiomeUnavailableException.class,
                    () -> runtime.resolve(15, 100, 0, true));
            assertEquals(false, unavailable.isLoading());
            assertTrue(unavailable.getMessage().contains("missing-region"));
        }
    }

    @Test
    public void asynchronousChunkSessionWaitsForDiskAndConsumesTheCompletedRead() throws Exception {
        allowUnownedChunks();
        CountDownLatch entered = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        when(store.get(0, 0)).thenAnswer(invocation -> {
            entered.countDown();
            assertTrue(release.await(5L, TimeUnit.SECONDS));
            return Optional.empty();
        });
        try (SavedBiomeRuntime runtime = new SavedBiomeRuntime(engine, history)) {
            CompletableFuture<SavedBiomeRuntime.ReadSession> reading = runtime.readChunkAsync(0, 0);
            try {
                assertTrue(entered.await(5L, TimeUnit.SECONDS));
                assertFalse(reading.isDone());
                assertEquals(1, runtime.pendingQueryCount());
                assertThrows(TimeoutException.class, () -> reading.get(100L, TimeUnit.MILLISECONDS));
            } finally {
                release.countDown();
            }
            SavedBiomeRuntime.ReadSession session = reading.get(5L, TimeUnit.SECONDS);
            awaitIdle(runtime);
            assertEquals(Optional.empty(), session.resolve(0, 0, 0, true));
            assertEquals(Optional.empty(), session.resolve(15, -32, 15, false));
            assertEquals(0, runtime.pendingQueryCount());
            verify(store).get(0, 0);
        } finally {
            release.countDown();
        }
    }

    @Test
    public void asynchronousChunkSessionSurvivesQueryEvictionAndRejectsClosedOrOtherChunks() throws Exception {
        allowUnownedChunks();
        SavedBiomeRuntime.ReadSession session;
        try (SavedBiomeRuntime runtime = new SavedBiomeRuntime(engine, history)) {
            session = runtime.readChunkAsync(0, 0).get(5L, TimeUnit.SECONDS);
            for (int chunkX = 1; chunkX <= 130; chunkX++) {
                runtime.readChunkAsync(chunkX, 0).get(5L, TimeUnit.SECONDS);
            }
            awaitIdle(runtime);
            assertEquals(128, runtime.cachedQueryCount());
            assertEquals(Optional.empty(), session.resolve(0, 0, 0, true));
            assertEquals(Optional.empty(), session.resolve(15, 32, 15, false));
            assertThrows(IllegalArgumentException.class, () -> session.resolve(16, 0, 0, true));
            assertThrows(IllegalArgumentException.class, () -> session.resolve(-1, 0, 0, false));
            assertEquals(0, runtime.pendingQueryCount());
            verify(store).get(0, 0);
        }
        assertThrows(IllegalStateException.class, () -> session.resolve(0, 0, 0, true));
        verify(store).get(0, 0);
    }

    @Test
    public void backgroundPreviewWaitsForTheReadWithoutRepeatingTheQuery() throws Exception {
        allowUnownedChunks();
        CountDownLatch entered = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        when(store.get(0, 0)).thenAnswer(invocation -> {
            entered.countDown();
            assertTrue(release.await(5L, TimeUnit.SECONDS));
            return Optional.empty();
        });
        try (SavedBiomeRuntime runtime = new SavedBiomeRuntime(engine, history);
             ExecutorService caller = Executors.newSingleThreadExecutor()) {
            Future<Boolean> rendered = caller.submit(() -> runtime.readSurfaceBiome(0, 0, Optional::isEmpty));
            try {
                assertTrue(entered.await(5L, TimeUnit.SECONDS));
                assertThrows(TimeoutException.class, () -> rendered.get(100L, TimeUnit.MILLISECONDS));
            } finally {
                release.countDown();
            }
            assertTrue(rendered.get(5L, TimeUnit.SECONDS));
            verify(store).get(0, 0);
        }
    }

    @Test
    public void backgroundPreviewRetainsItsResultAcrossQueryCacheEviction() throws Exception {
        allowUnownedChunks();
        try (SavedBiomeRuntime runtime = new SavedBiomeRuntime(engine, history);
             ExecutorService caller = Executors.newSingleThreadExecutor()) {
            Field field = SavedBiomeRuntime.class.getDeclaredField("consumption");
            field.setAccessible(true);
            ReentrantReadWriteLock consumption = (ReentrantReadWriteLock) field.get(runtime);
            consumption.writeLock().lock();
            Future<Boolean> rendered = caller.submit(() -> runtime.readSurfaceBiome(0, 0, Optional::isEmpty));
            try {
                Await.reached("the background preview to cache its query", Duration.ofSeconds(5L),
                        () -> runtime.cachedQueryCount() != 0);
                assertEquals(1, runtime.cachedQueryCount());
                for (int chunkX = 1; chunkX <= 130; chunkX++) {
                    int requestedX = chunkX;
                    assertTrue(assertThrows(SavedBiomeUnavailableException.class,
                            () -> runtime.prepareChunk(requestedX, 0)).isLoading());
                    awaitIdle(runtime);
                }
                assertThrows(TimeoutException.class, () -> rendered.get(100L, TimeUnit.MILLISECONDS));
            } finally {
                consumption.writeLock().unlock();
            }
            assertTrue(rendered.get(5L, TimeUnit.SECONDS));
            verify(store).get(0, 0);
        }
    }

    @Test
    public void captureRefreshesThePendingPreviewWithoutAddingAnotherSlot() throws Exception {
        allowUnownedChunks();
        CountDownLatch entered = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        AtomicInteger readCount = new AtomicInteger();
        when(store.get(0, 0)).thenAnswer(invocation -> {
            if (readCount.getAndIncrement() == 0) {
                entered.countDown();
                assertTrue(release.await(5L, TimeUnit.SECONDS));
            }
            return Optional.empty();
        });
        try (SavedBiomeRuntime runtime = new SavedBiomeRuntime(engine, history);
             ExecutorService caller = Executors.newSingleThreadExecutor()) {
            Future<Boolean> rendered = caller.submit(() -> runtime.readSurfaceBiome(0, 0, Optional::isEmpty));
            try {
                assertTrue(entered.await(5L, TimeUnit.SECONDS));
                runtime.capture(unresolvedChunk(1));
                assertEquals(1, runtime.pendingQueryCount());
            } finally {
                release.countDown();
            }
            assertTrue(rendered.get(5L, TimeUnit.SECONDS));
            verify(store, times(2)).get(0, 0);
        }
    }

    @Test
    public void closeWaitsForBackgroundConsumptionBeforeClosingDefinitions() throws Exception {
        allowUnownedChunks();
        CountDownLatch consuming = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        SavedBiomeRuntime runtime = new SavedBiomeRuntime(engine, history);
        try (ExecutorService callers = Executors.newFixedThreadPool(2)) {
            Future<Boolean> rendered = callers.submit(() -> runtime.readSurfaceBiome(0, 0, environment -> {
                consuming.countDown();
                try {
                    assertTrue(release.await(5L, TimeUnit.SECONDS));
                } catch (InterruptedException failure) {
                    Thread.currentThread().interrupt();
                    throw new AssertionError(failure);
                }
                return environment.isEmpty();
            }));
            assertTrue(consuming.await(5L, TimeUnit.SECONDS));
            Future<?> closing = callers.submit(runtime::close);
            try {
                assertThrows(TimeoutException.class, () -> closing.get(100L, TimeUnit.MILLISECONDS));
            } finally {
                release.countDown();
            }
            assertTrue(rendered.get(5L, TimeUnit.SECONDS));
            closing.get(5L, TimeUnit.SECONDS);
            assertThrows(IllegalStateException.class, () -> runtime.readSurfaceBiome(0, 0, Optional::isEmpty));
        } finally {
            release.countDown();
            runtime.close();
        }
    }

    @Test
    public void backgroundPreviewPreservesActualReadFailure() throws Exception {
        IOException failure = new IOException("Saved biome read failed");
        when(store.get(0, 0)).thenThrow(failure);
        try (SavedBiomeRuntime runtime = new SavedBiomeRuntime(engine, history)) {
            SavedBiomeUnavailableException unavailable = assertThrows(SavedBiomeUnavailableException.class,
                    () -> runtime.readSurfaceBiome(0, 0, Optional::isEmpty));
            assertEquals(false, unavailable.isLoading());
            assertSame(failure, unavailable.getCause());
        }
    }

    @Test
    public void closeCompletesWaitingPreviewWithoutConsumingClosedDefinitions() throws Exception {
        allowUnownedChunks();
        CountDownLatch entered = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        when(store.get(0, 0)).thenAnswer(invocation -> {
            entered.countDown();
            assertTrue(release.await(5L, TimeUnit.SECONDS));
            return Optional.empty();
        });
        SavedBiomeRuntime runtime = new SavedBiomeRuntime(engine, history);
        AtomicInteger consumed = new AtomicInteger();
        try (ExecutorService callers = Executors.newFixedThreadPool(2)) {
            Future<Integer> rendered = callers.submit(() -> runtime.readSurfaceBiome(0, 0,
                    environment -> consumed.incrementAndGet()));
            assertTrue(entered.await(5L, TimeUnit.SECONDS));
            Future<?> closing = callers.submit(runtime::close);
            try {
                assertThrows(TimeoutException.class, () -> closing.get(100L, TimeUnit.MILLISECONDS));
            } finally {
                release.countDown();
            }
            ExecutionException unavailable = assertThrows(ExecutionException.class,
                    () -> rendered.get(5L, TimeUnit.SECONDS));
            assertTrue(unavailable.getCause() instanceof IllegalStateException);
            assertEquals(0, consumed.get());
            closing.get(5L, TimeUnit.SECONDS);
        } finally {
            release.countDown();
            runtime.close();
        }
    }

    @Test
    public void fullReadQueueLeavesThePreviewPendingWithoutAddingWork() throws Exception {
        allowUnownedChunks();
        CountDownLatch entered = new CountDownLatch(2);
        CountDownLatch release = new CountDownLatch(1);
        when(store.get(anyInt(), anyInt())).thenAnswer(invocation -> {
            entered.countDown();
            assertTrue(release.await(5L, TimeUnit.SECONDS));
            return Optional.empty();
        });
        SavedBiomeRuntime runtime = new SavedBiomeRuntime(engine, history);
        try {
            for (int chunkX = 0; chunkX < 256; chunkX++) {
                int requestedX = chunkX;
                assertTrue(assertThrows(SavedBiomeUnavailableException.class,
                        () -> runtime.prepareChunk(requestedX, 0)).isLoading());
            }
            assertTrue(entered.await(5L, TimeUnit.SECONDS));
            assertEquals(256, runtime.pendingQueryCount());
            assertTrue(assertThrows(SavedBiomeUnavailableException.class,
                    () -> runtime.readSurfaceBiome(256 * 16, 0, Optional::isEmpty)).isLoading());
            assertEquals(256, runtime.pendingQueryCount());
        } finally {
            release.countDown();
            runtime.close();
        }
    }

    @Test
    public void interruptingPreviewDoesNotCancelTheSharedRead() throws Exception {
        allowUnownedChunks();
        CountDownLatch entered = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        when(store.get(0, 0)).thenAnswer(invocation -> {
            entered.countDown();
            assertTrue(release.await(5L, TimeUnit.SECONDS));
            return Optional.empty();
        });
        SavedBiomeRuntime runtime = new SavedBiomeRuntime(engine, history);
        try (ExecutorService caller = Executors.newSingleThreadExecutor()) {
            Future<Boolean> rendered = caller.submit(() -> runtime.readSurfaceBiome(0, 0, Optional::isEmpty));
            try {
                assertTrue(entered.await(5L, TimeUnit.SECONDS));
                assertTrue(rendered.cancel(true));
                assertEquals(1, runtime.pendingQueryCount());
            } finally {
                release.countDown();
            }
            assertTrue(runtime.readSurfaceBiome(0, 0, Optional::isEmpty));
            verify(store).get(0, 0);
        } finally {
            release.countDown();
            runtime.close();
        }
    }

    @Test
    public void spawnChecksStayAnsweredAcrossMoreChunksThanTheQueryCacheHolds() throws Exception {
        int loadedChunks = 300;
        when(store.get(anyInt(), anyInt())).thenReturn(Optional.of(unresolvedChunk(1)));
        try (SavedBiomeRuntime runtime = new SavedBiomeRuntime(engine, history)) {
            for (int chunkX = 0; chunkX < loadedChunks; chunkX++) {
                assertTrue(spawnCheckIsLoading(runtime, chunkX));
                awaitIdle(runtime);
            }
            for (int chunkX = 0; chunkX < loadedChunks; chunkX++) {
                assertFalse(spawnCheckIsLoading(runtime, chunkX));
            }
            assertTrue(runtime.cachedQueryCount() <= 128);
        }
    }

    @Test
    public void unownedSpawnSourceSurvivesQueryEvictionButNotUnload() throws Exception {
        allowUnownedChunks();
        try (SavedBiomeRuntime runtime = new SavedBiomeRuntime(engine, history)) {
            for (int x = 0; x < 150; x++) {
                runtime.readChunkAsync(x, 0).get(5, TimeUnit.SECONDS);
            }
            assertEquals(NativeBiomeSpawnSelection.Mode.CURRENT,
                    runtime.nativeSpawnSelection(0, 64, 0, "minecraft:plains").mode());
            runtime.unloadChunk(0, 0);
            assertTrue(spawnCheckIsLoading(runtime, 0));
        }
    }

    @Test
    public void capturedChunkIsReloadedBeforeItsNextSpawnCheck() throws Exception {
        when(store.get(anyInt(), anyInt())).thenReturn(Optional.of(unresolvedChunk(1)));
        try (SavedBiomeRuntime runtime = new SavedBiomeRuntime(engine, history)) {
            assertTrue(spawnCheckIsLoading(runtime, 0));
            awaitIdle(runtime);
            assertFalse(spawnCheckIsLoading(runtime, 0));

            runtime.capture(unresolvedChunk(1));

            assertTrue(spawnCheckIsLoading(runtime, 0));
        }
    }

    @Test
    public void chunkSpanningGenerationsAnswersSpawnChecksPerHeight() throws Exception {
        when(store.get(anyInt(), anyInt())).thenReturn(Optional.of(unresolvedChunk(2)));
        try (SavedBiomeRuntime runtime = new SavedBiomeRuntime(engine, history)) {
            assertTrue(spawnCheckIsLoading(runtime, 0));
            awaitIdle(runtime);

            GenerationManifest manifest = history.manifest();
            org.mockito.Mockito.clearInvocations(manifest);
            assertEquals(NativeBiomeSpawnSelection.Mode.NONE, runtime.nativeSpawnSelection(0, -64, 0, "minecraft:plains").mode());
            assertEquals(NativeBiomeSpawnSelection.Mode.NONE, runtime.nativeSpawnSelection(0, 300, 0, "minecraft:plains").mode());
            verify(manifest).activation(1L);
            verify(manifest).activation(2L);
        }
    }

    private static boolean spawnCheckIsLoading(SavedBiomeRuntime runtime, int chunkX) {
        try {
            runtime.nativeSpawnSelection(chunkX * 16 + 8, 64, 8, "minecraft:plains");
            return false;
        } catch (SavedBiomeUnavailableException unavailable) {
            if (!unavailable.isLoading()) throw unavailable;
            return true;
        }
    }

    private void allowUnownedChunks() throws IOException {
        when(store.get(anyInt(), anyInt())).thenReturn(Optional.empty());
        when(history.isActiveUnowned(anyInt(), anyInt())).thenReturn(true);
        when(history.semantics(anyInt(), anyInt())).thenReturn(Optional.empty());
    }

    private static void awaitIdle(SavedBiomeRuntime runtime) {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5L);
        while (runtime.pendingQueryCount() != 0 && System.nanoTime() - deadline < 0L) {
            LockSupport.parkNanos(TimeUnit.MILLISECONDS.toNanos(1L));
            if (Thread.interrupted()) {
                Thread.currentThread().interrupt();
                throw new AssertionError("Interrupted while waiting for the runtime to drain its pending queries");
            }
        }
        assertEquals(0, runtime.pendingQueryCount());
    }

    private static SavedBiomeChunk unresolvedChunk(int runCount) {
        SavedBiomeChunk.Cell first = SavedBiomeChunk.Cell.unresolved(1L);
        SavedBiomeChunk.Cell second = SavedBiomeChunk.Cell.unresolved(2L);
        ArrayList<SavedBiomeChunk.Span> spans = new ArrayList<>(runCount);
        for (int index = 0; index < runCount; index++) {
            int start = -64 + index * 384 / runCount;
            int end = -64 + (index + 1) * 384 / runCount;
            spans.add(new SavedBiomeChunk.Span(start, end, (index & 1) == 0 ? first : second));
        }
        return chunk(new SavedBiomeChunk.Column(first, second, spans));
    }

    private static SavedBiomeChunk chunk(SavedBiomeChunk.Column column) {
        SavedBiomeChunk.Builder builder = SavedBiomeChunk.builder(new SavedBiomeChunk.Header(0, 0, 2L, -64, 384));
        for (int z = 0; z < 16; z++) {
            for (int x = 0; x < 16; x++) {
                builder.column(x, z, column);
            }
        }
        return builder.build();
    }
}
