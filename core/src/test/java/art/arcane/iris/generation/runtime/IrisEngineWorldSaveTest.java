package art.arcane.iris.generation.runtime;

import org.junit.Rule;
import art.arcane.iris.testsupport.LogCapture;
import art.arcane.iris.structure.nativegen.NativeStructureOwnershipStore;
import art.arcane.iris.generation.mantle.EngineMantle;
import org.junit.Test;
import org.mockito.MockedStatic;

import java.lang.reflect.Field;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.locks.LockSupport;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doCallRealMethod;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

public class IrisEngineWorldSaveTest {
    @Rule
    public final LogCapture logs = LogCapture.install();

    @Test
    public void ownerReturnsWhileStorageFlushesAndShutdownDrainWaits() throws Exception {
        Fixture fixture = fixture();
        Thread owner = Thread.currentThread();
        EngineMantle mantle = fixture.engine().getMantle();
        EngineWorldManager worldManager = fixture.engine().getWorldManager();
        doAnswer(invocation -> {
            assertSame(owner, Thread.currentThread());
            return null;
        }).when(mantle).save();
        doAnswer(invocation -> {
            assertSame(owner, Thread.currentThread());
            return null;
        }).when(worldManager).onSave();
        doAnswer(invocation -> {
            assertSame(owner, Thread.currentThread());
            return null;
        }).when(fixture.engine()).saveEngineData();
        try (ExecutorService io = fixture.io();
             ExecutorService closer = Executors.newSingleThreadExecutor()) {
            try {
                assertTrue(fixture.engine().requestSave());
                assertTrue(fixture.entered().await(5, TimeUnit.SECONDS));
                assertFalse(owner == fixture.flushThread().get());
                verify(fixture.engine().getWorldManager()).onSave();
                verify(fixture.engine()).saveEngineData();
                fixture.tasks().closeBackgroundTaskAdmission();
                fixture.sessions().sealAndAwait("close", 1_000L, true);
                Future<EngineBackgroundTasks.BackgroundTaskDrain> close = closer.submit(
                        () -> fixture.tasks().drainBackgroundTasks("close"));
                assertThrows(TimeoutException.class, () -> close.get(100, TimeUnit.MILLISECONDS));
                fixture.release().countDown();
                close.get(5, TimeUnit.SECONDS).requireComplete("close");
                assertEquals(0, fixture.sessions().activeLeases());
                verify(fixture.engine()).syncGenerationHistory();
            } finally {
                fixture.release().countDown();
            }
        }
    }

    @Test
    public void alreadyAdmittedSaveSurvivesConcurrentAdmissionClosure() throws Exception {
        Fixture fixture = fixture();
        try (ExecutorService io = fixture.io()) {
            try {
                assertTrue(EngineLifecycleTasks.run(fixture.engine(), "world_save_event", () -> {
                    fixture.tasks().closeBackgroundTaskAdmission();
                    when(fixture.engine().isClosing()).thenReturn(true);
                    assertTrue(fixture.engine().requestSave());
                }));
                assertTrue(fixture.entered().await(5, TimeUnit.SECONDS));
                assertFalse(fixture.tasks().scheduleTrackedTask(() -> {
                    throw new AssertionError("New background task entered after admission closed");
                }));
                fixture.release().countDown();
                fixture.tasks().drainBackgroundTasks("close").requireComplete("close");
            } finally {
                fixture.release().countDown();
            }
        }
    }

    @Test
    public void storageFailureLogsOriginalCauseAndFailsAnActiveShutdownDrain() throws Exception {
        Fixture fixture = fixture();
        IllegalStateException failure = new IllegalStateException("ownership storage write failed");
        fixture.failure().set(failure);
        AtomicReference<Thread> closeThread = new AtomicReference<>();
        try (ExecutorService io = fixture.io();
             ExecutorService closer = Executors.newSingleThreadExecutor()) {
            try {
                assertTrue(fixture.engine().requestSave());
                assertTrue(fixture.entered().await(5, TimeUnit.SECONDS));
                Future<EngineBackgroundTasks.BackgroundTaskDrain> close = closer.submit(() -> {
                    closeThread.set(Thread.currentThread());
                    return fixture.tasks().drainBackgroundTasks("close");
                });
                awaitDrainWaiter(closeThread);
                fixture.release().countDown();
                EngineBackgroundTasks.BackgroundTaskDrain drain = close.get(5, TimeUnit.SECONDS);
                assertNotNull(drain.failure());
                assertSame(failure, drain.failure().getCause());
                assertThrows(IllegalStateException.class, () -> drain.requireComplete("close"));
                io.submit(() -> {}).get(5, TimeUnit.SECONDS);
                assertTrue(logs.reported(failure));
            } finally {
                fixture.release().countDown();
            }
        }
    }

    @Test
    public void continuationRequiresAnActiveLifecycleLease() throws Exception {
        Fixture fixture = fixture();
        assertThrows(IllegalStateException.class,
                () -> fixture.tasks().scheduleAdmittedTask(fixture.engine(), () -> {}));
        fixture.sessions().sealAndAwait("close", 1_000L, true);
        when(fixture.engine().isClosing()).thenReturn(true);
        assertFalse(fixture.engine().requestSave());
    }

    private static Fixture fixture() throws Exception {
        IrisEngine engine = mock(IrisEngine.class);
        CountDownLatch entered = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        AtomicReference<Thread> flushThread = new AtomicReference<>();
        AtomicReference<IllegalStateException> failure = new AtomicReference<>();
        ExecutorService io = Executors.newSingleThreadExecutor();
        EngineBackgroundTasks tasks = new EngineBackgroundTasks(task -> io.submit(() -> {
            try (MockedStatic<NativeStructureOwnershipStore> storage = mockStatic(NativeStructureOwnershipStore.class)) {
                storage.when(() -> NativeStructureOwnershipStore.flush(engine)).thenAnswer(call -> {
                    flushThread.set(Thread.currentThread());
                    entered.countDown();
                    assertTrue(release.await(5, TimeUnit.SECONDS));
                    if (failure.get() != null) {
                        throw failure.get();
                    }
                    return null;
                });
                return task.call();
            }
        }));
        tasks.openBackgroundTaskAdmission();
        GenerationSessionManager sessions = new GenerationSessionManager(true);
        when(engine.getGenerationSessions()).thenReturn(sessions);
        when(engine.getGenerationSessionId()).thenAnswer(invocation -> sessions.currentSessionId());
        when(engine.getMantle()).thenReturn(mock(EngineMantle.class));
        when(engine.getWorldManager()).thenReturn(mock(EngineWorldManager.class));
        Field background = IrisEngine.class.getDeclaredField("backgroundTasks");
        background.setAccessible(true);
        background.set(engine, tasks);
        doCallRealMethod().when(engine).requestSave();
        return new Fixture(engine, tasks, sessions, entered, release, flushThread, failure, io);
    }

    private static void awaitDrainWaiter(AtomicReference<Thread> reference) {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        while (System.nanoTime() < deadline) {
            Thread thread = reference.get();
            if (thread != null && thread.getState() == Thread.State.TIMED_WAITING) {
                for (StackTraceElement frame : thread.getStackTrace()) {
                    if (frame.getClassName().equals(EngineBackgroundTasks.class.getName())
                            && frame.getMethodName().equals("drainBackgroundTasks")) {
                        return;
                    }
                }
            }
            LockSupport.parkNanos(TimeUnit.MILLISECONDS.toNanos(1));
        }
        throw new AssertionError("Shutdown did not wait for its ownership storage flush");
    }

    private record Fixture(IrisEngine engine, EngineBackgroundTasks tasks, GenerationSessionManager sessions,
                           CountDownLatch entered, CountDownLatch release, AtomicReference<Thread> flushThread,
                           AtomicReference<IllegalStateException> failure, ExecutorService io) {
    }
}
