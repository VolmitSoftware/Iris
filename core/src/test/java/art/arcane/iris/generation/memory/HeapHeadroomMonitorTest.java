package art.arcane.iris.generation.memory;

import org.junit.Test;

import java.lang.management.MemoryUsage;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class HeapHeadroomMonitorTest {
    private static final long MIB = 1L << 20;
    private static final long MAX = 4_096L * MIB;
    private static final Set<String> POOLS = Set.of("G1 Eden Space", "G1 Survivor Space", "G1 Old Gen");
    private static final Set<String> OLD = Set.of("G1 Old Gen");

    @Test
    public void liveSetIsTheHeapLeftAfterACollection() {
        HeapHeadroomMonitor monitor = g1Monitor(100L * MIB);

        HeapHeadroomMonitor.Collection collection = monitor.record("G1 Young Generation", "G1 Evacuation Pause",
                usage(1_500L, 20L, 1_200L, 64L), usage(0L, 40L, 1_260L, 64L), MAX, 0L);

        assertEquals(1_300L * MIB, collection.liveBytes());
        assertEquals(1_300L * MIB, monitor.liveSetBytes());
        assertEquals((long) Math.floor(MAX * 0.45D), monitor.setpointBytes());
        assertEquals(monitor.setpointBytes() - 1_300L * MIB, monitor.headroomBytes());
        assertFalse(collection.full());
    }

    @Test
    public void nonHeapPoolsDoNotCount() {
        HeapHeadroomMonitor monitor = g1Monitor(0L);

        HeapHeadroomMonitor.Collection collection = monitor.record("G1 Young Generation", "G1 Evacuation Pause",
                usage(10L, 0L, 0L, 900L), usage(0L, 0L, 5L, 900L), MAX, 0L);

        assertEquals(5L * MIB, collection.liveBytes());
    }

    @Test
    public void allocationAccumulatesBetweenCollections() {
        HeapHeadroomMonitor monitor = g1Monitor(100L * MIB);

        monitor.record("G1 Young Generation", "G1 Evacuation Pause", usage(500L, 0L, 100L, 0L), usage(0L, 10L, 120L, 0L), MAX, 0L);
        HeapHeadroomMonitor.Collection second = monitor.record("G1 Young Generation", "G1 Evacuation Pause",
                usage(700L, 10L, 120L, 0L), usage(0L, 10L, 150L, 0L), MAX, 0L);

        assertEquals(500L * MIB + 700L * MIB, second.allocatedBytes());
        assertEquals(second.allocatedBytes(), monitor.allocatedBytes());
    }

    @Test
    public void theCollectorsFullCollectionIsPressureEvenUnderTheSetpoint() {
        HeapHeadroomMonitor monitor = g1Monitor(0L);

        HeapHeadroomMonitor.Collection full = monitor.record("G1 Old Generation", "Allocation Failure",
                usage(100L, 0L, 3_000L, 0L), usage(0L, 0L, 800L, 0L), MAX, 0L);
        HeapHeadroomMonitor.Collection stall = monitor.record("ZGC Major Cycles", "Allocation Stall",
                usage(0L, 0L, 800L, 0L), usage(0L, 0L, 800L, 0L), MAX, 0L);

        assertTrue(full.full());
        assertTrue(stall.full());
        assertTrue(full.headroomBytes() > 0L);
    }

    @Test
    public void aFullCollectionOnRequestOrForClassMetadataDoesNotMeanTheHeapRanOut() {
        HeapHeadroomMonitor monitor = g1Monitor(0L);
        for (String cause : List.of("System.gc()", "Heap Inspection Initiated GC", "Heap Dump Initiated GC", "Diagnostic Command",
                "Metadata GC Clear Soft References")) {
            HeapHeadroomMonitor.Collection asked = fullCollection(monitor, cause);
            assertTrue(cause, asked.full());
            assertFalse(cause, asked.heapExhausted());
        }

        assertTrue(fullCollection(monitor, "G1 Compaction Pause").heapExhausted());
        assertTrue(fullCollection(monitor, "G1 Humongous Allocation").heapExhausted());
        assertTrue(fullCollection(monitor, null).heapExhausted());
        assertFalse(concurrent(monitor, 800L).heapExhausted());
    }

    @Test
    public void pressureRisesFromTheSetpointToTheWholeHeap() {
        HeapHeadroomMonitor monitor = g1Monitor(0L);
        long setpointMib = monitor.setpointBytes() / MIB;

        monitor.record("G1 Young Generation", "", usage(0L, 0L, setpointMib, 0L), usage(0L, 0L, setpointMib - 1L, 0L), MAX, 0L);
        assertEquals(0D, monitor.pressure(), 0D);
        long halfway = setpointMib + (4_096L - setpointMib) / 2L;
        monitor.record("G1 Young Generation", "", usage(0L, 0L, halfway, 0L), usage(0L, 0L, halfway, 0L), MAX, 0L);
        assertEquals(0.5D, monitor.pressure(), 0.01D);
        monitor.record("G1 Young Generation", "", usage(0L, 0L, 4_096L, 0L), usage(0L, 0L, 4_096L, 0L), MAX, 0L);
        assertEquals(1D, monitor.pressure(), 0D);
    }

    @Test
    public void listenersHearEveryCollectionAndOverridesMoveTheSetpoint() {
        HeapHeadroomMonitor monitor = g1Monitor(0L);
        List<HeapHeadroomMonitor.Collection> heard = new ArrayList<>();
        HeapHeadroomMonitor.Listener listener = heard::add;
        monitor.addListener(listener);

        monitor.record("G1 Young Generation", "", usage(0L, 0L, 10L, 0L), usage(0L, 0L, 10L, 0L), MAX, 0L);
        monitor.override(50);
        HeapHeadroomMonitor.Collection overridden = monitor.record("G1 Young Generation", "",
                usage(0L, 0L, 10L, 0L), usage(0L, 0L, 10L, 0L), MAX, 0L);
        monitor.removeListener(listener);
        monitor.record("G1 Young Generation", "", usage(0L, 0L, 10L, 0L), usage(0L, 0L, 10L, 0L), MAX, 0L);

        assertEquals(2, heard.size());
        assertEquals(MAX / 2L, overridden.setpointBytes());
    }

    @Test
    public void aFailingListenerDoesNotStopTheOthers() {
        HeapHeadroomMonitor monitor = g1Monitor(0L);
        List<HeapHeadroomMonitor.Collection> heard = new ArrayList<>();
        monitor.addListener(collection -> {
            throw new IllegalStateException("listener failure");
        });
        monitor.addListener(heard::add);

        monitor.record("G1 Young Generation", "", usage(0L, 0L, 10L, 0L), usage(0L, 0L, 10L, 0L), MAX, 0L);

        assertEquals(1, heard.size());
    }

    @Test
    public void youngCollectionsMeasureSurvivorsPlusPromotionAndTheSetpointKeepsTheirSurvivorSpace() {
        HeapHeadroomMonitor monitor = new HeapHeadroomMonitor(HeapSetpointTest.flags(Map.of(
                "UseG1GC", "true",
                "G1ReservePercent", "20",
                "SurvivorRatio", "8",
                "TargetSurvivorRatio", "50")), POOLS, OLD, 0L, MAX, 0);

        HeapHeadroomMonitor.Collection first = monitor.record("G1 Young Generation", "G1 Evacuation Pause",
                usage(800L, 20L, 1_000L, 0L), usage(0L, 30L, 1_010L, 0L), MAX, 40L);
        HeapHeadroomMonitor.Collection mixed = monitor.record("G1 Young Generation", "G1 Evacuation Pause",
                usage(800L, 30L, 1_010L, 0L), usage(0L, 20L, 900L, 0L), MAX, 60L);

        assertEquals(40L * MIB, first.survivedBytes());
        assertEquals(40L, first.pauseMillis());
        assertEquals((long) Math.floor(MAX * 0.80D) - 40L * MIB * 2L, first.setpointBytes());
        assertEquals(30L * MIB, mixed.survivedBytes());
        assertEquals((long) Math.floor(MAX * 0.80D) - 30L * MIB * 2L, monitor.setpointBytes());
    }

    @Test
    public void eachMarkingCycleMeasuresWhatItsYoungCollectionsPromoted() {
        HeapHeadroomMonitor monitor = new HeapHeadroomMonitor(HeapSetpointTest.flags(Map.of(
                "UseG1GC", "true",
                "G1ReservePercent", "20",
                "TargetSurvivorRatio", "50")), POOLS, OLD, 0L, MAX, 0);

        monitor.record("G1 Concurrent GC", "G1 Remark", usage(0L, 0L, 900L, 0L), usage(0L, 0L, 900L, 0L), MAX, 0L);
        assertEquals(0L, monitor.promotedPerCycleBytes());
        monitor.record("G1 Young Generation", "G1 Evacuation Pause", usage(800L, 0L, 1_000L, 0L), usage(0L, 0L, 1_100L, 0L), MAX, 0L);
        monitor.record("G1 Young Generation", "G1 Evacuation Pause", usage(800L, 0L, 1_100L, 0L), usage(0L, 0L, 1_300L, 0L), MAX, 0L);
        monitor.record("G1 Concurrent GC", "G1 Cleanup", usage(0L, 0L, 1_300L, 0L), usage(0L, 0L, 1_000L, 0L), MAX, 0L);
        assertEquals(300L * MIB, monitor.promotedPerCycleBytes());
        monitor.record("G1 Concurrent GC", "G1 Remark", usage(0L, 0L, 1_000L, 0L), usage(0L, 0L, 1_000L, 0L), MAX, 0L);
        assertEquals(300L * MIB, monitor.promotedPerCycleBytes());

        monitor.record("G1 Young Generation", "G1 Evacuation Pause", usage(800L, 0L, 1_000L, 0L), usage(0L, 0L, 1_100L, 0L), MAX, 0L);
        monitor.record("G1 Old Generation", "G1 Compaction Pause", usage(0L, 0L, 3_000L, 0L), usage(0L, 0L, 800L, 0L), MAX, 0L);
        assertEquals(200L * MIB, monitor.promotedPerCycleBytes());
        assertEquals((long) Math.floor(MAX * 0.80D) - monitor.survivedBytes() * 2L - 200L * MIB, monitor.setpointBytes());
    }

    @Test
    public void g1ReportsAMarkingCycleAsTwoPausesSoOnlyTheSecondEndsIt() {
        HeapHeadroomMonitor monitor = g1Monitor(0L);

        young(monitor, 1_000L, 1_100L);
        assertFalse(concurrent(monitor, 1_200L).cycleEnded());
        young(monitor, 1_100L, 1_150L);
        assertTrue(concurrent(monitor, 1_300L).cycleEnded());
        assertEquals(150L * MIB, monitor.promotedPerCycleBytes());
    }

    @Test
    public void aFullCollectionAbortsTheMarkingCycleItInterrupts() {
        HeapHeadroomMonitor monitor = g1Monitor(0L);

        young(monitor, 1_000L, 1_100L);
        concurrent(monitor, 1_200L);
        monitor.record("G1 Old Generation", "G1 Compaction Pause", usage(0L, 0L, 3_000L, 0L), usage(0L, 0L, 1_300L, 0L), MAX, 0L);

        assertFalse(concurrent(monitor, 1_400L).cycleEnded());
        assertTrue(concurrent(monitor, 1_400L).cycleEnded());
    }

    @Test
    public void cycleLiveIsTheLowestHeapOverTheLastFinishedMarkingCycleAndTheCurrentOne() {
        HeapHeadroomMonitor monitor = g1Monitor(0L);

        assertEquals(1_100L * MIB, young(monitor, 1_000L, 1_100L).cycleLiveBytes());
        young(monitor, 1_100L, 1_400L);
        concurrent(monitor, 1_400L);
        assertEquals(1_100L * MIB, concurrent(monitor, 1_400L).cycleLiveBytes());

        young(monitor, 1_400L, 1_200L);
        concurrent(monitor, 1_500L);
        concurrent(monitor, 1_500L);
        assertEquals(1_200L * MIB, young(monitor, 1_500L, 1_600L).cycleLiveBytes());

        HeapHeadroomMonitor.Collection full = monitor.record("G1 Old Generation", "G1 Compaction Pause",
                usage(0L, 0L, 3_000L, 0L), usage(0L, 0L, 1_300L, 0L), MAX, 0L);
        assertEquals(1_300L * MIB, full.cycleLiveBytes());
    }

    @Test
    public void collectorsWithSeparatePauseReportsKeepTheLiveSetOfTheirLastCycle() {
        HeapHeadroomMonitor monitor = new HeapHeadroomMonitor(HeapSetpointTest.flags(Map.of("UseZGC", "true")),
                POOLS, OLD, 0L, MAX, 0);

        HeapHeadroomMonitor.Collection cycle = monitor.record("ZGC Major Cycles", "Allocation Rate",
                usage(0L, 0L, 2_000L, 0L), usage(0L, 0L, 1_500L, 0L), MAX, 0L);
        HeapHeadroomMonitor.Collection pause = monitor.record("ZGC Major Pauses", "Allocation Rate",
                usage(0L, 0L, 0L, 0L), usage(0L, 0L, 0L, 0L), MAX, 2L);

        assertTrue(cycle.cycleEnded());
        assertFalse(pause.cycleEnded());
        assertEquals(1_500L * MIB, pause.liveBytes());
        assertEquals(1_500L * MIB, pause.cycleLiveBytes());
        assertEquals(2_000L * MIB, pause.allocatedBytes());
        assertEquals(2L, pause.pauseMillis());
        assertFalse(monitor.record("ZGC Minor Cycles", "Allocation Rate",
                usage(0L, 0L, 1_900L, 0L), usage(0L, 0L, 1_700L, 0L), MAX, 0L).cycleEnded());
    }

    @Test
    public void fullAndConcurrentCollectionsDoNotResampleSurvivors() {
        HeapHeadroomMonitor monitor = g1Monitor(0L);

        monitor.record("G1 Young Generation", "G1 Evacuation Pause", usage(800L, 0L, 1_000L, 0L), usage(0L, 30L, 1_010L, 0L), MAX, 0L);
        monitor.record("G1 Concurrent GC", "G1 Remark", usage(100L, 30L, 1_500L, 0L), usage(100L, 30L, 1_400L, 0L), MAX, 0L);
        monitor.record("G1 Old Generation", "G1 Compaction Pause", usage(900L, 30L, 2_000L, 0L), usage(0L, 0L, 1_200L, 0L), MAX, 0L);

        assertEquals(40L * MIB, monitor.survivedBytes());
    }

    private static HeapHeadroomMonitor.Collection fullCollection(HeapHeadroomMonitor monitor, String cause) {
        return monitor.record("G1 Old Generation", cause, usage(100L, 0L, 3_000L, 0L), usage(0L, 0L, 800L, 0L), MAX, 0L);
    }

    private static HeapHeadroomMonitor.Collection young(HeapHeadroomMonitor monitor, long oldBeforeMib, long oldAfterMib) {
        return monitor.record("G1 Young Generation", "G1 Evacuation Pause",
                usage(800L, 0L, oldBeforeMib, 0L), usage(0L, 0L, oldAfterMib, 0L), MAX, 0L);
    }

    private static HeapHeadroomMonitor.Collection concurrent(HeapHeadroomMonitor monitor, long oldMib) {
        return monitor.record("G1 Concurrent GC", "No GC", usage(0L, 0L, oldMib, 0L), usage(0L, 0L, oldMib, 0L), MAX, 0L);
    }

    static HeapHeadroomMonitor g1Monitor(long initialLive) {
        return new HeapHeadroomMonitor(HeapSetpointTest.flags(Map.of(
                "UseG1GC", "true",
                "G1ReservePercent", "55")), POOLS, OLD, initialLive, MAX, 0);
    }

    private static Map<String, MemoryUsage> usage(long edenMib, long survivorMib, long oldMib, long metaspaceMib) {
        return Map.of(
                "G1 Eden Space", new MemoryUsage(0L, edenMib * MIB, edenMib * MIB, -1L),
                "G1 Survivor Space", new MemoryUsage(0L, survivorMib * MIB, survivorMib * MIB, -1L),
                "G1 Old Gen", new MemoryUsage(0L, oldMib * MIB, oldMib * MIB, MAX),
                "Metaspace", new MemoryUsage(0L, metaspaceMib * MIB, metaspaceMib * MIB, -1L));
    }
}
