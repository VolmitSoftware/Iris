package art.arcane.iris.modded;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.junit.Assume.assumeTrue;

/** The server is a thread that takes tasks at any time and ticks only when a test says so. */
public class ModdedSchedulerPausedServerTest {
    private static final long LONGER_THAN_A_PAUSE_MILLIS = 700L;

    private final ExecutorService server = Executors.newSingleThreadExecutor();
    private final ModdedScheduler scheduler = new ModdedScheduler();
    private Thread serverThread;

    @Before
    public void start() throws Exception {
        serverThread = server.submit(() -> {
            scheduler.reset(this::execute);
            return Thread.currentThread();
        }).get();
    }

    @After
    public void stop() throws Exception {
        if (!server.isShutdown()) {
            server.submit(scheduler::shutdown).get();
            server.shutdown();
        }
        assertTrue(server.awaitTermination(10L, TimeUnit.SECONDS));
    }

    @Test
    public void aPausedServerStillRunsTasksOnItsThread() throws Exception {
        tick();
        AtomicReference<Thread> ran = new AtomicReference<>();
        CountDownLatch done = new CountDownLatch(1);

        scheduler.global(() -> {
            ran.set(Thread.currentThread());
            done.countDown();
        });

        assertTrue(done.await(10L, TimeUnit.SECONDS));
        assertSame(serverThread, ran.get());
    }

    @Test
    public void aPausedServerRunsMoreThanOneRoundInOrder() throws Exception {
        tick();
        int count = 3_000;
        List<Integer> order = Collections.synchronizedList(new ArrayList<>());
        CountDownLatch done = new CountDownLatch(count);
        for (int index = 0; index < count; index++) {
            int task = index;
            scheduler.global(() -> {
                order.add(task);
                done.countDown();
            });
        }

        assertTrue(done.await(10L, TimeUnit.SECONDS));
        assertEquals(order.stream().sorted().toList(), order);
    }

    @Test
    public void tasksFromBeforeTheFirstTickWaitForIt() throws Exception {
        AtomicBoolean ran = new AtomicBoolean();
        scheduler.global(() -> ran.set(true));

        Thread.sleep(LONGER_THAN_A_PAUSE_MILLIS);
        assertFalse(ran.get());

        tick();
        assertTrue(ran.get());
    }

    @Test
    public void aTickingServerRunsTasksInItsTick() throws Exception {
        AtomicBoolean ticking = new AtomicBoolean();
        List<Boolean> inTick = Collections.synchronizedList(new ArrayList<>());
        long last = System.nanoTime();
        long longest = 0L;
        for (int round = 0; round < 30; round++) {
            server.submit(() -> {
                ticking.set(true);
                scheduler.drain();
                ticking.set(false);
            }).get();
            longest = Math.max(longest, System.nanoTime() - last);
            last = System.nanoTime();
            scheduler.global(() -> inTick.add(ticking.get()));
            Thread.sleep(20L);
        }

        assumeTrue("This computer was too busy to tick", longest < TimeUnit.MILLISECONDS.toNanos(200L));
        assertTrue(inTick.size() >= 29);
        assertTrue(inTick.subList(0, 29).stream().allMatch(Boolean::booleanValue));
    }

    @Test
    public void aStoppingServerRunsNothingThatIsStillQueued() throws Exception {
        tick();
        AtomicBoolean ran = new AtomicBoolean();
        server.submit(() -> {
            CompletableFuture.runAsync(() -> scheduler.global(() -> ran.set(true))).join();
            scheduler.serverStopping();
        }).get();

        Thread.sleep(LONGER_THAN_A_PAUSE_MILLIS);
        assertFalse(ran.get());
    }

    @Test
    public void aStoppedServerRunsNothing() throws Exception {
        tick();
        AtomicBoolean ran = new AtomicBoolean();
        server.submit(() -> {
            CompletableFuture.runAsync(() -> scheduler.global(() -> ran.set(true))).join();
            scheduler.shutdown();
        }).get();
        server.shutdown();

        Thread.sleep(LONGER_THAN_A_PAUSE_MILLIS);
        assertFalse(ran.get());
    }

    /** Minecraft's server runs a task on the caller's thread once it has stopped. */
    private void execute(Runnable task) {
        if (server.isShutdown()) {
            task.run();
        } else {
            server.execute(task);
        }
    }

    private void tick() throws Exception {
        server.submit(scheduler::drain).get();
    }
}
