package art.arcane.iris.generation.runtime;

import art.arcane.iris.generation.cache.HeapBytes;
import art.arcane.iris.generation.memory.CacheMeter;
import art.arcane.iris.generation.memory.ChunksInFlight;
import art.arcane.iris.generation.memory.MemoryBudget;

import java.lang.invoke.MethodHandles;
import java.lang.invoke.VarHandle;
import java.util.concurrent.atomic.LongAdder;
import java.util.concurrent.locks.ReentrantLock;

/**
 * A lossy direct-mapped table of base heights under the memory budget. The table starts at one slot and doubles
 * whenever a write displaces another column while at least half the slots are filled, as long as the doubled table
 * fits the last budget limit; a lower limit replaces it with a smaller table at once. One thread copies the table while
 * the others go on with the old one, and what they store in the meantime may be lost.
 */
final class SharedBaseHeights implements MemoryBudget.Participant {
    private static final VarHandle INTS = MethodHandles.arrayElementVarHandle(int[].class);
    private static final VarHandle LONGS = MethodHandles.arrayElementVarHandle(long[].class);
    private static final long SLOT_BYTES = 2L * Long.BYTES + Integer.BYTES;
    private static final int LARGEST_TABLE = Integer.highestOneBit(Integer.MAX_VALUE);
    private static final int COLUMNS_IN_FLIGHT = ChunksInFlight.COUNT << 8;

    private final CacheMeter meter = new CacheMeter();
    private final ReentrantLock resizing = new ReentrantLock();
    private volatile Table table = new Table(1);
    private volatile long allowanceBytes;

    double get(int x, int z) {
        Table current = table;
        long key = key(x, z);
        int slot = current.slot(key);
        int before = (int) INTS.getAcquire(current.stamps, slot);
        if (before == 0 || (before & 1) != 0) {
            return Double.NaN;
        }
        long storedKey = (long) LONGS.getAcquire(current.keys, slot);
        long value = (long) LONGS.getAcquire(current.values, slot);
        VarHandle.loadLoadFence();
        int after = (int) INTS.getAcquire(current.stamps, slot);
        if (before != after || storedKey != key) {
            return Double.NaN;
        }
        meter.hit();
        return Double.longBitsToDouble(value);
    }

    void put(int x, int z, double height) {
        if (!Double.isFinite(height)) {
            return;
        }
        Table current = table;
        if (current.put(key(x, z), Double.doubleToRawLongBits(height)) && current.halfFull()) {
            grow(current);
        }
    }

    /**
     * Records heights the caller computed after {@link #get} found nothing.
     */
    void missed(long count, long nanos) {
        meter.misses(count, nanos);
    }

    int capacity() {
        return table.keys.length;
    }

    @Override
    public String name() {
        return "Shared base heights";
    }

    @Override
    public long weightBytes() {
        return table.bytes();
    }

    @Override
    public long neededBytes() {
        return tableBytes(Integer.highestOneBit(COLUMNS_IN_FLIGHT) << 1);
    }

    @Override
    public CacheMeter meter() {
        return meter;
    }

    @Override
    public void limit(long bytes) {
        resizing.lock();
        try {
            allowanceBytes = Math.max(0L, bytes);
            Table current = table;
            int fit = slotsFor(bytes);
            if (current.bytes() > bytes && fit < current.keys.length) {
                table = current.resized(fit);
            }
        } finally {
            resizing.unlock();
        }
    }

    private void grow(Table full) {
        if (!mayDouble(full) || !resizing.tryLock()) {
            return;
        }
        try {
            if (table == full && mayDouble(full)) {
                table = full.resized(full.keys.length << 1);
            }
        } finally {
            resizing.unlock();
        }
    }

    private boolean mayDouble(Table full) {
        int capacity = full.keys.length;
        return capacity < LARGEST_TABLE && tableBytes(capacity << 1) <= allowanceBytes;
    }

    private static int slotsFor(long bytes) {
        int slots = Integer.highestOneBit((int) Math.max(1L, Math.min(LARGEST_TABLE, Math.max(0L, bytes) / SLOT_BYTES)));
        while (slots > 1 && tableBytes(slots) > bytes) {
            slots >>>= 1;
        }
        return slots;
    }

    private static long tableBytes(int capacity) {
        return HeapBytes.object(HeapBytes.references(3) + Integer.BYTES)
                + 2L * HeapBytes.longs(capacity) + HeapBytes.ints(capacity);
    }

    private static long key(int x, int z) {
        return ((long) x << 32) | (z & 0xFFFFFFFFL);
    }

    private static final class Table {
        private final long[] keys;
        private final long[] values;
        private final int[] stamps;
        private final int mask;
        private final LongAdder filled = new LongAdder();

        private Table(int capacity) {
            keys = new long[capacity];
            values = new long[capacity];
            stamps = new int[capacity];
            mask = capacity - 1;
        }

        private boolean halfFull() {
            return filled.sum() << 1 >= keys.length;
        }

        private long bytes() {
            return tableBytes(keys.length);
        }

        private int slot(long key) {
            long mixed = (key ^ (key >>> 30)) * 0xBF58476D1CE4E5B9L;
            mixed = (mixed ^ (mixed >>> 27)) * 0x94D049BB133111EBL;
            return (int) ((mixed ^ (mixed >>> 31)) & mask);
        }

        /**
         * @return whether the write displaced a different key
         */
        private boolean put(long key, long value) {
            int slot = slot(key);
            int stamp = (int) INTS.getAcquire(stamps, slot);
            if ((stamp & 1) != 0 || !INTS.compareAndSet(stamps, slot, stamp, stamp + 1)) {
                return false;
            }
            if (stamp == 0) {
                filled.increment();
            }
            boolean replaced = stamp != 0 && (long) LONGS.getAcquire(keys, slot) != key;
            LONGS.setRelease(keys, slot, key);
            LONGS.setRelease(values, slot, value);
            INTS.setRelease(stamps, slot, stamp + 2);
            return replaced;
        }

        private Table resized(int capacity) {
            Table resized = new Table(capacity);
            for (int slot = 0; slot < stamps.length; slot++) {
                int before = (int) INTS.getAcquire(stamps, slot);
                if (before == 0 || (before & 1) != 0) {
                    continue;
                }
                long key = (long) LONGS.getAcquire(keys, slot);
                long value = (long) LONGS.getAcquire(values, slot);
                VarHandle.loadLoadFence();
                if ((int) INTS.getAcquire(stamps, slot) == before) {
                    resized.put(key, value);
                }
            }
            return resized;
        }
    }
}
