package art.arcane.iris.world.history;

import art.arcane.iris.testsupport.Await;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.mockito.MockedStatic;

import java.io.IOException;
import java.lang.reflect.Field;
import java.nio.channels.FileChannel;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.mockito.AdditionalAnswers.delegatesTo;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;

public class GenerationHistoryAdmissionTest {
    @Rule
    public TemporaryFolder temporaryFolder = new TemporaryFolder();

    @Test
    public void stageMetadataProceedsWhileUnrelatedSemanticPersistenceWaits() throws Exception {
        GenerationHistory history = history();
        GenerationManifest manifest = history.manifest();
        GenerationActivation active = history.activeActivation();
        GenerationEpoch epoch = history.activeEpoch();
        GenerationAdmission.RuntimeLease runtime = history.retainRuntime();
        GenerationHistory.GenerationStage writing = history.openStage(1, 2);
        ChunkGenerationSemantics claim = claim(writing);
        CountDownLatch entered = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        ExecutorService executor = Executors.newFixedThreadPool(3);
        try {
            Future<Boolean> persisted = executor.submit(() -> persistPaused(history, writing, claim, entered, release));
            assertTrue(entered.await(5, TimeUnit.SECONDS));
            Future<?> admitted = executor.submit(() -> {
                assertSame(manifest, history.manifest());
                assertEquals(active, history.activeActivation());
                assertEquals(epoch, history.activeEpoch());
                try (GenerationHistory.GenerationStage stage = history.openStage(32, 64)) {
                    assertEquals(active, stage.activation());
                    assertEquals(epoch, stage.epoch());
                    assertEquals(history.paths().packRoot(epoch.epochId()), stage.packRoot());
                }
                return null;
            });
            admitted.get(1, TimeUnit.SECONDS);
            assertFalse(persisted.isDone());
            Future<Optional<ChunkGenerationSemantics>> observed = executor.submit(() -> history.semantics(1, 2));
            assertTrue(observed.get(1, TimeUnit.SECONDS).isEmpty());
            release.countDown();
            assertTrue(persisted.get(5, TimeUnit.SECONDS));
            assertEquals(claim, history.semantics(1, 2).orElseThrow());
            assertEquals(claim, GenerationSemanticIndex.loadRequired(history.paths().dimensionRoot()).get(1, 2).orElseThrow());
        } finally {
            release.countDown();
            drain(executor);
            writing.close();
            runtime.close();
        }
        assertThrows(IllegalStateException.class, () -> history.openStage(1, 2));
        assertThrows(IllegalStateException.class, () -> history.claimGeneratedSemantics(writing, claim));
    }

    @Test
    public void closingAStageCannotLetPromotionOvertakeItsDurableClaim() throws Exception {
        GenerationHistory history = history();
        Path replacement = pack("replacement", "beta");
        GenerationActivation pending = history.stageUpdate(replacement, fingerprint(replacement),
                history.activeEpoch().dimensionContract(), GenerationRegistryContract.empty(), 32);
        GenerationAdmission.RuntimeLease runtime = history.retainRuntime();
        GenerationHistory.GenerationStage writing = history.openStage(1, 2);
        CountDownLatch entered = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        CountDownLatch cutoverEntered = new CountDownLatch(1);
        ExecutorService executor = Executors.newFixedThreadPool(3);
        try {
            Future<Boolean> persisted = executor.submit(() -> persistPaused(history, writing, claim(writing), entered, release));
            assertTrue(entered.await(5, TimeUnit.SECONDS));
            Future<GenerationActivation> promoted = executor.submit(() -> {
                try (GenerationHistory.LiveCutover cutover = history.beginLiveCutover()) {
                    cutoverEntered.countDown();
                    return cutover.promote(boundary -> (x, z) -> null);
                }
            });
            assertFalse(cutoverEntered.await(100, TimeUnit.MILLISECONDS));
            writing.close();
            assertTrue(cutoverEntered.await(5, TimeUnit.SECONDS));
            assertThrows(TimeoutException.class, () -> promoted.get(100, TimeUnit.MILLISECONDS));
            executor.submit(() -> {
                assertEquals(writing.activation(), history.activeActivation());
                assertEquals(writing.epoch(), history.activeEpoch());
                assertEquals(writing.activation(), history.manifest().activeActivation());
            }).get(1, TimeUnit.SECONDS);
            assertThrows(IllegalStateException.class, runtime::close);
            Future<?> admitted = executor.submit(() -> {
                try (GenerationHistory.GenerationStage stage = history.openStage(32, 64)) {
                    assertEquals(pending.activationId(), stage.activation().activationId());
                    assertEquals(pending.epochId(), stage.epoch().epochId());
                    assertEquals(history.paths().packRoot(pending.epochId()), stage.packRoot());
                }
                return null;
            });
            assertThrows(TimeoutException.class, () -> admitted.get(100, TimeUnit.MILLISECONDS));
            release.countDown();
            assertTrue(persisted.get(5, TimeUnit.SECONDS));
            assertEquals(pending.activationId(), promoted.get(5, TimeUnit.SECONDS).activationId());
            assertEquals(pending.activationId(), history.activeActivation().activationId());
            assertEquals(pending.epochId(), history.activeEpoch().epochId());
            assertEquals(pending.activationId(), history.manifest().activeActivation().activationId());
            admitted.get(5, TimeUnit.SECONDS);
        } finally {
            release.countDown();
            drain(executor);
            writing.close();
            runtime.close();
        }
    }

    @Test
    public void liveBoundaryCaptureLeavesHistoryReadableFromOtherThreads() throws Exception {
        GenerationHistory history = history();
        Path replacement = pack("replacement", "beta");
        GenerationActivation pending = history.stageUpdate(replacement, fingerprint(replacement),
                history.activeEpoch().dimensionContract(), GenerationRegistryContract.empty(), 32);
        ExecutorService tickThread = Executors.newSingleThreadExecutor();
        try (GenerationHistory.LiveCutover cutover = history.beginLiveCutover()) {
            GenerationActivation promoted = cutover.promote(boundary -> new TerrainBoundarySignatureStore.SignatureSampler() {
                @Override
                public TerrainBoundarySignature sample(int blockX, int blockZ) {
                    return null;
                }

                @Override
                public void close() throws IOException {
                    try {
                        assertEquals(pending.activationId(), tickThread.submit(history::pendingActivation)
                                .get(1, TimeUnit.SECONDS).orElseThrow().activationId());
                    } catch (InterruptedException | ExecutionException | TimeoutException failure) {
                        throw new IOException("History was unreadable while the boundary checkpoint waited", failure);
                    }
                }
            });
            assertEquals(pending.activationId(), promoted.activationId());
        } finally {
            drain(tickThread);
        }
        assertEquals(pending.activationId(), history.activeActivation().activationId());
    }

    @Test
    public void failedMetadataReadReleasesItsStageAdmission() throws Exception {
        GenerationHistory history = history();
        GenerationAdmission.RuntimeLease runtime = history.retainRuntime();
        Field storeField = GenerationHistory.class.getDeclaredField("store");
        storeField.setAccessible(true);
        GenerationHistoryStore store = (GenerationHistoryStore) storeField.get(history);
        Field failureField = GenerationHistoryStore.class.getDeclaredField("failure");
        failureField.setAccessible(true);
        IOException failure = new IOException("Manifest publication failed");
        failureField.set(store, failure);
        try {
            assertSame(failure, assertThrows(IllegalStateException.class, history::manifest).getCause());
            assertSame(failure, assertThrows(IllegalStateException.class, history::activeActivation).getCause());
            assertSame(failure, assertThrows(IllegalStateException.class, history::activeEpoch).getCause());
            IllegalStateException rejected = assertThrows(IllegalStateException.class, () -> history.openStage(1, 2));
            assertSame(failure, rejected.getCause());
        } finally {
            runtime.close();
        }
        assertThrows(IllegalStateException.class, history::retainRuntime);
    }

    @Test
    public void failedJournalWriteDoesNotPublishSemanticsOrPoisonStageMetadata() throws Exception {
        GenerationHistory history = history();
        IOException failure = new IOException("Journal write failed");
        try (GenerationAdmission.RuntimeLease runtime = history.retainRuntime();
             GenerationHistory.GenerationStage stage = history.openStage(1, 2)) {
            ChunkGenerationSemantics claim = claim(stage);
            try (MockedStatic<FileChannel> ignored = mockStatic(FileChannel.class, invocation -> {
                Path path = invocation.getArgument(0);
                if (path.getFileName().toString().endsWith(".iswal")) {
                    throw failure;
                }
                return invocation.callRealMethod();
            })) {
                assertSame(failure, assertThrows(IOException.class, () -> history.claimGeneratedSemantics(stage, claim)));
            }
            assertTrue(history.semantics(1, 2).isEmpty());
            assertTrue(GenerationSemanticIndex.loadRequired(history.paths().dimensionRoot()).get(1, 2).isEmpty());
            try (GenerationHistory.GenerationStage next = history.openStage(32, 64)) {
                assertEquals(stage.activation(), next.activation());
                assertEquals(stage.epoch(), next.epoch());
            }
            assertTrue(history.claimGeneratedSemantics(stage, claim));
        }
    }

    @Test
    public void concurrentClaimsAreValidatedOneByOne() throws Exception {
        GenerationHistory history = history();
        GenerationAdmission.RuntimeLease runtime = history.retainRuntime();
        List<GenerationHistory.GenerationStage> stages = new ArrayList<>();
        ExecutorService executor = Executors.newFixedThreadPool(8);
        try {
            for (int x = 0; x < 132; x++) {
                stages.add(history.openStage(x, 0));
            }
            GenerationHistory.GenerationStage closed = history.openStage(200, 0);
            closed.close();
            List<Future<Boolean>> results = new ArrayList<>();
            for (GenerationHistory.GenerationStage stage : stages) {
                results.add(executor.submit(() -> history.claimGeneratedSemantics(stage, claim(stage))));
            }
            Future<Boolean> late = executor.submit(() -> history.claimGeneratedSemantics(closed, claim(closed)));
            for (Future<Boolean> result : results) {
                assertTrue(result.get(10, TimeUnit.SECONDS));
            }
            assertTrue(assertThrows(ExecutionException.class, () -> late.get(5, TimeUnit.SECONDS))
                    .getCause() instanceof IllegalStateException);
            assertFalse(history.claimGeneratedSemantics(stages.getFirst(), claim(stages.getFirst())));
            assertThrows(IllegalStateException.class, () -> history.claimGeneratedSemantics(stages.getFirst(),
                    ChunkGenerationSemantics.builder(0, 0, stages.getFirst().activation().activationId())
                            .addSurfaceBiome("iris:conflict").seal().build()));
            assertThrows(IllegalArgumentException.class,
                    () -> history.claimGeneratedSemantics(stages.getFirst(), claim(stages.get(1))));
            GenerationSemanticIndex loaded = GenerationSemanticIndex.loadRequired(history.paths().dimensionRoot());
            assertEquals(132, loaded.recordCount());
            assertEquals(claim(stages.getFirst()), loaded.get(0, 0).orElseThrow());
        } finally {
            drain(executor);
            for (GenerationHistory.GenerationStage stage : stages) {
                stage.close();
            }
            runtime.close();
        }
    }

    @Test
    public void aClaimThatWaitedForMaintenanceFailsWhenItsStageClosedMeanwhile() throws Exception {
        GenerationHistory history = history();
        GenerationAdmission.RuntimeLease runtime = history.retainRuntime();
        GenerationHistory.GenerationStage recorded = history.openStage(0, 0);
        history.claimGeneratedSemantics(recorded, claim(recorded));
        GenerationHistory.GenerationStage waiting = history.openStage(1, 0);
        ChunkGenerationSemantics claim = claim(waiting);
        CountDownLatch scanning = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        ExecutorService executor = Executors.newSingleThreadExecutor();
        AtomicReference<Throwable> rejected = new AtomicReference<>();
        Thread claimant = Thread.ofPlatform().unstarted(() -> rejected.set(
                assertThrows(IllegalStateException.class, () -> history.claimGeneratedSemantics(waiting, claim))));
        try {
            Future<?> maintenance = executor.submit(() -> {
                history.forEachRecordedSemantic(record -> {
                    scanning.countDown();
                    try {
                        assertTrue(release.await(5, TimeUnit.SECONDS));
                    } catch (InterruptedException failure) {
                        throw new IOException("Interrupted during maintenance", failure);
                    }
                });
                return null;
            });
            assertTrue(scanning.await(5, TimeUnit.SECONDS));
            claimant.start();
            Await.reached("the claim to wait for maintenance", Duration.ofSeconds(5L),
                    () -> claimant.getState() == Thread.State.WAITING);
            waiting.close();
            release.countDown();
            maintenance.get(5, TimeUnit.SECONDS);
            claimant.join(5_000L);
            assertTrue(rejected.get() instanceof IllegalStateException);
            assertTrue(history.semantics(1, 0).isEmpty());
        } finally {
            release.countDown();
            claimant.join(5_000L);
            drain(executor);
            recorded.close();
            waiting.close();
            runtime.close();
        }
    }

    @Test
    public void unexpectedFailureKeepsEarlierClaimsAndRejectsLaterOnes() throws Exception {
        GenerationHistory history = history();
        IllegalStateException failure = new IllegalStateException("Unexpected journal failure");
        try (GenerationAdmission.RuntimeLease runtime = history.retainRuntime();
             GenerationHistory.GenerationStage first = history.openStage(0, 0);
             GenerationHistory.GenerationStage second = history.openStage(32, 0);
             GenerationHistory.GenerationStage third = history.openStage(64, 0)) {
            assertTrue(history.claimGeneratedSemantics(first, claim(first)));
            assertSame(failure, assertThrows(IllegalStateException.class, () -> persistFailing(history, second, failure)));
            assertThrows(IOException.class, () -> history.claimGeneratedSemantics(third, claim(third)));
            assertThrows(IllegalStateException.class, () -> history.semantics(0, 0));
            GenerationSemanticIndex loaded = GenerationSemanticIndex.loadRequired(history.paths().dimensionRoot());
            assertEquals(1, loaded.recordCount());
            assertEquals(claim(first), loaded.get(0, 0).orElseThrow());
        }
    }

    private static boolean persistFailing(GenerationHistory history, GenerationHistory.GenerationStage stage,
                                          IllegalStateException failure) throws Exception {
        try (MockedStatic<FileChannel> ignored = mockStatic(FileChannel.class, invocation -> {
            FileChannel source = (FileChannel) invocation.callRealMethod();
            Path path = invocation.getArgument(0);
            if (invocation.getMethod().getParameterCount() != 2
                    || !path.getFileName().toString().endsWith(".iswal")) {
                return source;
            }
            FileChannel intercepted = mock(FileChannel.class, delegatesTo(source));
            doAnswer(write -> {
                throw failure;
            }).when(intercepted).write(any(ByteBuffer.class));
            return intercepted;
        })) {
            return history.claimGeneratedSemantics(stage, claim(stage));
        }
    }

    private static boolean persistPaused(GenerationHistory history, GenerationHistory.GenerationStage stage,
                                         ChunkGenerationSemantics claim, CountDownLatch entered, CountDownLatch release) throws Exception {
        try (MockedStatic<FileChannel> ignored = mockStatic(FileChannel.class, invocation -> {
            FileChannel channel = (FileChannel) invocation.callRealMethod();
            Path path = invocation.getArgument(0);
            if (invocation.getMethod().getParameterCount() != 2
                    || !path.getFileName().toString().endsWith(".iswal")) {
                return channel;
            }
            FileChannel intercepted = mock(FileChannel.class, delegatesTo(channel));
            doAnswer(write -> {
                entered.countDown();
                if (!release.await(5, TimeUnit.SECONDS)) {
                    throw new IOException("Timed out waiting to resume journal persistence");
                }
                return channel.write((ByteBuffer) write.getArgument(0));
            }).when(intercepted).write(any(ByteBuffer.class));
            return intercepted;
        })) {
            return history.claimGeneratedSemantics(stage, claim);
        }
    }

    private GenerationHistory history() throws Exception {
        Path world = temporaryFolder.newFolder("world").toPath();
        Path pack = pack("initial", "alpha");
        GenerationEpoch.DimensionContract contract = new GenerationEpoch.DimensionContract(
                "overworld", "iris:overworld_type", "NORMAL", "OVERWORLD", 127, -64, 384, 384, 1D,
                false, "none", 0, "0".repeat(64),
                GenerationEpochContractFactory.CURRENT_DIMENSION_TYPE_FINGERPRINT_SCHEMA, "c".repeat(64));
        return GenerationHistory.create(world, pack, fingerprint(pack), 42L, contract, GenerationRegistryContract.empty());
    }

    private Path pack(String name, String content) throws Exception {
        Path pack = temporaryFolder.newFolder(name).toPath();
        Files.createDirectories(pack.resolve("dimensions"));
        Files.writeString(pack.resolve("dimensions/main.json"), content);
        return pack;
    }

    private static String fingerprint(Path pack) throws IOException {
        return GenerationPackFingerprint.compute(pack, GenerationPackFingerprint.CURRENT_VERSION);
    }

    private static ChunkGenerationSemantics claim(GenerationHistory.GenerationStage stage) {
        return ChunkGenerationSemantics.builder(stage.chunkX(), stage.chunkZ(), stage.activation().activationId())
                .addSurfaceBiome("iris:forest").seal().build();
    }

    private static void drain(ExecutorService executor) throws InterruptedException {
        executor.shutdown();
        assertTrue(executor.awaitTermination(10, TimeUnit.SECONDS));
    }
}
