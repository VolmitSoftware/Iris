package art.arcane.iris.world.pregen;

import art.arcane.iris.generation.memory.HeapHeadroomMonitor;
import org.junit.Test;

import java.util.Map;
import java.util.Random;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class PregenConcurrencyControllerTest {
    @Test
    public void firstPassesFitBothMemoryAndWorkerCount() {
        assertEquals(1, PregenConcurrencyController.initialPasses(32, 6L << 30));
        assertEquals(1, PregenConcurrencyController.initialPasses(4, 24L << 30));
        assertEquals(2, PregenConcurrencyController.initialPasses(16, 32L << 30));
        assertEquals(3, PregenConcurrencyController.initialPasses(32, 20L << 30));
        assertEquals(4, PregenConcurrencyController.initialPasses(128, 128L << 30));
    }

    private static final long MAX = 2_000L;
    private static final double GC_SHARE = 1D / 13D;

    @Test
    public void slowStartDoublesWhileTheRateRisesThenHalvesItsStepOnEveryReversal() {
        Harness harness = new Harness(1_000, 4);

        harness.window(1_000L, 0L);
        assertEquals(8, harness.controller.limit());
        harness.window(2_000L, 0L);
        assertEquals(16, harness.controller.limit());
        harness.window(1_500L, 0L);
        assertEquals(8, harness.controller.limit());
        harness.window(1_800L, 0L);
        assertEquals(4, harness.controller.limit());
        harness.window(1_400L, 0L);
        assertEquals(6, harness.controller.limit());
        harness.window(1_800L, 0L);
        assertEquals(8, harness.controller.limit());
        harness.window(1_400L, 0L);
        assertEquals(7, harness.controller.limit());
    }

    @Test
    public void theLimitSettlesAroundTheRatePeak() {
        Harness harness = new Harness(10_000, 1);
        int near = 0;
        for (int step = 0; step < 300; step++) {
            int limit = harness.controller.limit();
            if (step >= 100 && limit >= 30 && limit <= 50) {
                near++;
            }
            harness.window(Math.max(1L, 20_000L - (long) (limit - 40) * (limit - 40) * 10L), 0L);
        }
        assertTrue("near the peak in " + near + " of 200 windows", near >= 120);
    }

    @Test
    public void aWindowEndsOnceAsManyChunksCompletedAsTheLimitAllows() {
        Harness harness = new Harness(1_000, 8);
        harness.controller.onCollection(collection(0L, false));

        harness.interval(7, 0L);
        assertFalse(harness.controller.admits(8));
        harness.interval(0, 0L);
        assertEquals(8, harness.controller.limit());

        harness.interval(1, 0L);
        assertEquals(16, harness.controller.limit());
    }

    @Test
    public void aWindowSpansAtLeastTheGivenChunksEvenUnderASmallLimit() {
        Harness harness = new Harness(1_000, 2, 100, new AtomicInteger());
        harness.controller.onCollection(collection(0L, false));

        assertFalse(harness.controller.admits(2));
        harness.interval(60, 0L);
        harness.interval(39, 0L);
        assertEquals(2, harness.controller.limit());
        harness.interval(1, 0L);
        assertEquals(4, harness.controller.limit());
    }

    @Test
    public void aLimitThatWasNotTheBottleneckDoesNotGrow() {
        Harness harness = new Harness(1_000, 4);
        harness.controller.onCollection(collection(0L, false));

        assertTrue(harness.controller.admits(3));
        harness.interval(4, 0L);
        harness.interval(0, 0L);

        assertEquals(4, harness.controller.limit());
    }

    @Test
    public void risingCollectorTimeOverItsTargetStepsBack() {
        Harness harness = new Harness(1_000, 4);

        harness.window(1_000L, 0L);
        assertEquals(8, harness.controller.limit());
        harness.window(2_000L, 200L);
        assertEquals(4, harness.controller.limit());
        harness.window(1_500L, 100L);
        assertEquals(5, harness.controller.limit());
        harness.window(2_000L, 150L);
        assertEquals(4, harness.controller.limit());
    }

    @Test
    public void risingCollectorTimeStepsBackOnlyAfterTheLimitWasRaised() {
        Harness harness = new Harness(1_000, 4);

        harness.window(1_000L, 0L);
        assertEquals(8, harness.controller.limit());
        harness.window(1_000L, 0L);
        assertEquals(8, harness.controller.limit());
        harness.window(1_000L, 100L);
        assertEquals(8, harness.controller.limit());
        harness.window(1_000L, 200L);
        assertEquals(8, harness.controller.limit());
    }

    @Test
    public void collectorTimeThatRisesWithinItsOwnNoiseDoesNotStepBack() {
        Harness steady = new Harness(1_000, 4, 4_000, new AtomicInteger());
        steady.window(1_000L, 50L, 50L, 50L, 50L);
        assertEquals(8, steady.controller.limit());
        steady.window(2_000L, 100L, 100L);
        assertEquals(4, steady.controller.limit());

        Harness noisy = new Harness(1_000, 4, 4_000, new AtomicInteger());
        noisy.window(1_000L, 0L, 100L, 0L, 100L);
        assertEquals(8, noisy.controller.limit());
        noisy.window(2_000L, 0L, 200L);
        assertEquals(16, noisy.controller.limit());
    }

    @Test
    public void aStepBackNeverTakesMoreThanHalfTheLimit() {
        Harness harness = new Harness(1_000, 64);

        harness.window(1_000L, 0L);
        assertEquals(128, harness.controller.limit());
        harness.window(1_000L, 100L);
        assertEquals(64, harness.controller.limit());
        harness.window(2_000L, 0L);
        assertEquals(32, harness.controller.limit());
        harness.window(3_000L, 0L);
        assertEquals(16, harness.controller.limit());
    }

    @Test
    public void collectorTimeDoesNotStepBackBelowTheWorkerCount() {
        Harness harness = new Harness(1_000, 24, 1, 32, new AtomicInteger());

        harness.window(1_000L, 0L);
        assertEquals(48, harness.controller.limit());
        harness.window(2_000L, 100L);
        assertEquals(32, harness.controller.limit());
        harness.window(2_000L, 200L);
        assertEquals(32, harness.controller.limit());
        harness.window(2_000L, 300L);
        assertEquals(32, harness.controller.limit());
    }

    @Test
    public void aFullCollectionCutsBelowTheWorkerCount() {
        Harness harness = new Harness(1_000, 32, 1, 32, new AtomicInteger());

        harness.controller.onCollection(collection(0L, true));
        assertEquals(16, harness.controller.limit());
    }

    @Test
    public void aFullCollectionCutIsUndoneOnceTheChunksAdmittedBeforeItCompleted() {
        Harness harness = new Harness(1_000, 64, 1_024, new AtomicInteger());
        harness.controller.onCollection(exhausted(500L));
        assertEquals(32, harness.controller.limit());

        harness.interval(63, 0L);
        assertEquals(32, harness.controller.limit());
        harness.interval(1, 0L);
        assertEquals(64, harness.controller.limit());

        harness.window(1_024L, 0L);
        assertEquals("the climb goes on where the collection interrupted it", 128, harness.controller.limit());
    }

    @Test
    public void theLimitStaysCutWhileTheLiveSetIsOverTheSetpoint() {
        Harness harness = new Harness(1_000, 64, 1_024, new AtomicInteger());
        harness.controller.onCollection(exhausted(500L));
        harness.complete(64);

        harness.controller.onCollection(young(MAX + 1L));
        assertEquals(32, harness.controller.limit());
        harness.controller.onCollection(young(MAX));
        assertEquals(64, harness.controller.limit());
    }

    @Test
    public void aLimitTheHeapHoldsTooMuchForStillClimbsByMeasuredWindows() {
        Harness harness = new Harness(1_000, 64);
        harness.controller.onCollection(exhausted(500L));
        for (int second = 0; second < 2; second++) {
            assertEquals(32, harness.controller.limit());
            assertFalse(harness.controller.admits(32));
            harness.complete(64);
            harness.clock.addAndGet(1_000L);
            harness.controller.onCollection(young(MAX + 1L));
        }
        assertEquals(64, harness.controller.limit());
    }

    @Test
    public void fullCollectionsInARowRecoverOnceThePauseOfTheLastIsPaidOff() {
        Harness harness = new Harness(1_000, 64, 1_024, new AtomicInteger());
        harness.controller.onCollection(exhausted(100L));
        harness.complete(64);
        harness.controller.onCollection(exhausted(100L));
        assertEquals(16, harness.controller.limit());

        harness.interval(32, 0L);
        assertEquals("the pause is paid off after 1.3 s", 16, harness.controller.limit());
        harness.interval(0, 0L);
        assertEquals(32, harness.controller.limit());
        harness.interval(0, 0L);
        assertEquals(64, harness.controller.limit());
    }

    @Test
    public void aFullCollectionAtTheRecoveredLimitKeepsItDownUntilItsPauseIsPaidOff() {
        Harness harness = new Harness(1_000, 64, 1_024, new AtomicInteger());
        harness.controller.onCollection(exhausted(1_000L));
        harness.interval(64, 0L);
        assertEquals(64, harness.controller.limit());
        harness.controller.onCollection(exhausted(1_000L));
        assertEquals(32, harness.controller.limit());

        for (int second = 0; second < 12; second++) {
            harness.interval(64, 0L);
            assertEquals(32, harness.controller.limit());
        }
        harness.interval(64, 0L);
        assertEquals(64, harness.controller.limit());
    }

    @Test
    public void aFullCollectionSomebodyAskedForLeavesTheLimit() {
        Harness harness = new Harness(1_000, 64);

        harness.controller.onCollection(new HeapHeadroomMonitor.Collection(100L, MAX, MAX, 0L, 0L, 1_000L, true, 100L, true,
                "Heap Dump Initiated GC"));
        assertEquals(64, harness.controller.limit());
    }

    @Test
    public void spacedFullCollectionsNeverHoldTheLimitDownForLong() {
        Harness harness = new Harness(1_000, 64, 1_024, new AtomicInteger());
        for (int collection = 0; collection < 10; collection++) {
            harness.clock.addAndGet(14_000L);
            harness.controller.onCollection(exhausted(1_000L));
            assertEquals(32, harness.controller.limit());
            harness.interval(64, 0L);
            assertEquals(64, harness.controller.limit());
        }
    }

    @Test
    public void aRateWithinItsOwnNoiseHoldsTheLimitNearWhereItSettled() {
        Harness harness = new Harness(10_000, 64, 3_500, new AtomicInteger());
        Random random = new Random(7L);
        int lowest = Integer.MAX_VALUE;
        int highest = 0;
        for (int window = 0; window < 200; window++) {
            harness.noisyWindow(1_000L, 300L, random);
            lowest = Math.min(lowest, harness.controller.limit());
            highest = Math.max(highest, harness.controller.limit());
        }
        assertTrue("wandered between " + lowest + " and " + highest, lowest >= 32 && highest <= 256);
    }

    @Test
    public void aLowLimitClimbsBackFasterThanOneChunkPerWindow() {
        Harness harness = new Harness(10_000, 1);
        harness.window(1_000L, 0L);
        harness.window(2_000L, 0L);
        harness.window(4_000L, 0L);
        harness.window(8_000L, 0L);
        harness.window(16_000L, 0L);
        harness.window(32_000L, 0L);
        harness.window(64_000L, 0L);
        harness.window(128_000L, 0L);
        for (int step = 0; step < 40; step++) {
            int limit = harness.controller.limit();
            harness.window(1_000_000L / (Math.abs(limit - 4) + 1L), 0L);
        }
        assertTrue("settled at " + harness.controller.limit(), harness.controller.limit() <= 8);

        int windows = 0;
        while (harness.controller.limit() < 200 && windows < 40) {
            harness.window(harness.controller.limit() * 100L, 0L);
            windows++;
        }
        assertTrue("took " + windows + " windows", windows <= 20);
    }

    @Test
    public void aFullCollectionHalvesOnceUntilTheChunksAdmittedBeforeItHaveCompleted() {
        AtomicInteger changes = new AtomicInteger();
        Harness harness = new Harness(1_000, 16, changes);

        harness.controller.onCollection(collection(0L, true));
        assertEquals(8, harness.controller.limit());
        harness.complete(15);
        harness.controller.onCollection(collection(0L, true));
        assertEquals(8, harness.controller.limit());
        harness.complete(1);
        harness.controller.onCollection(collection(0L, true));
        assertEquals(4, harness.controller.limit());
        assertEquals(2, changes.get());
    }

    @Test
    public void neverExceedsTheCeilingNorDropsBelowOne() {
        Harness harness = new Harness(3, 1);
        for (long rate = 1L; rate < 10L; rate++) {
            harness.window(rate * 100L, 0L);
            assertTrue(harness.controller.limit() <= 3);
        }
        assertEquals(3, harness.controller.limit());

        for (int step = 0; step < 4; step++) {
            harness.complete(harness.controller.limit());
            harness.controller.onCollection(collection(0L, true));
        }
        assertEquals(1, harness.controller.limit());
    }

    @Test
    public void collectorTimeTargetComesFromGcTimeRatio() {
        assertEquals(1D / 13D, PregenConcurrencyController.gcTimeShare(Map.of("GCTimeRatio", "12")::get), 1.0E-12D);
        assertEquals(1D / 100D, PregenConcurrencyController.gcTimeShare(Map.of("GCTimeRatio", "99")::get), 1.0E-12D);
        assertEquals(1D, PregenConcurrencyController.gcTimeShare(Map.<String, String>of()::get), 0D);
    }

    @Test
    public void admissionStopsAtTheLimit() {
        Harness harness = new Harness(16, 2);

        assertTrue(harness.controller.admits(1));
        assertFalse(harness.controller.admits(2));
    }

    private static HeapHeadroomMonitor.Collection collection(long pauseMillis, boolean full) {
        return new HeapHeadroomMonitor.Collection(100L, MAX, MAX, 0L, 0L, pauseMillis, full, 100L, full,
                full ? "G1 Compaction Pause" : "G1 Evacuation Pause");
    }

    private static HeapHeadroomMonitor.Collection exhausted(long pauseMillis) {
        return collection(pauseMillis, true);
    }

    private static HeapHeadroomMonitor.Collection young(long cycleLiveBytes) {
        return new HeapHeadroomMonitor.Collection(cycleLiveBytes, MAX, MAX, 0L, 0L, 0L, false, cycleLiveBytes, false,
                "G1 Evacuation Pause");
    }

    private static final class Harness {
        private final AtomicLong clock = new AtomicLong();
        private final PregenConcurrencyController controller;

        private Harness(int ceiling, int initial) {
            this(ceiling, initial, new AtomicInteger());
        }

        private Harness(int ceiling, int initial, AtomicInteger changes) {
            this(ceiling, initial, 1, changes);
        }

        private Harness(int ceiling, int initial, int windowChunks, AtomicInteger changes) {
            this(ceiling, initial, windowChunks, 1, changes);
        }

        private Harness(int ceiling, int initial, int windowChunks, int workerThreads, AtomicInteger changes) {
            this.controller = new PregenConcurrencyController(ceiling, initial, windowChunks, workerThreads, GC_SHARE, clock::get,
                    changes::incrementAndGet);
        }

        private void complete(int chunks) {
            for (int chunk = 0; chunk < chunks; chunk++) {
                controller.chunkCompleted();
            }
        }

        /**
         * Lets the last change settle, then measures one saturated second that completes {@code chunks} chunks and
         * spends {@code pauseMillis} of it in collector pauses.
         */
        private void window(long chunks, long pauseMillis) {
            window(chunks, new long[]{pauseMillis});
        }

        /**
         * Like {@link #window(long, long)}, with one second for each of the pause times.
         */
        private void window(long chunksPerSecond, long... pauseMillis) {
            complete(controller.limit() * 2);
            controller.onCollection(collection(0L, false));
            assertFalse(controller.admits(controller.limit()));
            for (long pause : pauseMillis) {
                interval((int) chunksPerSecond, pause);
            }
        }

        /**
         * Lets the last change settle, then measures four saturated seconds whose rates scatter around
         * {@code chunksPerSecond}.
         */
        private void noisyWindow(long chunksPerSecond, long spread, Random random) {
            complete(controller.limit() * 2);
            controller.onCollection(collection(0L, false));
            assertFalse(controller.admits(controller.limit()));
            for (int second = 0; second < 4; second++) {
                interval((int) (chunksPerSecond + (long) ((random.nextDouble() * 2D - 1D) * spread)), 0L);
            }
        }

        private void interval(int chunks, long pauseMillis) {
            clock.addAndGet(1_000L);
            complete(chunks);
            controller.onCollection(collection(pauseMillis, false));
        }
    }
}
