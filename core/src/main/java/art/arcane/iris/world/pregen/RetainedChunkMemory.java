package art.arcane.iris.world.pregen;

import art.arcane.iris.generation.memory.CacheMeter;
import art.arcane.iris.generation.memory.HeapHeadroomMonitor;
import art.arcane.iris.generation.memory.MemoryBudget;
import art.arcane.iris.spi.IrisLogging;

import java.util.Objects;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * The chunks a pregen keeps resident, under the memory budget. They only save reading a chunk back from disk, so the
 * budget takes them before any cache that saves generating. What one of them costs is measured only until the first cut,
 * while their number still follows the pregen rather than the heap.
 */
final class RetainedChunkMemory implements MemoryBudget.Participant, HeapHeadroomMonitor.Listener {
    private final PregenChunkRetention retention;
    private final MemoryBudget budget;
    private final CacheMeter meter = new CacheMeter();
    private final RetainedChunkBytes chunkBytes = new RetainedChunkBytes();
    private final AtomicInteger cuts = new AtomicInteger();
    private volatile long weighedBytes;
    private long emptiestBytes = Long.MAX_VALUE;
    private int heldAtEmptiest;

    RetainedChunkMemory(PregenChunkRetention retention, MemoryBudget budget) {
        this.retention = Objects.requireNonNull(retention, "Chunk retention");
        this.budget = Objects.requireNonNull(budget, "Memory budget");
    }

    void start() {
        budget.register(this);
        HeapHeadroomMonitor.get().addListener(this);
    }

    void stop() {
        HeapHeadroomMonitor.get().removeListener(this);
        budget.unregister(this);
    }

    String summary() {
        double perChunk = chunkBytes.perChunk();
        return "peak " + retention.peak() + " chunks, " + cuts.get() + " cuts to the heap budget, "
                + (Double.isNaN(perChunk) ? "unmeasured" : Math.round(perChunk / 1024D) + " KiB") + " per retained chunk";
    }

    /**
     * Samples the emptiest heap of each marking cycle: at the others the cycle's garbage would count as chunks.
     */
    @Override
    public void onCollection(HeapHeadroomMonitor.Collection collection) {
        if (cuts.get() > 0) {
            return;
        }
        long bytes = collection.liveBytes() - (budget.retainedBytes() - weighedBytes);
        if (bytes < emptiestBytes) {
            emptiestBytes = bytes;
            heldAtEmptiest = retention.size();
        }
        if (collection.cycleEnded()) {
            chunkBytes.sample(heldAtEmptiest, emptiestBytes);
            emptiestBytes = Long.MAX_VALUE;
        }
    }

    @Override
    public String name() {
        return "Pregen chunks";
    }

    @Override
    public CacheMeter meter() {
        return meter;
    }

    @Override
    public long weightBytes() {
        double perChunk = chunkBytes.perChunk();
        weighedBytes = Double.isNaN(perChunk) ? 0L : (long) (retention.size() * perChunk);
        return weighedBytes;
    }

    @Override
    public long idleBytes() {
        return weighedBytes;
    }

    @Override
    public void limit(long bytes) {
        double perChunk = chunkBytes.perChunk();
        if (Double.isNaN(perChunk)) {
            return;
        }
        int capacity = (int) Math.min(Integer.MAX_VALUE, Math.max(0L, bytes) / perChunk);
        if (capacity < retention.size()) {
            cuts.incrementAndGet();
        }
        try {
            retention.limit(capacity);
        } catch (Throwable failure) {
            IrisLogging.reportError("Iris could not release the chunks a pregen kept loaded.", failure);
        }
    }
}
