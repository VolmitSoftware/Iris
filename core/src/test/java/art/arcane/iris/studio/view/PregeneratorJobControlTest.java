package art.arcane.iris.studio.view;

import art.arcane.iris.world.pregen.IrisPregenerator;
import art.arcane.iris.world.pregen.PregenRates;
import art.arcane.volmlib.util.format.MemoryMonitor;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.lang.reflect.Field;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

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
        MemoryMonitor monitor = mock(MemoryMonitor.class);
        when(pregenerator.getRates()).thenReturn(new PregenRates(0D, 0D, 0D, 0D));
        set("id", "current");
        set("monitor", monitor);
        set("worker", worker);
        set("pregenerator", pregenerator);
        set("stopRequested", new AtomicBoolean());
        set("bounds", new PregenRenderSnapshot.Bounds(0, 0, 0, 0));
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
}
