package art.arcane.iris.generation.concurrent;

import art.arcane.iris.testsupport.Await;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ForkJoinPool;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

public class GenerationBurstTest {
    @Test(timeout = 20000)
    public void managedWaitsNeverGrowThePoolPastItsParallelism() throws Exception {
        int parallelism = 3;
        ForkJoinPool pool = pool(parallelism);
        CompletableFuture<Void> gate = new CompletableFuture<>();
        AtomicInteger blocked = new AtomicInteger();
        List<Future<?>> waiters = new ArrayList<>();
        try {
            for (int index = 0; index < parallelism * 4; index++) {
                waiters.add(pool.submit(() -> {
                    blocked.incrementAndGet();
                    gate.join();
                    return null;
                }));
            }
            Await.until("every worker blocked", () -> blocked.get() == parallelism);
            Thread.sleep(200L);
            assertEquals(parallelism, blocked.get());
            assertEquals(parallelism, pool.getPoolSize());
            gate.complete(null);
            for (Future<?> waiter : waiters) {
                waiter.get(5, TimeUnit.SECONDS);
            }
            assertEquals(parallelism * 4, blocked.get());
            assertTrue(pool.getPoolSize() <= parallelism);
        } finally {
            gate.complete(null);
            MultiBurst.close(pool);
        }
    }

    @Test(timeout = 20000)
    public void theDefaultPoolAddsAWorkerForEveryJoinThatWouldLeaveNoneRunnable() throws Exception {
        int parallelism = 3;
        int tasks = parallelism * 4;
        ForkJoinPool pool = new ForkJoinPool(parallelism, ForkJoinPool.defaultForkJoinWorkerThreadFactory, null, true);
        CompletableFuture<Void> gate = new CompletableFuture<>();
        AtomicInteger blocked = new AtomicInteger();
        try {
            for (int index = 0; index < tasks; index++) {
                pool.execute(() -> {
                    blocked.incrementAndGet();
                    gate.join();
                });
            }
            Await.until("every task blocked", () -> blocked.get() == tasks);
            assertTrue(pool.getPoolSize() >= tasks);
        } finally {
            gate.complete(null);
            MultiBurst.close(pool);
        }
    }

    @Test(timeout = 20000)
    public void raisedParallelismMovesTheCeilingWithIt() throws Exception {
        ForkJoinPool pool = pool(2);
        CountDownLatch release = new CountDownLatch(1);
        AtomicInteger blocked = new AtomicInteger();
        List<Future<?>> waiters = new ArrayList<>();
        try {
            pool.setParallelism(5);
            for (int index = 0; index < 12; index++) {
                waiters.add(pool.submit(() -> {
                    blocked.incrementAndGet();
                    ForkJoinPool.managedBlock(new ForkJoinPool.ManagedBlocker() {
                        @Override
                        public boolean block() throws InterruptedException {
                            release.await();
                            return true;
                        }

                        @Override
                        public boolean isReleasable() {
                            return release.getCount() == 0;
                        }
                    });
                    return null;
                }));
            }
            Await.until("every raised worker blocked", () -> blocked.get() == 5);
            Thread.sleep(200L);
            assertEquals(5, blocked.get());
            assertEquals(5, pool.getPoolSize());
            release.countDown();
            for (Future<?> waiter : waiters) {
                waiter.get(5, TimeUnit.SECONDS);
            }
        } finally {
            release.countDown();
            MultiBurst.close(pool);
        }
    }

    @Test(timeout = 20000)
    public void aClaimRunsOnTheWaiterWhenEveryWorkerIsBusy() throws Exception {
        int parallelism = 2;
        MultiBurst burst = new MultiBurst.GenerationBurst("Generation Claim Test", () -> parallelism);
        CountDownLatch release = new CountDownLatch(1);
        AtomicInteger blocked = new AtomicInteger();
        AtomicReference<Thread> ranOn = new AtomicReference<>();
        try {
            for (int index = 0; index < parallelism; index++) {
                burst.execute(() -> {
                    blocked.incrementAndGet();
                    try {
                        release.await();
                    } catch (InterruptedException interrupted) {
                        Thread.currentThread().interrupt();
                    }
                });
            }
            Await.until("every worker blocked", () -> blocked.get() == parallelism);

            MultiBurst.Claim claim = burst.claim(() -> ranOn.set(Thread.currentThread()));
            claim.join();

            assertSame(Thread.currentThread(), ranOn.get());
        } finally {
            release.countDown();
            burst.shutdownNow();
        }
    }

    @Test(timeout = 20000)
    public void aClaimAWorkerStartedIsAwaitedNotRunAgain() throws Exception {
        MultiBurst burst = new MultiBurst.GenerationBurst("Generation Claim Test", () -> 2);
        CountDownLatch started = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        AtomicInteger runs = new AtomicInteger();
        try {
            MultiBurst.Claim claim = burst.claim(() -> {
                runs.incrementAndGet();
                started.countDown();
                try {
                    release.await();
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                }
            });
            assertTrue(started.await(5, TimeUnit.SECONDS));
            CompletableFuture<Void> joined = CompletableFuture.runAsync(claim::join);
            release.countDown();
            joined.get(5, TimeUnit.SECONDS);

            assertEquals(1, runs.get());
        } finally {
            release.countDown();
            burst.shutdownNow();
        }
    }

    @Test(timeout = 20000)
    public void aClaimRethrowsTheWorkFailure() {
        MultiBurst burst = new MultiBurst.GenerationBurst("Generation Claim Test", () -> 1);
        IllegalStateException failure = new IllegalStateException("claimed work failed");
        try {
            MultiBurst.Claim claim = burst.claim(() -> {
                throw failure;
            });
            CompletionException thrown = assertThrows(CompletionException.class, claim::join);
            assertSame(failure, thrown.getCause());
        } finally {
            burst.shutdownNow();
        }
    }

    private static ForkJoinPool pool(int parallelism) {
        MultiBurst.GenerationBurst burst = new MultiBurst.GenerationBurst("Generation Burst Test", () -> parallelism);
        return burst.createPool(parallelism, ForkJoinPool.defaultForkJoinWorkerThreadFactory, null);
    }
}
