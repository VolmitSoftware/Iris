package art.arcane.iris.generation.concurrent;

import art.arcane.iris.testsupport.Await;
import org.junit.Test;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class GenerationCoresTest {
    private final AtomicInteger workers = new AtomicInteger();
    private final AtomicBoolean worker = new AtomicBoolean();
    private final AtomicLong nanos = new AtomicLong(TimeUnit.DAYS.toNanos(3L));

    @Test
    public void aCoreIsFreeUntilGeneratingThreadsAndWorkersFillThemAll() {
        GenerationCores cores = cores(3);
        assertTrue(cores.hasFree());
        try (GenerationCores.Scope here = cores.generating()) {
            workers.set(1);
            assertTrue(cores.hasFree());
            workers.set(2);
            assertFalse(cores.hasFree());
        }
    }

    @Test
    public void everyThreadCountsOnce() throws Exception {
        GenerationCores cores = cores(2);
        try (GenerationCores.Scope here = cores.generating();
             GenerationCores.Scope nested = cores.generating()) {
            assertNotNull(here);
            assertNull(nested);
            assertTrue(cores.hasFree());
            boolean other = CompletableFuture.supplyAsync(() -> {
                try (GenerationCores.Scope there = cores.generating()) {
                    return cores.hasFree();
                }
            }).get();
            assertFalse(other);
        }
    }

    @Test
    public void aThreadBetweenTwoChunksKeepsItsCore() {
        GenerationCores cores = cores(1);
        for (int chunk = 0; chunk < 100; chunk++) {
            try (GenerationCores.Scope here = cores.generating()) {
                pass(chunk);
            }
            pass(66L);
            assertFalse(cores.hasFree());
        }
        pass(200L);
        assertTrue(cores.hasFree());
    }

    @Test
    public void threadsThatTakeTurnsCountOnceEach() throws Exception {
        GenerationCores cores = cores(2);
        for (int chunk = 0; chunk < 50; chunk++) {
            generateOnce(cores);
            assertTrue(cores.hasFree());
            pass(20L);
        }
        Thread other = new Thread(() -> generateOnce(cores));
        other.start();
        other.join();
        assertFalse(cores.hasFree());
    }

    @Test(timeout = 10000)
    public void aLongWaitGivesTheCoreAway() throws Exception {
        GenerationCores cores = cores(1);
        CountDownLatch latch = new CountDownLatch(1);
        AtomicBoolean taken = new AtomicBoolean();
        Thread generator = new Thread(() -> {
            try (GenerationCores.Scope here = cores.generating()) {
                cores.await(latch);
                taken.set(!cores.hasFree());
            } catch (InterruptedException interruption) {
                Thread.currentThread().interrupt();
            }
        });
        generator.start();
        Await.until("the core is free", () -> cores.hasFree() && generator.getState() == Thread.State.WAITING);
        latch.countDown();
        generator.join();
        assertTrue(taken.get());
    }

    @Test
    public void aThreadThatDoesNotGenerateHasNoCoreToGiveAway() throws Exception {
        GenerationCores cores = cores(1);
        workers.set(1);
        CountDownLatch latch = new CountDownLatch(1);
        Thread other = new Thread(() -> {
            try {
                cores.await(latch);
            } catch (InterruptedException interruption) {
                Thread.currentThread().interrupt();
            }
        });
        other.start();
        other.join(50L);
        assertTrue(other.isAlive());
        assertFalse(cores.hasFree());
        latch.countDown();
        other.join();
    }

    @Test
    public void awaitEndsWithTheLatchOrTheTime() throws Exception {
        GenerationCores cores = cores(1);
        CountDownLatch latch = new CountDownLatch(1);
        try (GenerationCores.Scope here = cores.generating()) {
            assertFalse(cores.await(latch, 1L));
            assertFalse(cores.await(latch, 10L));
            latch.countDown();
            assertTrue(cores.await(latch, 1L));
        }
    }

    @Test
    public void aWorkerIsCountedByItsPool() {
        GenerationCores cores = cores(1);
        worker.set(true);
        try (GenerationCores.Scope here = cores.generating()) {
            assertNull(here);
            assertTrue(cores.hasFree());
        }
    }

    private static void generateOnce(GenerationCores cores) {
        try (GenerationCores.Scope here = cores.generating()) {
            assertNotNull(here);
        }
    }

    private void pass(long millis) {
        nanos.addAndGet(TimeUnit.MILLISECONDS.toNanos(millis));
    }

    private GenerationCores cores(int count) {
        return new GenerationCores(count, workers::get, worker::get, nanos::get);
    }
}
