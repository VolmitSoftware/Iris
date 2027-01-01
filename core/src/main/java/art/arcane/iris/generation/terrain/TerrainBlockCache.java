package art.arcane.iris.generation.terrain;

import art.arcane.iris.generation.cache.ConcurrentClockCache;
import art.arcane.iris.generation.cache.HeapBytes;
import art.arcane.iris.generation.memory.CacheMeter;
import art.arcane.iris.generation.memory.ChunksInFlight;
import art.arcane.iris.generation.memory.ClockCacheParticipant;
import art.arcane.iris.generation.memory.MemoryBudget;

import java.util.concurrent.atomic.AtomicReferenceArray;
import java.util.function.ToLongFunction;

/**
 * Groups the 16x16 block area of one chunk into a single cache entry, so neighbouring lookups share one
 * lock-free set probe and a working set of whole chunks is evicted together.
 */
final class TerrainBlockCache<T> {
    private final ConcurrentClockCache<Block<T>> blocks = new ConcurrentClockCache<>(ConcurrentClockCache.WAYS);
    private final CacheMeter meter = new CacheMeter();
    private final ClockCacheParticipant<Block<T>> participant;
    private final int cellShift;
    private final int axisMask;
    private final int axisBits;

    TerrainBlockCache(String name, int cellShift, ToLongFunction<T> weigher, long filledCellBytes, MemoryBudget budget) {
        this.cellShift = cellShift;
        axisBits = 4 - cellShift;
        axisMask = (1 << axisBits) - 1;
        int blockSize = 1 << (axisBits * 2);
        long full = Block.SHELL_BYTES + HeapBytes.object(HeapBytes.REFERENCE)
                + HeapBytes.array(blockSize, HeapBytes.REFERENCE) + blockSize * filledCellBytes;
        participant = new ClockCacheParticipant<>(name, blocks, block -> block.weight(weigher),
                full, ChunksInFlight.COUNT, meter);
        budget.register(participant);
    }

    CacheMeter meter() {
        return meter;
    }

    MemoryBudget.Participant participant() {
        return participant;
    }

    T get(int x, int z) {
        Block<T> block = blocks.get(blockKey(x, z));
        return block == null ? null : block.get(slot(x, z));
    }

    T putIfAbsent(int x, int z, T value) {
        long key = blockKey(x, z);
        int slot = slot(x, z);
        Block<T> block = blocks.get(key);
        if (block == null) {
            block = blocks.putIfAbsent(key, new Block<>(slot, value));
        }
        return block.putIfAbsent(slot, value, 1 << (axisBits * 2));
    }

    void clear() {
        blocks.clear();
    }

    int size() {
        int[] size = new int[1];
        blocks.forEach(block -> size[0] += block.size());
        return size[0];
    }

    private static long blockKey(int x, int z) {
        return (long) (x >> 4) << 32 ^ (z >> 4) & 0xffffffffL;
    }

    private int slot(int x, int z) {
        return ((x >> cellShift) & axisMask) << axisBits | ((z >> cellShift) & axisMask);
    }

    /**
     * Most blocks hold a few scattered cells. One cell needs no array, the next ones go to small tables, and a block
     * that outgrows those gets a slot for every cell. Only writes to the small tables take the lock.
     */
    static final class Block<T> {
        private static final long SHELL_BYTES = HeapBytes.object(Integer.BYTES + HeapBytes.references(2L));
        private final int firstSlot;
        private final T first;
        private volatile AtomicReferenceArray<T> cells;

        Block(int firstSlot, T first) {
            this.firstSlot = firstSlot;
            this.first = first;
        }

        T get(int slot) {
            AtomicReferenceArray<T> values = cells;
            if (values == null) {
                return slot == firstSlot ? first : null;
            }
            return values instanceof SparseCells<T> sparse ? sparse.find(slot) : values.getAcquire(slot);
        }

        T putIfAbsent(int slot, T value, int capacity) {
            if (slot == firstSlot) {
                return first;
            }
            AtomicReferenceArray<T> values = cells;
            if (values == null || values instanceof SparseCells<T>) {
                synchronized (this) {
                    T existing = get(slot);
                    if (existing != null) {
                        return existing;
                    }
                    values = withRoom(capacity);
                    if (values instanceof SparseCells<T> sparse) {
                        sparse.add(slot, value);
                        return value;
                    }
                }
            }
            T existing = values.compareAndExchange(slot, null, value);
            return existing == null ? value : existing;
        }

        /** The array that takes the next cell. The caller holds the lock, so no small table changes while it is copied. */
        private AtomicReferenceArray<T> withRoom(int capacity) {
            AtomicReferenceArray<T> values = cells;
            if (values != null && !(values instanceof SparseCells<T> sparse && sparse.full())) {
                return values;
            }
            int length = values == null ? SparseCells.SMALLEST : values.length() * 2;
            AtomicReferenceArray<T> larger = length * 2 < capacity ? new SparseCells<>(length) : new AtomicReferenceArray<>(capacity);
            if (values instanceof SparseCells<T> sparse) {
                sparse.copyTo(larger);
            } else {
                place(larger, firstSlot, first);
            }
            cells = larger;
            return larger;
        }

        private static <T> void place(AtomicReferenceArray<T> target, int slot, T value) {
            if (target instanceof SparseCells<T> sparse) {
                sparse.add(slot, value);
            } else {
                target.setPlain(slot, value);
            }
        }

        int size() {
            AtomicReferenceArray<T> values = cells;
            if (values == null) {
                return 1;
            }
            int count = 0;
            for (int index = 0; index < values.length(); index++) {
                if (values.getAcquire(index) != null) {
                    count++;
                }
            }
            return count;
        }

        long weight(ToLongFunction<T> weigher) {
            AtomicReferenceArray<T> values = cells;
            if (values == null) {
                return SHELL_BYTES + weigher.applyAsLong(first);
            }
            long bytes = SHELL_BYTES + HeapBytes.array(values.length(), HeapBytes.REFERENCE)
                    + (values instanceof SparseCells<T> ? SparseCells.SHELL_BYTES + HeapBytes.bytes(values.length())
                    : HeapBytes.object(HeapBytes.REFERENCE));
            for (int index = 0; index < values.length(); index++) {
                T value = values.getAcquire(index);
                if (value != null) {
                    bytes += weigher.applyAsLong(value);
                }
            }
            return bytes;
        }
    }

    /** An open addressed table from slot to cell. Writers hold the lock of the block, readers need none. */
    private static final class SparseCells<T> extends AtomicReferenceArray<T> {
        private static final int SMALLEST = 16;
        private static final long SHELL_BYTES = HeapBytes.object(Integer.BYTES + HeapBytes.references(2L));
        private final byte[] slots;
        private int size;

        private SparseCells(int length) {
            super(length);
            slots = new byte[length];
        }

        private T find(int slot) {
            int index = start(slot);
            while (true) {
                // Each slot is written before its value and never changes, so a visible value has its slot.
                T value = getAcquire(index);
                if (value == null || slots[index] == (byte) slot) {
                    return value;
                }
                index = index + 1 & length() - 1;
            }
        }

        private void add(int slot, T value) {
            int index = start(slot);
            while (getPlain(index) != null) {
                index = index + 1 & length() - 1;
            }
            slots[index] = (byte) slot;
            setRelease(index, value);
            size++;
        }

        private void copyTo(AtomicReferenceArray<T> target) {
            for (int index = 0; index < length(); index++) {
                T value = getPlain(index);
                if (value != null) {
                    Block.place(target, slots[index] & 255, value);
                }
            }
        }

        /** A quarter stays free, which keeps searches short and gives each one an end. */
        private boolean full() {
            return size * 4 >= length() * 3;
        }

        private int start(int slot) {
            return slot * 0x9E3779B9 >>> Integer.numberOfLeadingZeros(length()) + 1;
        }
    }
}
