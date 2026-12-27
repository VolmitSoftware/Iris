package art.arcane.iris.generation.runtime;

import art.arcane.iris.testsupport.Await;
import art.arcane.iris.testsupport.PlatformBinding;
import art.arcane.iris.generation.concurrent.MultiBurst;
import art.arcane.iris.generation.context.ChunkContext;
import art.arcane.iris.configuration.IrisSettings;
import org.junit.AfterClass;
import org.junit.BeforeClass;
import org.junit.ClassRule;
import org.junit.Test;

import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.CALLS_REAL_METHODS;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

public class EngineModeBurstAroundTest {
    @ClassRule
    public static final PlatformBinding PLATFORM = PlatformBinding.mockPlatform();

    private static IrisSettings previousSettings;

    @BeforeClass
    public static void bindPlatform() {
        previousSettings = IrisSettings.settings;
        IrisSettings.settings = new IrisSettings();
    }

    @AfterClass
    public static void unbindPlatform() {
        IrisSettings.settings = previousSettings;
    }

    private static void await(CountDownLatch latch) {
        try {
            assertTrue(latch.await(10, TimeUnit.SECONDS));
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(interrupted);
        }
    }

    private static EngineMode mode() {
        Engine engine = mock(Engine.class);
        when(engine.burst()).thenReturn(MultiBurst.burst);
        EngineMode mode = mock(EngineMode.class, CALLS_REAL_METHODS);
        when(mode.getEngine()).thenReturn(engine);
        return mode;
    }

    @Test
    public void multicoreRunsTheInlineStageHereAndTheOthersOnThePoolBeforeReturning() {
        EngineMode mode = mode();
        ChunkContext context = mock(ChunkContext.class);
        Thread caller = Thread.currentThread();
        Set<Thread> parallelThreads = ConcurrentHashMap.newKeySet();
        List<String> completed = new CopyOnWriteArrayList<>();
        CountDownLatch parallelStarted = new CountDownLatch(1);
        EngineStage inline = (x, z, blocks, biomes, multicore, ctx) -> {
            assertTrue(multicore);
            assertEquals(caller, Thread.currentThread());
            await(parallelStarted);
            completed.add("inline");
        };
        EngineStage first = (x, z, blocks, biomes, multicore, ctx) -> {
            parallelStarted.countDown();
            parallelThreads.add(Thread.currentThread());
            completed.add("first");
        };
        EngineStage second = (x, z, blocks, biomes, multicore, ctx) -> {
            parallelThreads.add(Thread.currentThread());
            completed.add("second");
        };

        mode.burstAround(inline, first, second).generate(0, 0, null, null, true, context);

        assertEquals(3, completed.size());
        assertTrue(completed.containsAll(List.of("inline", "first", "second")));
        assertFalse(parallelThreads.contains(caller));
    }

    @Test(timeout = 20000)
    public void theCallerRunsTheParallelStagesWhenEveryWorkerIsBusy() {
        int parallelism = 2;
        MultiBurst capped = new MultiBurst("Burst Around Busy Pool", () -> parallelism);
        CountDownLatch release = new CountDownLatch(1);
        AtomicInteger blocked = new AtomicInteger();
        try {
            for (int index = 0; index < parallelism; index++) {
                capped.execute(() -> {
                    blocked.incrementAndGet();
                    await(release);
                });
            }
            Await.until("every worker blocked", () -> blocked.get() == parallelism);
            Engine engine = mock(Engine.class);
            when(engine.burst()).thenReturn(capped);
            EngineMode mode = mock(EngineMode.class, CALLS_REAL_METHODS);
            when(mode.getEngine()).thenReturn(engine);
            Thread caller = Thread.currentThread();
            Set<Thread> parallelThreads = ConcurrentHashMap.newKeySet();
            EngineStage inline = (x, z, blocks, biomes, multicore, ctx) -> {
            };
            EngineStage first = (x, z, blocks, biomes, multicore, ctx) -> parallelThreads.add(Thread.currentThread());

            mode.burstAround(inline, first).generate(0, 0, null, null, true, mock(ChunkContext.class));

            assertEquals(Set.of(caller), parallelThreads);
        } finally {
            release.countDown();
            capped.shutdownNow();
        }
    }

    @Test
    public void withoutMulticoreEveryStageRunsOnTheCallerParallelOnesFirst() {
        EngineMode mode = mode();
        ChunkContext context = mock(ChunkContext.class);
        Thread caller = Thread.currentThread();
        List<String> order = new CopyOnWriteArrayList<>();
        EngineStage inline = (x, z, blocks, biomes, multicore, ctx) -> {
            assertEquals(caller, Thread.currentThread());
            order.add("inline");
        };
        EngineStage first = (x, z, blocks, biomes, multicore, ctx) -> {
            assertEquals(caller, Thread.currentThread());
            order.add("first");
        };

        mode.burstAround(inline, first).generate(0, 0, null, null, false, context);

        assertEquals(List.of("first", "inline"), order);
    }

    @Test
    public void aParallelFailureSurfacesOnceTheInlineStageFinished() {
        EngineMode mode = mode();
        ChunkContext context = mock(ChunkContext.class);
        AtomicInteger running = new AtomicInteger();
        CountDownLatch failingStarted = new CountDownLatch(1);
        EngineStage inline = (x, z, blocks, biomes, multicore, ctx) -> {
            running.incrementAndGet();
            await(failingStarted);
            running.decrementAndGet();
        };
        EngineStage failing = (x, z, blocks, biomes, multicore, ctx) -> {
            failingStarted.countDown();
            throw new IllegalStateException("boom");
        };

        IllegalStateException failure = org.junit.Assert.assertThrows(IllegalStateException.class,
                () -> mode.burstAround(inline, failing).generate(0, 0, null, null, true, context));

        assertEquals("boom", failure.getMessage());
        assertEquals(0, running.get());
    }
}
