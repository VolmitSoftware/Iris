package art.arcane.iris.generation.cache;

import art.arcane.volmlib.util.cache.CacheKey;

import java.util.Objects;
import java.util.concurrent.atomic.AtomicReferenceArray;
import java.util.concurrent.atomic.LongAdder;
import java.util.function.Consumer;

/**
 * A lock-free, lossy long-keyed cache for memoized values. Keys hash into 4-way sets and a full set evicts with
 * CLOCK (second chance), so reads never write shared state except to set a reference bit once. Concurrent inserts
 * of the same key may both compute; the first published value wins. The capacity can be changed while the cache is
 * in use; resizing carries the resident entries over to the new table as far as they fit.
 */
public final class ConcurrentClockCache<V> {
    public static final int WAYS = 4;

    private final LongAdder evictions = new LongAdder();
    private volatile Table<V> table;

    public ConcurrentClockCache(int capacity) {
        table = new Table<>(capacity);
    }

    public int capacity() {
        return table.capacity;
    }

    public long evictions() {
        return evictions.sum();
    }

    public V get(long key) {
        Table<V> current = table;
        CacheSet<V> snapshot = current.slots.getAcquire(current.index(CacheKey.mix(key)));
        if (snapshot == null) {
            return null;
        }
        for (int way = 0; way < WAYS; way++) {
            Entry<V> entry = snapshot.get(way);
            if (entry != null && entry.key == key) {
                entry.touch();
                return entry.value;
            }
        }
        return null;
    }

    public V putIfAbsent(long key, V value) {
        Objects.requireNonNull(value, "Cached value");
        return insert(table, new Entry<>(key, value), true).value;
    }

    public void forEach(Consumer<? super V> action) {
        forEach(table, 0, 1, action);
    }

    /**
     * Visits the entries of a share of the sets. Keys are hashed into sets, so any share is a random sample.
     *
     * @return the share of all sets that was visited
     */
    public double forEachSampled(int maximumSets, int round, Consumer<? super V> action) {
        Table<V> current = table;
        int sets = current.slots.length();
        int stride = Math.ceilDiv(sets, maximumSets);
        int first = Math.floorMod(round, stride);
        forEach(current, first, stride, action);
        return (double) Math.ceilDiv(sets - first, stride) / (double) sets;
    }

    private static <V> void forEach(Table<V> current, int first, int stride, Consumer<? super V> action) {
        for (int index = first; index < current.slots.length(); index += stride) {
            CacheSet<V> snapshot = current.slots.getAcquire(index);
            if (snapshot == null) {
                continue;
            }
            for (int way = 0; way < WAYS; way++) {
                Entry<V> entry = snapshot.get(way);
                if (entry != null) {
                    action.accept(entry.value);
                }
            }
        }
    }

    public int size() {
        int[] count = new int[1];
        forEach((V ignored) -> count[0]++);
        return count[0];
    }

    public void clear() {
        Table<V> current = table;
        for (int index = 0; index < current.slots.length(); index++) {
            current.slots.setRelease(index, null);
        }
    }

    /**
     * Replaces the table with one of the given capacity. Entries that no longer fit are dropped.
     */
    public synchronized void resize(int capacity) {
        Table<V> previous = table;
        Table<V> resized = new Table<>(capacity);
        if (resized.capacity == previous.capacity) {
            return;
        }
        for (int index = 0; index < previous.slots.length(); index++) {
            CacheSet<V> snapshot = previous.slots.getAcquire(index);
            if (snapshot == null) {
                continue;
            }
            for (int way = 0; way < WAYS; way++) {
                Entry<V> entry = snapshot.get(way);
                if (entry != null) {
                    insert(resized, entry, false);
                }
            }
        }
        table = resized;
    }

    private Entry<V> insert(Table<V> target, Entry<V> created, boolean countEvictions) {
        long key = created.key;
        long hash = CacheKey.mix(key);
        int index = target.index(hash);
        int hand = (int) (hash >>> 60) & (WAYS - 1);
        while (true) {
            CacheSet<V> snapshot = target.slots.getAcquire(index);
            if (snapshot == null) {
                if (target.slots.compareAndSet(index, null, new CacheSet<>(created, null, null, null))) {
                    return created;
                }
                continue;
            }
            int empty = -1;
            for (int way = 0; way < WAYS; way++) {
                Entry<V> entry = snapshot.get(way);
                if (entry == null) {
                    if (empty < 0) {
                        empty = way;
                    }
                } else if (entry.key == key) {
                    entry.touch();
                    return entry;
                }
            }
            int victim = empty;
            for (int step = 0; step < WAYS * 2 && victim < 0; step++) {
                int way = (hand + step) & (WAYS - 1);
                Entry<V> entry = snapshot.get(way);
                if (!entry.referenced) {
                    victim = way;
                } else {
                    entry.referenced = false;
                }
            }
            if (victim < 0) {
                victim = hand;
            }
            if (target.slots.compareAndSet(index, snapshot, snapshot.with(victim, created))) {
                if (countEvictions && empty < 0) {
                    evictions.increment();
                }
                return created;
            }
        }
    }

    private static final class Table<V> {
        private final AtomicReferenceArray<CacheSet<V>> slots;
        private final long sets;
        private final int capacity;

        private Table(int capacity) {
            int setCount = Math.ceilDiv(Math.max(1, capacity), WAYS);
            this.capacity = Math.multiplyExact(setCount, WAYS);
            this.sets = setCount;
            this.slots = new AtomicReferenceArray<>(setCount);
        }

        private int index(long hash) {
            return (int) (((hash & 0xffffffffL) * sets) >>> 32);
        }
    }

    private record CacheSet<V>(Entry<V> first, Entry<V> second, Entry<V> third, Entry<V> fourth) {
        private Entry<V> get(int way) {
            return switch (way) {
                case 0 -> first;
                case 1 -> second;
                case 2 -> third;
                case 3 -> fourth;
                default -> throw new IndexOutOfBoundsException(way);
            };
        }

        private CacheSet<V> with(int way, Entry<V> entry) {
            return switch (way) {
                case 0 -> new CacheSet<>(entry, second, third, fourth);
                case 1 -> new CacheSet<>(first, entry, third, fourth);
                case 2 -> new CacheSet<>(first, second, entry, fourth);
                case 3 -> new CacheSet<>(first, second, third, entry);
                default -> throw new IndexOutOfBoundsException(way);
            };
        }
    }

    private static final class Entry<V> {
        private final long key;
        private final V value;
        private volatile boolean referenced;

        private Entry(long key, V value) {
            this.key = key;
            this.value = value;
        }

        private void touch() {
            if (!referenced) {
                referenced = true;
            }
        }
    }
}
