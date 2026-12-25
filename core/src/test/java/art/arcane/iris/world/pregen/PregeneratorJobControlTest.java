package art.arcane.iris.world.pregen;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.lang.reflect.Field;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.CALLS_REAL_METHODS;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

public class PregeneratorJobControlTest {
    private final PregeneratorJob job = mock(PregeneratorJob.class, CALLS_REAL_METHODS);
    private final IrisPregenerator pregenerator = mock(IrisPregenerator.class);
    private final CountDownLatch release = new CountDownLatch(1);
    private AtomicReference<PregeneratorJob> instance;
    private PregeneratorJob previous;
    private Thread worker;

    @Before
    @SuppressWarnings("unchecked")
    public void publishJob() throws Exception {
        worker = new Thread(() -> {
            while (release.getCount() > 0) {
                try {
                    release.await();
                } catch (InterruptedException stopping) {
                    return;
                }
            }
        }, "Pregen control test");
        when(pregenerator.getRates()).thenReturn(new PregenRates(7D, 12D, 18D, 24D));
        set("id", "current");
        set("worker", worker);
        set("pregenerator", pregenerator);
        set("stopRequested", new AtomicBoolean());
        set("stopSignal", new CountDownLatch(1));
        set("onProgress", List.of());
        set("apiPhases", new PregenPhaseTracker());
        Field field = PregeneratorJob.class.getDeclaredField("instance");
        field.setAccessible(true);
        instance = (AtomicReference<PregeneratorJob>) field.get(null);
        previous = instance.getAndSet(job);
        worker.start();
    }

    @After
    public void restoreJob() throws Exception {
        release.countDown();
        worker.join(5_000L);
        instance.set(previous);
    }

    private void set(String name, Object value) throws Exception {
        Field field = PregeneratorJob.class.getDeclaredField(name);
        field.setAccessible(true);
        field.set(job, value);
    }

    @Test
    public void anotherJobIdNeverTouchesTheRunningJob() {
        for (PregeneratorJob.Control action : PregeneratorJob.Control.values()) {
            assertFalse(PregeneratorJob.control("finished", action));
            assertFalse(PregeneratorJob.control(null, action));
        }
        verify(pregenerator, never()).pause();
        verify(pregenerator, never()).resume();
        verify(pregenerator, never()).close();
        assertFalse(job.stopping());
    }

    @Test
    public void repeatedPauseStaysPaused() {
        assertTrue(PregeneratorJob.control("current", PregeneratorJob.Control.PAUSE));
        when(pregenerator.paused()).thenReturn(true);
        assertTrue(PregeneratorJob.control("current", PregeneratorJob.Control.PAUSE));
        verify(pregenerator, times(1)).pause();
        verify(pregenerator, never()).resume();
        assertTrue(PregeneratorJob.control("current", PregeneratorJob.Control.RESUME));
        verify(pregenerator, times(1)).resume();
    }

    @Test
    public void cancelStopsOnceAndRefusesLaterPauses() throws Exception {
        assertTrue(PregeneratorJob.control("current", PregeneratorJob.Control.CANCEL));
        assertTrue(job.stopping());
        worker.join(5_000L);
        verify(pregenerator, times(1)).close();
        assertFalse(PregeneratorJob.control("current", PregeneratorJob.Control.PAUSE));
        assertFalse(PregeneratorJob.control("current", PregeneratorJob.Control.RESUME));
        verify(pregenerator, never()).pause();
    }

    @Test
    public void finishedJobRefusesToPause() throws Exception {
        set("finished", true);
        assertFalse(PregeneratorJob.pauseResume());
        assertFalse(PregeneratorJob.control("current", PregeneratorJob.Control.PAUSE));
        verify(pregenerator, never()).pause();
    }

    @Test
    public void snapshotPublishesAllRatesAndTheFailedCountTogether() {
        when(pregenerator.getFailedChunks()).thenReturn(2L);
        job.onTick(12D, 720D, 1D, 0.5D, 5L, 10L, 3L, 1000L, 2500L, "Async", true);
        PregeneratorJob.PregenProgress progress = PregeneratorJob.progressSnapshot();
        assertEquals(12D, progress.chunksPerSecond(), 0D);
        assertEquals(7D, progress.overallChunksPerSecond(), 0D);
        assertEquals(18D, progress.thirtySecondChunksPerSecond(), 0D);
        assertEquals(24D, progress.sixtySecondChunksPerSecond(), 0D);
        assertEquals(50D, progress.percent(), 0D);
        assertEquals(2L, progress.failed());
    }
}
