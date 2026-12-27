package art.arcane.iris.generation.runtime;

import org.junit.Test;

import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public final class GenerationMeterTest {
    private final AtomicLong clock = new AtomicLong(1_000L);
    private final GenerationMeter meter = new GenerationMeter(clock::get);

    @Test
    public void nothingIsMeasuredUnlessTheProcessAsksForIt() {
        assertNull(GenerationMeter.stage(GenerationMeter.Stage.CAVES, 1, 2));
        assertNull(GenerationMeter.part(GenerationMeter.Stage.OBJECTS, "tree"));
        try (GenerationMeter.Section ignored = GenerationMeter.stage(GenerationMeter.Stage.CAVES, 1, 2)) {
            clock.addAndGet(5L);
        }
        assertTrue(meter.take().chunks().isEmpty());
    }

    @Test
    public void aStageDoesNotContainTheStagesInsideIt() {
        try (GenerationMeter.Section objects = meter.open(GenerationMeter.Stage.OBJECTS, 3, -4)) {
            clock.addAndGet(10L);
            try (GenerationMeter.Section height = meter.open(GenerationMeter.Stage.HEIGHT, 5, 6)) {
                clock.addAndGet(100L);
            }
            clock.addAndGet(1L);
        }

        GenerationMeter.Reading reading = meter.take();

        assertEquals(11L, reading.nanos(3, -4, GenerationMeter.Stage.OBJECTS));
        assertEquals(100L, reading.nanos(5, 6, GenerationMeter.Stage.HEIGHT));
        assertEquals(0L, reading.nanos(3, -4, GenerationMeter.Stage.HEIGHT));
        assertEquals(0L, reading.nanos(9, 9, GenerationMeter.Stage.HEIGHT));
    }

    @Test
    public void aPartCountsForItsChunkAndUnderItsName() {
        try (GenerationMeter.Section objects = meter.open(GenerationMeter.Stage.OBJECTS, 0, 0)) {
            clock.addAndGet(2L);
            for (int tree = 0; tree < 3; tree++) {
                try (GenerationMeter.Section part = meter.openPart(GenerationMeter.Stage.OBJECTS, "trees/oak")) {
                    clock.addAndGet(20L);
                    try (GenerationMeter.Section height = meter.open(GenerationMeter.Stage.HEIGHT, 1, 0)) {
                        clock.addAndGet(500L);
                    }
                    clock.addAndGet(5L);
                }
            }
        }

        GenerationMeter.Reading reading = meter.take();

        assertEquals(77L, reading.nanos(0, 0, GenerationMeter.Stage.OBJECTS));
        assertEquals(Map.of(new GenerationMeter.Part(GenerationMeter.Stage.OBJECTS, "trees/oak"), new GenerationMeter.Cost(75L, 3L)),
                reading.parts());
    }

    @Test
    public void sharesNameTheLargestKindOfWorkFirst() {
        assertEquals("", meter.take().shares());
        try (GenerationMeter.Section water = meter.open(GenerationMeter.Stage.WATER, 0, 0)) {
            clock.addAndGet(30L);
        }
        try (GenerationMeter.Section plans = meter.openShared(GenerationMeter.Stage.WATER_PLANS, "a region")) {
            clock.addAndGet(20L);
        }
        try (GenerationMeter.Section caves = meter.open(GenerationMeter.Stage.CAVES, 0, 0)) {
            clock.addAndGet(40L);
        }
        try (GenerationMeter.Section loading = meter.openShared(GenerationMeter.Stage.LOADING, "")) {
            clock.addAndGet(10L);
        }

        assertEquals("Water 50%, Caves 40%, Loading 10%", meter.take().shares());
    }

    @Test
    public void aPartOutsideOfAStageIsNotCounted() {
        assertNull(meter.openPart(GenerationMeter.Stage.OBJECTS, "trees/oak"));
        assertTrue(meter.take().parts().isEmpty());
    }

    @Test
    public void aStageThatDidNotRunIsNotAStageThatTookNoTime() {
        try (GenerationMeter.Section caves = meter.open(GenerationMeter.Stage.CAVES, 0, 0)) {
            clock.addAndGet(0L);
        }

        GenerationMeter.Reading reading = meter.take();

        assertTrue(reading.ran(0, 0, GenerationMeter.Stage.CAVES));
        assertFalse(reading.ran(0, 0, GenerationMeter.Stage.HEIGHT));
        assertFalse(reading.ran(1, 0, GenerationMeter.Stage.CAVES));
        assertEquals(0L, reading.nanos(0, 0, GenerationMeter.Stage.HEIGHT));
    }

    @Test
    public void sharedWorkCountsForNoChunk() {
        try (GenerationMeter.Section objects = meter.open(GenerationMeter.Stage.OBJECTS, 0, 0)) {
            clock.addAndGet(3L);
            try (GenerationMeter.Section loading = meter.openShared(GenerationMeter.Stage.LOADING, "")) {
                clock.addAndGet(400L);
                assertNull(meter.openPart(GenerationMeter.Stage.OBJECTS, "trees/oak"));
            }
        }

        GenerationMeter.Reading reading = meter.take();

        assertEquals(3L, reading.nanos(0, 0, GenerationMeter.Stage.OBJECTS));
        assertEquals(Map.of(new GenerationMeter.Part(GenerationMeter.Stage.LOADING, ""), new GenerationMeter.Cost(400L, 1L)), reading.parts());
    }

    @Test
    public void aPlanCountsForItsOwnChunkAndRemembersItsReach() {
        for (int reach : new int[]{4, 9}) {
            try (GenerationMeter.Section plan = meter.openPlan(GenerationMeter.Stage.STRUCTURE_PLANS, 7, 8, reach)) {
                clock.addAndGet(30L);
            }
        }

        GenerationMeter.Reading reading = meter.take();

        assertEquals(60L, reading.nanos(7, 8, GenerationMeter.Stage.STRUCTURE_PLANS));
        assertEquals(Map.of(new GenerationMeter.Plan(GenerationMeter.Stage.STRUCTURE_PLANS, new GenerationMeter.Chunk(7, 8)), 9), reading.plans());
    }

    @Test
    public void workDoneByAnotherThreadCountsForWhoAskedForIt() throws InterruptedException {
        GenerationMeter shared = new GenerationMeter(GenerationMeterTest::perThread);
        try (GenerationMeter.Section window = shared.openShared(GenerationMeter.Stage.WATER_PLANS, "window")) {
            Thread helper = new Thread(shared.carry(() -> TICKS.get()[0] += 60L));
            helper.start();
            helper.join();
            TICKS.get()[0] += 5L;
        }

        assertEquals(Map.of(new GenerationMeter.Part(GenerationMeter.Stage.WATER_PLANS, "window"), new GenerationMeter.Cost(65L, 1L)),
                shared.take().parts());
    }

    @Test
    public void aSectionThatFailsStillEnds() {
        try (GenerationMeter.Section caves = meter.open(GenerationMeter.Stage.CAVES, 0, 0)) {
            clock.addAndGet(7L);
            throw new IllegalStateException("broken");
        } catch (IllegalStateException expected) {
            clock.addAndGet(1_000L);
        }

        assertEquals(7L, meter.take().nanos(0, 0, GenerationMeter.Stage.CAVES));
    }

    @Test
    public void everyThreadCountsForTheSameChunk() throws InterruptedException {
        GenerationMeter shared = new GenerationMeter(GenerationMeterTest::perThread);
        Thread[] threads = new Thread[4];
        for (int i = 0; i < threads.length; i++) {
            threads[i] = new Thread(() -> {
                try (GenerationMeter.Section caves = shared.open(GenerationMeter.Stage.CAVES, 2, 2)) {
                    TICKS.get()[0] += 25L;
                }
            });
            threads[i].start();
        }
        for (Thread thread : threads) {
            thread.join();
        }

        assertEquals(100L, shared.take().nanos(2, 2, GenerationMeter.Stage.CAVES));
    }

    @Test
    public void takingAReadingStartsTheNextOne() {
        try (GenerationMeter.Section caves = meter.open(GenerationMeter.Stage.CAVES, 0, 0)) {
            clock.addAndGet(7L);
        }
        meter.take();
        assertTrue(meter.take().chunks().isEmpty());
    }

    private static final ThreadLocal<long[]> TICKS = ThreadLocal.withInitial(() -> new long[1]);

    private static long perThread() {
        return TICKS.get()[0];
    }
}
