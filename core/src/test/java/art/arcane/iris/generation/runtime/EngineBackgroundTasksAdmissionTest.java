package art.arcane.iris.generation.runtime;

import org.junit.Rule;
import art.arcane.iris.testsupport.LogCapture;
import org.junit.Test;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.locks.LockSupport;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

public class EngineBackgroundTasksAdmissionTest {
    @Rule
    public final LogCapture logs = LogCapture.install();

    @Test
    public void preliminaryDrainWaitsForSaveAdmittedAfterItsInitialSnapshot() throws Exception {
        CountDownLatch firstEntered = new CountDownLatch(1);
        CountDownLatch firstRelease = new CountDownLatch(1);
        CountDownLatch saveEntered = new CountDownLatch(1);
        CountDownLatch saveRelease = new CountDownLatch(1);
        try (ExecutorService workers = Executors.newFixedThreadPool(2);
             ExecutorService closer = Executors.newSingleThreadExecutor()) {
            Fixture fixture = fixture(workers::submit);
            try {
                fixture.tasks().scheduleTrackedTask(() -> waitForRelease(firstEntered, firstRelease));
                assertTrue(firstEntered.await(5, TimeUnit.SECONDS));
                fixture.tasks().closeBackgroundTaskAdmission();
                Future<EngineBackgroundTasks.BackgroundTaskDrain> drain = startDrain(closer, fixture.tasks());
                assertTrue(EngineLifecycleTasks.run(fixture.engine(), "world_save", () ->
                        fixture.tasks().scheduleAdmittedTask(fixture.engine(),
                                () -> waitForRelease(saveEntered, saveRelease))));
                assertTrue(saveEntered.await(5, TimeUnit.SECONDS));
                firstRelease.countDown();
                assertThrows(TimeoutException.class, () -> drain.get(100, TimeUnit.MILLISECONDS));
                saveRelease.countDown();
                drain.get(5, TimeUnit.SECONDS).requireComplete("Studio cutover");
            } finally {
                firstRelease.countDown();
                saveRelease.countDown();
            }
        }
    }

    @Test
    public void newlyAdmittedFailureSurvivesCompletionAndLaterTaskSubmission() throws Exception {
        CountDownLatch firstEntered = new CountDownLatch(1);
        CountDownLatch firstRelease = new CountDownLatch(1);
        CountDownLatch failed = new CountDownLatch(1);
        IllegalStateException failure = new IllegalStateException("ownership write failed");
        try (ExecutorService workers = Executors.newFixedThreadPool(2);
             ExecutorService closer = Executors.newSingleThreadExecutor()) {
            Fixture fixture = fixture(workers::submit);
            try {
                fixture.tasks().scheduleTrackedTask(() -> waitForRelease(firstEntered, firstRelease));
                assertTrue(firstEntered.await(5, TimeUnit.SECONDS));
                fixture.tasks().closeBackgroundTaskAdmission();
                Future<EngineBackgroundTasks.BackgroundTaskDrain> drain = startDrain(closer, fixture.tasks());
                assertTrue(EngineLifecycleTasks.run(fixture.engine(), "world_save", () ->
                        fixture.tasks().scheduleAdmittedTask(fixture.engine(), () -> {
                            failed.countDown();
                            throw failure;
                        })));
                assertTrue(failed.await(5, TimeUnit.SECONDS));
                awaitReported(failure);
                assertTrue(EngineLifecycleTasks.run(fixture.engine(), "world_save", () ->
                        fixture.tasks().scheduleAdmittedTask(fixture.engine(), () -> {})));
                firstRelease.countDown();
                EngineBackgroundTasks.BackgroundTaskDrain result = drain.get(5, TimeUnit.SECONDS);
                assertTrue(result.complete());
                assertNotNull(result.failure());
                assertSame(failure, result.failure().getCause());
                assertThrows(IllegalStateException.class, () -> result.requireComplete("Studio cutover"));
            } finally {
                firstRelease.countDown();
            }
        }
    }

    @Test
    public void failureSettledBeforeDrainDoesNotPoisonTheNextTransition() throws Exception {
        IllegalStateException failure = new IllegalStateException("previous storage failure");
        try (ExecutorService workers = Executors.newSingleThreadExecutor()) {
            Fixture fixture = fixture(workers::submit);
            fixture.tasks().scheduleTrackedTask(() -> {
                throw failure;
            });
            workers.submit(() -> {}).get(5, TimeUnit.SECONDS);
            assertTrue(logs.reported(failure));
            fixture.tasks().closeBackgroundTaskAdmission();
            fixture.tasks().drainBackgroundTasks("next transition").requireComplete("next transition");
            assertFalse(fixture.tasks().scheduleTrackedTask(() -> {}));
        }
    }

    @Test
    public void continuationsShareTheOriginalDrainDeadline() throws Exception {
        AtomicLong clock = new AtomicLong();
        CountDownLatch firstEntered = new CountDownLatch(1);
        CountDownLatch firstRelease = new CountDownLatch(1);
        CountDownLatch saveEntered = new CountDownLatch(1);
        CountDownLatch saveRelease = new CountDownLatch(1);
        try (ExecutorService workers = Executors.newFixedThreadPool(2);
             ExecutorService closer = Executors.newSingleThreadExecutor()) {
            Fixture fixture = fixture(new EngineBackgroundTasks(clock::get, workers::submit));
            try {
                fixture.tasks().scheduleTrackedTask(() -> waitForRelease(firstEntered, firstRelease));
                assertTrue(firstEntered.await(5, TimeUnit.SECONDS));
                fixture.tasks().closeBackgroundTaskAdmission();
                Future<EngineBackgroundTasks.BackgroundTaskDrain> drain = startDrain(closer, fixture.tasks());
                assertTrue(EngineLifecycleTasks.run(fixture.engine(), "world_save", () ->
                        fixture.tasks().scheduleAdmittedTask(fixture.engine(),
                                () -> waitForRelease(saveEntered, saveRelease))));
                assertTrue(saveEntered.await(5, TimeUnit.SECONDS));
                clock.set(TimeUnit.SECONDS.toNanos(15) - TimeUnit.MILLISECONDS.toNanos(1));
                firstRelease.countDown();
                EngineBackgroundTasks.BackgroundTaskDrain result = drain.get(5, TimeUnit.SECONDS);
                assertTrue(result.failure() instanceof TimeoutException);
                assertThrows(IllegalStateException.class, () -> result.requireComplete("Studio cutover"));
            } finally {
                firstRelease.countDown();
                saveRelease.countDown();
            }
        }
    }

    @Test
    public void cancellationClaimsAQueuedTaskBeforeItCanStart() throws Exception {
        CountDownLatch gate = new CountDownLatch(1);
        AtomicBoolean ran = new AtomicBoolean();
        ExecutorService worker = Executors.newSingleThreadExecutor();
        try {
            // Mirrors the ForkJoinPool behind Scheduler.submitAsync: cancel(true) reports success yet cannot stop a
            // callable the pool has already dequeued, so the claim must be decided by the task itself.
            Fixture fixture = fixture(task -> {
                CompletableFuture<Void> handle = new CompletableFuture<>();
                worker.execute(() -> {
                    try {
                        assertTrue(gate.await(5, TimeUnit.SECONDS));
                        task.call();
                        handle.complete(null);
                    } catch (Throwable failure) {
                        handle.completeExceptionally(failure);
                    }
                });
                return handle;
            });
            assertTrue(fixture.tasks().scheduleTrackedTask(() -> ran.set(true)));
            fixture.tasks().cancelBackgroundTasks("close");
            gate.countDown();
            worker.submit(() -> {}).get(5, TimeUnit.SECONDS);
            assertFalse(ran.get());
            fixture.tasks().closeBackgroundTaskAdmission();
            EngineBackgroundTasks.BackgroundTaskDrain drain = fixture.tasks().drainBackgroundTasks("close");
            assertTrue(drain.complete());
        } finally {
            worker.shutdownNow();
        }
    }

    @Test
    public void cancellationOfARunningTaskLeavesItsCompletionToTheTask() throws Exception {
        CountDownLatch entered = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        try (ExecutorService workers = Executors.newSingleThreadExecutor()) {
            Fixture fixture = fixture(workers::submit);
            assertTrue(fixture.tasks().scheduleTrackedTask(() -> waitForReleaseIgnoringInterrupts(entered, release)));
            assertTrue(entered.await(5, TimeUnit.SECONDS));
            fixture.tasks().cancelBackgroundTasks("close");
            fixture.tasks().closeBackgroundTaskAdmission();
            ExecutorService closer = Executors.newSingleThreadExecutor();
            try {
                Future<EngineBackgroundTasks.BackgroundTaskDrain> drain = closer.submit(
                        () -> fixture.tasks().drainBackgroundTasks("close"));
                assertThrows(TimeoutException.class, () -> drain.get(200, TimeUnit.MILLISECONDS));
                release.countDown();
                EngineBackgroundTasks.BackgroundTaskDrain result = drain.get(5, TimeUnit.SECONDS);
                assertTrue(result.complete());
                result.requireComplete("close");
            } finally {
                release.countDown();
                closer.shutdownNow();
            }
        }
    }

    private static Future<EngineBackgroundTasks.BackgroundTaskDrain> startDrain(
            ExecutorService closer, EngineBackgroundTasks tasks) {
        AtomicReference<Thread> drainingThread = new AtomicReference<>();
        Future<EngineBackgroundTasks.BackgroundTaskDrain> drain = closer.submit(() -> {
            drainingThread.set(Thread.currentThread());
            return tasks.drainBackgroundTasks("Studio cutover");
        });
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        while (System.nanoTime() < deadline) {
            Thread thread = drainingThread.get();
            if (thread != null && thread.getState() == Thread.State.TIMED_WAITING) {
                for (StackTraceElement frame : thread.getStackTrace()) {
                    if (frame.getClassName().equals(EngineBackgroundTasks.class.getName())
                            && frame.getMethodName().equals("drainBackgroundTasks")) {
                        return drain;
                    }
                }
            }
            LockSupport.parkNanos(TimeUnit.MILLISECONDS.toNanos(1));
        }
        throw new AssertionError("Background drain did not await the initial task");
    }

    private void awaitReported(Throwable failure) {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        while (System.nanoTime() < deadline) {
            if (logs.reported(failure)) {
                return;
            }
            LockSupport.parkNanos(TimeUnit.MILLISECONDS.toNanos(1));
        }
        throw new AssertionError("Background task did not log its failure");
    }

    private static void waitForReleaseIgnoringInterrupts(CountDownLatch entered, CountDownLatch release) {
        entered.countDown();
        boolean interrupted = false;
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(30);
        while (true) {
            try {
                assertTrue(release.await(Math.max(1L, deadline - System.nanoTime()), TimeUnit.NANOSECONDS));
                break;
            } catch (InterruptedException interruption) {
                interrupted = true;
            }
        }
        if (interrupted) {
            Thread.currentThread().interrupt();
        }
    }

    private static void waitForRelease(CountDownLatch entered, CountDownLatch release) {
        entered.countDown();
        try {
            assertTrue(release.await(30, TimeUnit.SECONDS));
        } catch (InterruptedException interruption) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(interruption);
        }
    }

    private static Fixture fixture(EngineBackgroundTasks.AsyncSubmitter submitter) {
        return fixture(new EngineBackgroundTasks(submitter));
    }

    private static Fixture fixture(EngineBackgroundTasks tasks) {
        tasks.openBackgroundTaskAdmission();
        GenerationSessionManager sessions = new GenerationSessionManager(true);
        Engine engine = mock(Engine.class);
        when(engine.getGenerationSessions()).thenReturn(sessions);
        when(engine.getGenerationSessionId()).thenAnswer(invocation -> sessions.currentSessionId());
        return new Fixture(tasks, engine);
    }

    private record Fixture(EngineBackgroundTasks tasks, Engine engine) {
    }
}
