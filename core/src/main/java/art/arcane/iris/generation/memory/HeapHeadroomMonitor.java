package art.arcane.iris.generation.memory;

import art.arcane.iris.configuration.IrisSettings;
import art.arcane.iris.spi.IrisLogging;
import com.sun.management.GarbageCollectionNotificationInfo;
import com.sun.management.GcInfo;

import javax.management.Notification;
import javax.management.NotificationEmitter;
import javax.management.NotificationListener;
import javax.management.openmbean.CompositeData;
import java.lang.management.GarbageCollectorMXBean;
import java.lang.management.ManagementFactory;
import java.lang.management.MemoryPoolMXBean;
import java.lang.management.MemoryType;
import java.lang.management.MemoryUsage;
import java.util.HashSet;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Tracks the heap occupancy left after each garbage collection. Live set and headroom come from the pools'
 * post-collection usage, so garbage that a collection already freed never counts as pressure. Each young collection
 * also measures the bytes it kept (survivors plus promotion), and each marking cycle the bytes promoted during it; the
 * setpoint keeps room for both.
 */
public final class HeapHeadroomMonitor {
    private static final String ALLOCATION_STALL = "Allocation Stall";
    // HotSpot's causes for a full collection that says nothing about how much heap is left.
    private static final Set<String> NOT_THE_HEAP = Set.of("System.gc()", "Diagnostic Command", "Heap Inspection Initiated GC",
            "Heap Dump Initiated GC", "JvmtiEnv ForceGarbageCollection", "Metadata GC Threshold", "Metadata GC Clear Soft References",
            "CodeCache GC Threshold", "CodeCache GC Aggressive");

    /**
     * @param cycleLiveBytes the lowest post-collection heap over the last finished marking cycle and the current one:
     *                       the live set without the garbage a cycle's promotions leave until mixed collections reclaim
     *                       it
     * @param cycleEnded     whether a marking cycle, or a full collection in its place, finished with this collection
     * @param cause          the collector's own name for what started it
     */
    public record Collection(long liveBytes, long maxBytes, long setpointBytes, long allocatedBytes, long survivedBytes,
                             long pauseMillis, boolean full, long cycleLiveBytes, boolean cycleEnded, String cause) {
        public long headroomBytes() {
            return setpointBytes - liveBytes;
        }

        /**
         * Whether the heap ran out, as opposed to a full collection somebody asked for or class metadata forced.
         */
        public boolean heapExhausted() {
            return full && !NOT_THE_HEAP.contains(cause);
        }
    }

    @FunctionalInterface
    public interface Listener {
        void onCollection(Collection collection);
    }

    private final Set<String> heapPools;
    private final Set<String> oldPools;
    private final HeapSetpoint.VmOptions options;
    private final CopyOnWriteArrayList<Listener> listeners = new CopyOnWriteArrayList<>();
    private volatile HeapSetpoint setpoint;
    private volatile long maxBytes;
    private volatile long liveBytes;
    private volatile long survivedBytes;
    private volatile long promotedPerCycleBytes;
    private long promotedThisCycle;
    private int youngThisCycle;
    private int cycleReports;
    private long previousAfterBytes;
    private long lowestThisCycle = Long.MAX_VALUE;
    private long lowestLastCycle = Long.MAX_VALUE;
    private long allocatedBytes;

    public HeapHeadroomMonitor(HeapSetpoint.VmOptions options, Set<String> heapPools, Set<String> oldPools,
                               long initialLiveBytes, long maxBytes, int overridePercent) {
        this.options = Objects.requireNonNull(options, "VM options");
        this.heapPools = Set.copyOf(heapPools);
        this.oldPools = Set.copyOf(oldPools);
        this.maxBytes = Math.max(0L, maxBytes);
        this.liveBytes = Math.max(0L, initialLiveBytes);
        this.previousAfterBytes = this.liveBytes;
        this.setpoint = HeapSetpoint.derive(options, this.maxBytes, overridePercent);
    }

    public static HeapHeadroomMonitor get() {
        return Installed.MONITOR;
    }

    public void override(int overridePercent) {
        setpoint = HeapSetpoint.derive(options, maxBytes, overridePercent);
    }

    public long liveSetBytes() {
        return liveBytes;
    }

    public long maxBytes() {
        return maxBytes;
    }

    public long setpointBytes() {
        return setpoint.bytes(maxBytes, survivedBytes, promotedPerCycleBytes);
    }

    public long survivedBytes() {
        return survivedBytes;
    }

    public long promotedPerCycleBytes() {
        return promotedPerCycleBytes;
    }

    public long headroomBytes() {
        return setpointBytes() - liveBytes;
    }

    public synchronized long allocatedBytes() {
        return allocatedBytes;
    }

    public double occupancy() {
        long max = maxBytes;
        return max <= 0L ? 0D : Math.min(1D, (double) liveBytes / (double) max);
    }

    /**
     * 0 while the live set sits at or under the setpoint, rising to 1 as it reaches the whole heap.
     */
    public double pressure() {
        long max = maxBytes;
        long target = setpointBytes();
        long over = liveBytes - target;
        if (over <= 0L) {
            return 0D;
        }
        long span = max - target;
        return span <= 0L ? 1D : Math.min(1D, (double) over / (double) span);
    }

    public void addListener(Listener listener) {
        listeners.add(Objects.requireNonNull(listener, "Heap listener"));
    }

    public void removeListener(Listener listener) {
        listeners.remove(listener);
    }

    public Collection record(String gcName, String gcCause, Map<String, MemoryUsage> before, Map<String, MemoryUsage> after,
                             long heapMaxBytes, long pauseMillis) {
        Collection collection;
        synchronized (this) {
            HeapSetpoint current = setpoint;
            long beforeBytes = heapUsed(before, false);
            long afterBytes = heapUsed(after, false);
            // ZGC and Shenandoah report the pauses of a cycle without any usage.
            if (beforeBytes == 0L && afterBytes == 0L) {
                beforeBytes = liveBytes;
                afterBytes = liveBytes;
            }
            long allocated = Math.max(0L, beforeBytes - previousAfterBytes);
            previousAfterBytes = afterBytes;
            allocatedBytes += allocated;
            if (heapMaxBytes > 0L) {
                maxBytes = heapMaxBytes;
            }
            liveBytes = afterBytes;
            boolean full = Objects.equals(gcName, current.collector().fullCollectorName()) || ALLOCATION_STALL.equals(gcCause);
            long oldBefore = heapUsed(before, true);
            long oldAfter = heapUsed(after, true);
            long youngBefore = beforeBytes - oldBefore;
            long youngAfter = afterBytes - oldAfter;
            if (!full && youngBefore > youngAfter) {
                long promoted = Math.max(0L, oldAfter - oldBefore);
                long survived = youngAfter + promoted;
                long previous = survivedBytes;
                survivedBytes = previous <= 0L ? survived : (previous + survived) / 2L;
                promotedThisCycle += promoted;
                youngThisCycle++;
            }
            lowestThisCycle = Math.min(lowestThisCycle, afterBytes);
            if (current.collector().reportsCycle(gcName)) {
                cycleReports++;
            }
            boolean cycleEnded = full || cycleReports >= current.collector().reportsPerCycle();
            if (cycleEnded) {
                if (youngThisCycle > 0) {
                    long previous = promotedPerCycleBytes;
                    promotedPerCycleBytes = previous <= 0L ? promotedThisCycle : (previous + promotedThisCycle) / 2L;
                }
                promotedThisCycle = 0L;
                youngThisCycle = 0;
                cycleReports = 0;
                lowestLastCycle = lowestThisCycle;
                lowestThisCycle = afterBytes;
            }
            if (full) {
                lowestLastCycle = afterBytes;
                lowestThisCycle = afterBytes;
            }
            collection = new Collection(afterBytes, maxBytes, current.bytes(maxBytes, survivedBytes, promotedPerCycleBytes), allocatedBytes,
                    survivedBytes, Math.max(0L, pauseMillis), full, Math.min(lowestLastCycle, lowestThisCycle), cycleEnded,
                    Objects.requireNonNullElse(gcCause, ""));
        }
        for (Listener listener : listeners) {
            try {
                listener.onCollection(collection);
            } catch (Throwable failure) {
                IrisLogging.reportError("A heap headroom listener failed after a collection.", failure);
            }
        }
        return collection;
    }

    private long heapUsed(Map<String, MemoryUsage> usage, boolean oldOnly) {
        long total = 0L;
        if (usage == null) {
            return total;
        }
        for (Map.Entry<String, MemoryUsage> entry : usage.entrySet()) {
            String pool = entry.getKey();
            if (heapPools.contains(pool) && (!oldOnly || oldPools.contains(pool)) && entry.getValue() != null) {
                total += Math.max(0L, entry.getValue().getUsed());
            }
        }
        return total;
    }

    private static final class Installed {
        private static final HeapHeadroomMonitor MONITOR = install();

        private static HeapHeadroomMonitor install() {
            Set<String> pools = new HashSet<>();
            Set<String> oldPools = new HashSet<>();
            long collected = 0L;
            long current = 0L;
            for (MemoryPoolMXBean pool : ManagementFactory.getMemoryPoolMXBeans()) {
                if (pool.getType() != MemoryType.HEAP) {
                    continue;
                }
                pools.add(pool.getName());
                if (pool.isUsageThresholdSupported()) {
                    oldPools.add(pool.getName());
                }
                MemoryUsage afterCollection = pool.getCollectionUsage();
                if (afterCollection != null) {
                    collected += Math.max(0L, afterCollection.getUsed());
                }
                current += Math.max(0L, pool.getUsage().getUsed());
            }
            HeapHeadroomMonitor monitor = new HeapHeadroomMonitor(HeapSetpoint.hotspot(), pools, oldPools,
                    collected > 0L ? collected : current, heapMax(), configuredOverride());
            IrisSettings.addSettingsListener((IrisSettings settings) ->
                    monitor.override(settings.getPerformance().getHeapOccupancyTargetPercent()));
            NotificationListener listener = (Notification notification, Object handback) -> monitor.accept(notification);
            for (GarbageCollectorMXBean collector : ManagementFactory.getGarbageCollectorMXBeans()) {
                if (collector instanceof NotificationEmitter emitter) {
                    emitter.addNotificationListener(listener, null, null);
                }
            }
            return monitor;
        }

        private static int configuredOverride() {
            IrisSettings loaded = IrisSettings.settings;
            return loaded == null ? 0 : loaded.getPerformance().getHeapOccupancyTargetPercent();
        }

        private static long heapMax() {
            long max = ManagementFactory.getMemoryMXBean().getHeapMemoryUsage().getMax();
            return max > 0L ? max : Runtime.getRuntime().maxMemory();
        }
    }

    private void accept(Notification notification) {
        if (!GarbageCollectionNotificationInfo.GARBAGE_COLLECTION_NOTIFICATION.equals(notification.getType())
                || !(notification.getUserData() instanceof CompositeData data)) {
            return;
        }
        GarbageCollectionNotificationInfo info = GarbageCollectionNotificationInfo.from(data);
        GcInfo gc = info.getGcInfo();
        // ZGC and Shenandoah report their concurrent cycles on separate "Cycles" collectors. Threads run on through one,
        // unless they stalled on an allocation and wait for it.
        boolean concurrent = info.getGcName().endsWith(" Cycles") && !ALLOCATION_STALL.equals(info.getGcCause());
        long pauseMillis = concurrent ? 0L : gc.getDuration();
        record(info.getGcName(), info.getGcCause(), gc.getMemoryUsageBeforeGc(), gc.getMemoryUsageAfterGc(), Installed.heapMax(),
                pauseMillis);
    }
}
