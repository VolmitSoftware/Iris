package art.arcane.iris.generation.mantle;

import art.arcane.iris.configuration.IrisSettings;
import art.arcane.iris.generation.concurrent.MultiBurst;
import org.junit.AfterClass;
import org.junit.BeforeClass;
import org.junit.Test;

import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertThrows;

public class CaveDensityTasksTest {
    private static IrisSettings previousSettings;

    @BeforeClass
    public static void bindSettings() {
        previousSettings = IrisSettings.settings;
        IrisSettings.settings = new IrisSettings();
    }

    @AfterClass
    public static void unbindSettings() {
        IrisSettings.settings = previousSettings;
    }

    @Test
    public void anIdlePoolTakesPartsOfItsWorkers() throws Exception {
        assertEquals(0, CaveDensityTasks.workers());
        for (MultiBurst pool : List.of(MultiBurst.burst, MultiBurst.hydrology)) {
            assertEquals(pool.parallelism(), (int) pool.submit(CaveDensityTasks::workers).get(5L, TimeUnit.SECONDS));
        }
    }

    @Test(timeout = 20_000L)
    public void planningTakesNoWorkerOfTheGenerationPool() throws Exception {
        Set<Boolean> planners = ConcurrentHashMap.newKeySet();
        CountDownLatch together = new CountDownLatch(2);
        Runnable part = () -> {
            planners.add(MultiBurst.hydrology.ownsCurrentThread());
            together.countDown();
            try {
                together.await();
            } catch (InterruptedException interruption) {
                Thread.currentThread().interrupt();
            }
        };
        MultiBurst.hydrology.submit(() -> CaveDensityTasks.run(List.of(part, part))).get(10L, TimeUnit.SECONDS);
        assertEquals(Set.of(true), planners);
    }

    @Test
    public void aFailingPartIsThrownOnceTheOthersAreDone() throws Exception {
        AtomicInteger completed = new AtomicInteger();
        IllegalStateException failure = new IllegalStateException("density failure");

        MultiBurst.burst.submit(() -> {
            IllegalStateException thrown = assertThrows(IllegalStateException.class, () -> CaveDensityTasks.run(List.of(() -> {
                throw failure;
            }, completed::incrementAndGet, completed::incrementAndGet)));
            assertSame(failure, thrown);
            assertEquals(2, completed.get());
        }).get(5L, TimeUnit.SECONDS);
    }
}
