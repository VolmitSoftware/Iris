package art.arcane.iris.world.task;

import art.arcane.iris.spi.IrisPlatform;
import art.arcane.iris.spi.IrisPlatforms;
import art.arcane.iris.spi.PlatformScheduler;
import art.arcane.iris.testsupport.PlatformLeakGuard;
import org.junit.After;
import org.junit.Before;
import org.junit.ClassRule;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.withSettings;

public class SchedulingBackendSelectionTest {
    @ClassRule
    public static final PlatformLeakGuard PLATFORM_GUARD = PlatformLeakGuard.clean();

    @Before
    public void clearPlatform() {
        IrisPlatforms.unbind();
    }

    @After
    public void cleanup() {
        Scheduling.cancelTrackedRepeatingTasks();
        IrisPlatforms.unbind();
    }

    @Test
    public void schedulerWithItsOwnBackendDecidesWhetherWorkIsAccepted() {
        PlatformScheduler scheduler = mock(PlatformScheduler.class, withSettings().extraInterfaces(SchedulingBackend.class));
        SchedulingBackend backend = (SchedulingBackend) scheduler;
        bind(scheduler);

        assertFalse(Scheduling.canSchedule());
        assertEquals(TaskScheduler.NOT_SCHEDULED, Scheduling.repeatAsync(() -> {
        }, 1));
        Scheduling.runOnServerThread(() -> {
        });
        verify(backend, never()).runOnServerThread(any(Runnable.class));

        when(backend.acceptsTasks()).thenReturn(true);
        Runnable task = () -> {
        };
        Scheduling.runOnServerThread(task);

        verify(backend).runOnServerThread(task);
        verify(scheduler, never()).global(any(Runnable.class));
    }

    @Test
    public void plainPlatformSchedulerRunsTheRepeaterOnItsDelayedQueue() {
        PlatformScheduler scheduler = mock(PlatformScheduler.class);
        bind(scheduler);

        assertTrue(Scheduling.canSchedule());
        int taskId = Scheduling.repeatAsync(() -> {
        }, 1);

        assertNotEquals(TaskScheduler.NOT_SCHEDULED, taskId);
        verify(scheduler).laterGlobal(any(Runnable.class), eq(1));
    }

    @Test
    public void noBoundPlatformAcceptsNothing() {
        assertFalse(Scheduling.canSchedule());
        assertFalse(Scheduling.isRegionized());
        assertFalse(Scheduling.isPrimaryThread());
        assertFalse(Scheduling.runGlobal(() -> {
        }));
        assertTrue(Scheduling.completeOnServerThread(() -> {
        }).isCompletedExceptionally());
    }

    private static void bind(PlatformScheduler scheduler) {
        IrisPlatform platform = mock(IrisPlatform.class);
        when(platform.platformName()).thenReturn("neoforge");
        when(platform.scheduler()).thenReturn(scheduler);
        IrisPlatforms.bind(platform);
    }
}
