package art.arcane.iris.generation.runtime;

import org.junit.Test;

import java.lang.reflect.Field;
import java.util.concurrent.TimeoutException;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

public class IrisEngineLifecycleGateTest {
    @Test
    public void studioSessionSealDoesNotMeanWorldShutdown() throws Exception {
        EngineLifecycle lifecycle = lifecycle();
        IrisEngine engine = engine(lifecycle);
        lifecycle.beginHotload();

        assertTrue(engine.isClosing());
        assertFalse(engine.isShuttingDown());

        lifecycle.beginShutdown();
        assertTrue(engine.isShuttingDown());
        lifecycle.markClosed();
        assertTrue(engine.isShuttingDown());

        EngineLifecycle failed = lifecycle();
        failed.fail();
        assertTrue(engine(failed).isShuttingDown());
    }

    @Test
    public void closedWorldRejectsNavigationRegardlessOfLifecyclePublication() throws Exception {
        EngineLifecycle lifecycle = lifecycle();
        IrisEngine engine = engine(lifecycle);
        lifecycle.resume();
        lifecycle.markReleasedAfterFailedConstruction();

        assertTrue(engine.isShuttingDown());
    }

    private static EngineLifecycle lifecycle() {
        return new EngineLifecycle(mock(GenerationSessionManager.class), mock(EngineBackgroundTasks.class),
                new EngineRuntimeRegistry(null));
    }

    private static IrisEngine engine(EngineLifecycle lifecycle) throws ReflectiveOperationException {
        IrisEngine engine = mock(IrisEngine.class);
        when(engine.isShuttingDown()).thenCallRealMethod();
        when(engine.isClosing()).thenCallRealMethod();
        Field field = IrisEngine.class.getDeclaredField("lifecycle");
        field.setAccessible(true);
        field.set(engine, lifecycle);
        return engine;
    }

    @Test
    public void incompleteBackgroundDrainBlocksResourceRelease() {
        EngineBackgroundTasks.BackgroundTaskDrain drain = new EngineBackgroundTasks.BackgroundTaskDrain(
                new TimeoutException("still running"), false);

        assertFalse(drain.allowsResourceRelease());
    }

    @Test
    public void completedFailedTaskAllowsSafeResourceRelease() {
        EngineBackgroundTasks.BackgroundTaskDrain drain = new EngineBackgroundTasks.BackgroundTaskDrain(
                new IllegalStateException("completed exceptionally"), true);

        assertTrue(drain.allowsResourceRelease());
    }
}
