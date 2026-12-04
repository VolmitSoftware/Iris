package art.arcane.iris.generation.memory;

import org.junit.Test;

import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class HeapSetpointTest {
    private static final long MAX = 4L << 30;

    @Test
    public void g1KeepsItsEvacuationReserveFree() {
        HeapSetpoint setpoint = HeapSetpoint.derive(flags(Map.of(
                "UseG1GC", "true",
                "InitiatingHeapOccupancyPercent", "15",
                "G1ReservePercent", "20")), MAX, 0);

        assertEquals(HeapSetpoint.Collector.G1, setpoint.collector());
        assertEquals(0.80D, setpoint.fraction(), 1.0E-12D);
        assertFalse(setpoint.overridden());
        assertEquals((long) Math.floor(MAX * 0.80D), setpoint.bytes(MAX));
    }

    @Test
    public void g1AlsoKeepsTheMinimumYoungGenerationWhenItIsReadable() {
        HeapSetpoint setpoint = HeapSetpoint.derive(flags(Map.of(
                "UseG1GC", "true",
                "G1ReservePercent", "20",
                "G1NewSizePercent", "30")), MAX, 0);

        assertEquals(0.50D, setpoint.fraction(), 1.0E-12D);
    }

    @Test
    public void g1KeepsSurvivorSpaceAndOneCycleOfPromotionFree() {
        HeapSetpoint setpoint = HeapSetpoint.derive(flags(Map.of(
                "UseG1GC", "true",
                "G1ReservePercent", "20",
                "SurvivorRatio", "8",
                "TargetSurvivorRatio", "50")), MAX, 0);
        long survived = 64L << 20;
        long promoted = 300L << 20;

        assertEquals(2D, setpoint.survivorBytesPerSurvivedByte(), 0D);
        assertEquals((long) Math.floor(MAX * 0.80D) - survived * 2L - promoted, setpoint.bytes(MAX, survived, promoted));
        assertEquals(setpoint.bytes(MAX), setpoint.bytes(MAX, 0L, 0L));
        assertEquals(0L, setpoint.bytes(MAX, MAX, 0L));
    }

    @Test
    public void anOverrideOrAnUnsizedSurvivorSpaceReservesNothingMore() {
        Map<String, String> sized = Map.of(
                "UseG1GC", "true",
                "G1ReservePercent", "20",
                "SurvivorRatio", "8",
                "TargetSurvivorRatio", "50");
        HeapSetpoint overridden = HeapSetpoint.derive(flags(sized), MAX, 60);
        HeapSetpoint unsized = HeapSetpoint.derive(flags(Map.of("UseG1GC", "true", "G1ReservePercent", "20", "SurvivorRatio", "8")), MAX, 0);
        HeapSetpoint parallel = HeapSetpoint.derive(flags(Map.of(
                "UseParallelGC", "true", "NewRatio", "2", "SurvivorRatio", "8", "TargetSurvivorRatio", "50")), MAX, 0);

        assertEquals(overridden.bytes(MAX), overridden.bytes(MAX, 64L << 20, 300L << 20));
        assertEquals(unsized.bytes(MAX), unsized.bytes(MAX, 64L << 20, 300L << 20));
        assertEquals(parallel.bytes(MAX), parallel.bytes(MAX, 64L << 20, 300L << 20));
    }

    @Test
    public void generationalCollectorsUseTheOldGenerationShare() {
        HeapSetpoint parallel = HeapSetpoint.derive(flags(Map.of("UseParallelGC", "true", "NewRatio", "2")), MAX, 0);
        HeapSetpoint serial = HeapSetpoint.derive(flags(Map.of("UseSerialGC", "true", "NewRatio", "3")), MAX, 0);

        assertEquals(HeapSetpoint.Collector.PARALLEL, parallel.collector());
        assertEquals(2D / 3D, parallel.fraction(), 1.0E-12D);
        assertEquals(0.75D, serial.fraction(), 1.0E-12D);
    }

    @Test
    public void concurrentCollectorsUseTheSoftMaximumWhenItIsBelowTheHeap() {
        HeapSetpoint z = HeapSetpoint.derive(flags(Map.of(
                "UseZGC", "true",
                "SoftMaxHeapSize", Long.toString(MAX / 10L * 9L),
                "MinHeapFreeRatio", "40")), MAX, 0);

        assertEquals(HeapSetpoint.Collector.Z, z.collector());
        assertEquals(0.9D, z.fraction(), 1.0E-6D);
    }

    @Test
    public void withoutASoftMaximumTheMinimumFreeRatioDecides() {
        HeapSetpoint shenandoah = HeapSetpoint.derive(flags(Map.of(
                "UseShenandoahGC", "true",
                "SoftMaxHeapSize", Long.toString(MAX),
                "MinHeapFreeRatio", "40")), MAX, 0);

        assertEquals(HeapSetpoint.Collector.SHENANDOAH, shenandoah.collector());
        assertEquals(0.6D, shenandoah.fraction(), 1.0E-12D);
    }

    @Test
    public void unreadableFlagsFallBackToTheWholeHeap() {
        HeapSetpoint unknown = HeapSetpoint.derive(flags(Map.of()), MAX, 0);

        assertEquals(HeapSetpoint.Collector.OTHER, unknown.collector());
        assertEquals(1D, unknown.fraction(), 0D);
    }

    @Test
    public void configuredOverrideWinsOverTheCollector() {
        HeapSetpoint setpoint = HeapSetpoint.derive(flags(Map.of(
                "UseG1GC", "true",
                "G1ReservePercent", "10")), MAX, 60);

        assertEquals(0.6D, setpoint.fraction(), 0D);
        assertTrue(setpoint.overridden());
        assertEquals(HeapSetpoint.Collector.G1, setpoint.collector());
    }

    @Test
    public void runningJvmYieldsAUsableSetpoint() {
        HeapSetpoint setpoint = HeapSetpoint.derive(HeapSetpoint.hotspot(), Runtime.getRuntime().maxMemory(), 0);

        assertTrue(setpoint.fraction() > 0D && setpoint.fraction() <= 1D);
    }

    static HeapSetpoint.VmOptions flags(Map<String, String> values) {
        return values::get;
    }
}
