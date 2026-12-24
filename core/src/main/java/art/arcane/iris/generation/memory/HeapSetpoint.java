package art.arcane.iris.generation.memory;

import com.sun.management.HotSpotDiagnosticMXBean;
import com.sun.management.VMOption;

import java.lang.management.ManagementFactory;
import java.util.Set;

/**
 * How full the heap may be after a collection before Iris treats the live set as pressure: the share of the heap the
 * collector can keep live while still holding the free space it needs to copy into. Under G1 two more measured
 * amounts stay free: the survivor space each young collection copies into, and the bytes promoted during a marking
 * cycle, which sit in the old generation as garbage until the mixed collections after that cycle reclaim them.
 */
public record HeapSetpoint(double fraction, Collector collector, boolean overridden, double survivorBytesPerSurvivedByte) {
    public enum Collector {
        // G1 reports the Remark and the Cleanup pause of every marking cycle.
        G1("G1 Old Generation", 2, "G1 Concurrent GC"),
        PARALLEL("PS MarkSweep", 1),
        SERIAL("MarkSweepCompact", 1),
        Z(null, 1, "ZGC Cycles", "ZGC Major Cycles"),
        SHENANDOAH(null, 1, "Shenandoah Cycles"),
        OTHER(null, 1);

        private final String fullCollectorName;
        private final int reportsPerCycle;
        private final Set<String> cycleCollectorNames;

        Collector(String fullCollectorName, int reportsPerCycle, String... cycleCollectorNames) {
            this.fullCollectorName = fullCollectorName;
            this.reportsPerCycle = reportsPerCycle;
            this.cycleCollectorNames = Set.of(cycleCollectorNames);
        }

        public String fullCollectorName() {
            return fullCollectorName;
        }

        public int reportsPerCycle() {
            return reportsPerCycle;
        }

        /**
         * Whether {@code gcName} reports the marking of the whole heap. Nothing is known about the cycles of an unknown
         * collector, so each of its collections counts as one.
         */
        public boolean reportsCycle(String gcName) {
            return this == OTHER || cycleCollectorNames.contains(gcName);
        }
    }

    @FunctionalInterface
    public interface VmOptions {
        String value(String name);
    }

    public HeapSetpoint {
        if (!Double.isFinite(fraction) || fraction <= 0D || fraction > 1D) {
            throw new IllegalArgumentException("Heap setpoint fraction must be in (0, 1]: " + fraction);
        }
        if (!Double.isFinite(survivorBytesPerSurvivedByte) || survivorBytesPerSurvivedByte < 0D) {
            throw new IllegalArgumentException("Survivor bytes per survived byte must be finite and non-negative: " + survivorBytesPerSurvivedByte);
        }
    }

    public long bytes(long maxHeapBytes) {
        return (long) Math.floor(Math.max(0L, maxHeapBytes) * fraction);
    }

    public long bytes(long maxHeapBytes, long survivedBytes, long promotedPerCycleBytes) {
        if (survivorBytesPerSurvivedByte <= 0D) {
            return bytes(maxHeapBytes);
        }
        double reserved = Math.ceil(Math.max(0L, survivedBytes) * survivorBytesPerSurvivedByte) + Math.max(0L, promotedPerCycleBytes);
        return (long) Math.max(0D, bytes(maxHeapBytes) - reserved);
    }

    public static HeapSetpoint derive(VmOptions options, long maxHeapBytes, int overridePercent) {
        Collector collector = collector(options);
        if (overridePercent > 0 && overridePercent <= 100) {
            return new HeapSetpoint(overridePercent / 100D, collector, true, 0D);
        }
        return new HeapSetpoint(derivedFraction(options, collector, maxHeapBytes), collector, false,
                survivorBytesPerSurvivedByte(options, collector));
    }

    /**
     * G1 sizes its survivor space so the bytes surviving a young collection fill TargetSurvivorRatio percent of it.
     */
    private static double survivorBytesPerSurvivedByte(VmOptions options, Collector collector) {
        if (collector != Collector.G1) {
            return 0D;
        }
        long targetSurvivorRatio = number(options, "TargetSurvivorRatio");
        if (targetSurvivorRatio <= 0L || targetSurvivorRatio > 100L) {
            return 0D;
        }
        return 100D / targetSurvivorRatio;
    }

    public static VmOptions hotspot() {
        HotSpotDiagnosticMXBean bean = ManagementFactory.getPlatformMXBean(HotSpotDiagnosticMXBean.class);
        return (String name) -> {
            if (bean == null) {
                return null;
            }
            try {
                VMOption option = bean.getVMOption(name);
                return option == null ? null : option.getValue();
            } catch (IllegalArgumentException missing) {
                return null;
            }
        };
    }

    static Collector collector(VmOptions options) {
        if ("true".equals(options.value("UseG1GC"))) {
            return Collector.G1;
        }
        if ("true".equals(options.value("UseParallelGC"))) {
            return Collector.PARALLEL;
        }
        if ("true".equals(options.value("UseSerialGC"))) {
            return Collector.SERIAL;
        }
        if ("true".equals(options.value("UseZGC"))) {
            return Collector.Z;
        }
        if ("true".equals(options.value("UseShenandoahGC"))) {
            return Collector.SHENANDOAH;
        }
        return Collector.OTHER;
    }

    private static double derivedFraction(VmOptions options, Collector collector, long maxHeapBytes) {
        switch (collector) {
            case G1 -> {
                // Not the initiating occupancy: that says when marking starts, not how much G1 can keep live.
                long reserve = number(options, "G1ReservePercent");
                long young = Math.max(0L, number(options, "G1NewSizePercent"));
                if (reserve >= 0L && reserve + young < 100L) {
                    return (100D - reserve - young) / 100D;
                }
            }
            case PARALLEL, SERIAL -> {
                long newRatio = number(options, "NewRatio");
                if (newRatio > 0L) {
                    return (double) newRatio / (double) (newRatio + 1L);
                }
            }
            default -> {
                long softMax = number(options, "SoftMaxHeapSize");
                if (softMax > 0L && maxHeapBytes > 0L && softMax < maxHeapBytes) {
                    return (double) softMax / (double) maxHeapBytes;
                }
            }
        }
        long minFree = number(options, "MinHeapFreeRatio");
        if (minFree > 0L && minFree < 100L) {
            return (100D - minFree) / 100D;
        }
        return 1D;
    }

    private static long number(VmOptions options, String name) {
        String value = options.value(name);
        if (value == null || value.isBlank()) {
            return -1L;
        }
        try {
            return Long.parseLong(value.trim());
        } catch (NumberFormatException ignored) {
            return -1L;
        }
    }
}
