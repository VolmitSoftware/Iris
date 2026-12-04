package art.arcane.iris.generation.runtime;

import art.arcane.iris.testsupport.Await;
import org.junit.Test;

import java.lang.ref.WeakReference;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

public class ScratchPoolTest {
    @Test
    public void sequentialBorrowersShareOneInstance() {
        AtomicInteger created = new AtomicInteger();
        ScratchPool<Lent> pool = new ScratchPool<>(() -> new Lent(created));
        Lent first = pool.borrow();
        pool.release(first);
        for (int index = 0; index < 1000; index++) {
            Lent next = pool.borrow();
            assertSame(first, next);
            pool.release(next);
        }
        assertEquals(1, created.get());
    }

    @Test(timeout = 20000)
    public void instancesFollowThePeakNumberHeldAtOnce() throws Exception {
        for (int concurrency : new int[]{1, 4, 12}) {
            AtomicInteger created = new AtomicInteger();
            ScratchPool<Lent> pool = new ScratchPool<>(() -> new Lent(created));
            List<Lent> held = new ArrayList<>();
            for (int round = 0; round < 5; round++) {
                runHolding(pool, concurrency, held);
            }
            assertEquals(concurrency, created.get());
            Lent sequential = pool.borrow();
            pool.release(sequential);
            assertEquals(concurrency, created.get());
        }
    }

    @Test(timeout = 30000)
    public void noInstanceIsLentToTwoHoldersAtOnce() throws Exception {
        int threads = 8;
        AtomicInteger created = new AtomicInteger();
        ScratchPool<Lent> pool = new ScratchPool<>(() -> new Lent(created));
        AtomicBoolean shared = new AtomicBoolean();
        ExecutorService executor = Executors.newFixedThreadPool(threads);
        try {
            List<Future<?>> workers = new ArrayList<>();
            CyclicBarrier start = new CyclicBarrier(threads);
            for (int thread = 0; thread < threads; thread++) {
                workers.add(executor.submit(() -> {
                    start.await();
                    for (int index = 0; index < 20000; index++) {
                        Lent lent = pool.borrow();
                        if (!lent.held.compareAndSet(false, true)) {
                            shared.set(true);
                        }
                        Thread.onSpinWait();
                        lent.held.set(false);
                        pool.release(lent);
                    }
                    return null;
                }));
            }
            for (Future<?> worker : workers) {
                worker.get(20, TimeUnit.SECONDS);
            }
        } finally {
            executor.shutdownNow();
        }
        assertFalse(shared.get());
    }

    @Test(timeout = 30000)
    public void idleInstancesBecomeCollectableOnceConcurrencyDrops() throws Exception {
        AtomicInteger created = new AtomicInteger();
        ScratchPool<Lent> pool = new ScratchPool<>(() -> new Lent(created));
        List<Lent> held = new ArrayList<>();
        runHolding(pool, 8, held);
        List<WeakReference<Lent>> idle = new ArrayList<>();
        for (Lent lent : held) {
            idle.add(new WeakReference<>(lent));
        }
        held.clear();
        Lent kept = pool.borrow();
        Await.until("idle scratch collected", Duration.ofSeconds(20L), () -> {
            System.gc();
            int alive = 0;
            for (WeakReference<Lent> reference : idle) {
                if (reference.get() != null) {
                    alive++;
                }
            }
            return alive == 1;
        });
        assertTrue(idle.stream().anyMatch(reference -> reference.get() == kept));
        pool.release(kept);
        assertSame(kept, pool.borrow());
    }

    private static void runHolding(ScratchPool<Lent> pool, int concurrency, List<Lent> held) throws Exception {
        CountDownLatch borrowed = new CountDownLatch(concurrency);
        CountDownLatch release = new CountDownLatch(1);
        List<Thread> threads = new ArrayList<>();
        List<Lent> lent = new ArrayList<>();
        for (int index = 0; index < concurrency; index++) {
            Thread thread = new Thread(() -> {
                Lent value = pool.borrow();
                synchronized (lent) {
                    lent.add(value);
                }
                borrowed.countDown();
                try {
                    release.await();
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                }
                pool.release(value);
            });
            threads.add(thread);
            thread.start();
        }
        assertTrue(borrowed.await(10, TimeUnit.SECONDS));
        synchronized (lent) {
            assertEquals(concurrency, lent.stream().distinct().count());
            held.clear();
            held.addAll(lent);
        }
        release.countDown();
        for (Thread thread : threads) {
            thread.join(10_000L);
        }
    }

    private static final class Lent {
        private final AtomicBoolean held = new AtomicBoolean();

        private Lent(AtomicInteger created) {
            created.incrementAndGet();
        }
    }
}
