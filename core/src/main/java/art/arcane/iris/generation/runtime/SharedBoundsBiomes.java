package art.arcane.iris.generation.runtime;

import art.arcane.iris.generation.cache.HeapBytes;
import art.arcane.iris.generation.memory.CacheMeter;
import art.arcane.iris.generation.memory.ChunksInFlight;
import art.arcane.iris.generation.memory.MemoryBudget;

import java.lang.invoke.MethodHandles;
import java.lang.invoke.VarHandle;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.LongAdder;

/**
 * A lossy direct-mapped table of bounds samples under the memory budget. The table starts at one slot and doubles
 * whenever a write displaces another column while at least half the slots are filled, as long as the doubled table
 * fits the last budget limit; a lower limit replaces it with a smaller table at once. Biome and region samples are shared pack instances; only region picks are owned.
 */
final class SharedBoundsBiomes implements MemoryBudget.Participant {
    private static final VarHandle INTS = MethodHandles.arrayElementVarHandle(int[].class);
    private static final VarHandle LONGS = MethodHandles.arrayElementVarHandle(long[].class);
    private static final VarHandle OBJECTS = MethodHandles.arrayElementVarHandle(Object[].class);
    private static final long SLOT_BYTES = Long.BYTES + HeapBytes.REFERENCE + Integer.BYTES;
    private static final long PICK_BYTES = HeapBytes.object(HeapBytes.references(3));
    private static final int LARGEST_TABLE = Integer.highestOneBit(Integer.MAX_VALUE);
    private static final int COLUMNS_IN_FLIGHT = ChunksInFlight.COUNT << 8;

    private final Object source;
    private final CacheMeter meter = new CacheMeter();
    private volatile Table table = new Table(1);
    private volatile long allowanceBytes;

    SharedBoundsBiomes(Object source) {
        this.source = Objects.requireNonNull(source, "source");
    }

    Object source() {
        return source;
    }

    Object get(int x, int z) {
        Table current = table;
        long key = key(x, z);
        int slot = current.slot(key);
        int before = (int) INTS.getAcquire(current.stamps, slot);
        if (before == 0 || (before & 1) != 0) {
            return null;
        }
        long storedKey = (long) LONGS.getAcquire(current.keys, slot);
        Object value = OBJECTS.getAcquire(current.values, slot);
        VarHandle.loadLoadFence();
        int after = (int) INTS.getAcquire(current.stamps, slot);
        if (before != after || storedKey != key) {
            return null;
        }
        meter.hit();
        return value;
    }

    void put(int x, int z, Object sample) {
        if (sample == null) {
            return;
        }
        Table current = table;
        if (current.put(key(x, z), sample) && current.halfFull()) {
            grow(current);
        }
    }

    /**
     * Records a sample the caller resolved after {@link #get} found nothing.
     */
    void missed(long nanos) {
        meter.miss(nanos);
    }

    int capacity() {
        return table.keys.length;
    }

    @Override
    public String name() {
        return "Shared bounds biomes";
    }

    @Override
    public long weightBytes() {
        return table.bytes();
    }

    @Override
    public long neededBytes() {
        int slots = Integer.highestOneBit(COLUMNS_IN_FLIGHT) << 1;
        return tableBytes(slots) + slots * PICK_BYTES;
    }

    @Override
    public CacheMeter meter() {
        return meter;
    }

    @Override
    public synchronized void limit(long bytes) {
        allowanceBytes = Math.max(0L, bytes);
        Table current = table;
        int fit = slotsFor(bytes);
        if (fit < current.keys.length && current.bytes() > bytes) {
            table = current.resized(fit);
        }
    }

    private synchronized void grow(Table full) {
        int capacity = full.keys.length;
        if (table == full && capacity < LARGEST_TABLE && tableBytes(capacity << 1) <= allowanceBytes) {
            table = full.resized(capacity << 1);
        }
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
                + HeapBytes.longs(capacity) + HeapBytes.array(capacity, HeapBytes.REFERENCE) + HeapBytes.ints(capacity);
    }

    private static long key(int x, int z) {
        return ((long) x << 32) | (z & 0xFFFFFFFFL);
    }

    private static final class Table {
        private final long[] keys;
        private final Object[] values;
        private final int[] stamps;
        private final int mask;
        private final AtomicInteger filled = new AtomicInteger();
        private final LongAdder picks = new LongAdder();

        private Table(int capacity) {
            keys = new long[capacity];
            values = new Object[capacity];
            stamps = new int[capacity];
            mask = capacity - 1;
        }

        private boolean halfFull() {
            return filled.get() << 1 >= keys.length;
        }

        private long bytes() {
            return tableBytes(keys.length) + picks.sum() * PICK_BYTES;
        }

        private int slot(long key) {
            long mixed = (key ^ (key >>> 30)) * 0xBF58476D1CE4E5B9L;
            mixed = (mixed ^ (mixed >>> 27)) * 0x94D049BB133111EBL;
            return (int) ((mixed ^ (mixed >>> 31)) & mask);
        }

        /**
         * @return whether the write displaced a different key
         */
        private boolean put(long key, Object value) {
            int slot = slot(key);
            int stamp = (int) INTS.getAcquire(stamps, slot);
            if ((stamp & 1) != 0 || !INTS.compareAndSet(stamps, slot, stamp, stamp + 1)) {
                return false;
            }
            if (stamp == 0) {
                filled.incrementAndGet();
            }
            boolean replaced = stamp != 0 && (long) LONGS.getAcquire(keys, slot) != key;
            int before = values[slot] instanceof RegionBounds.Pick ? 1 : 0;
            int after = value instanceof RegionBounds.Pick ? 1 : 0;
            if (before != after) {
                picks.add(after - before);
            }
            LONGS.setRelease(keys, slot, key);
            OBJECTS.setRelease(values, slot, value);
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
                Object value = OBJECTS.getAcquire(values, slot);
                VarHandle.loadLoadFence();
                if ((int) INTS.getAcquire(stamps, slot) == before) {
                    resized.put(key, value);
                }
            }
            return resized;
        }
    }
}
