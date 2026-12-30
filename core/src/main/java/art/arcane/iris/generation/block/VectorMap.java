package art.arcane.iris.generation.block;

import art.arcane.iris.generation.cache.HeapBytes;
import art.arcane.iris.generation.cache.WeakLruParticipant;
import art.arcane.iris.generation.memory.MemoryBudget;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.Arrays;
import lombok.NonNull;
import art.arcane.iris.generation.geometry.IrisBlockVector;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.BiConsumer;
import java.util.function.Function;

public class VectorMap<T> implements Iterable<Map.Entry<IrisBlockVector, T>> {
    /**
     * Sorted traversal snapshots keep object placement independent of hash order. They are rebuilt on demand, so the
     * memory budget may drop any of them.
     */
    private static final WeakLruParticipant ORDERED_SNAPSHOTS = new WeakLruParticipant("Object traversal order", MemoryBudget::get);
    private static final long KEY_BYTES = HeapBytes.object(4L * Integer.BYTES);
    private static final long HASH_NODE_BYTES = HeapBytes.object(3L * HeapBytes.REFERENCE + Integer.BYTES);
    private static final long HASH_MAP_BYTES = HeapBytes.object(6L * HeapBytes.REFERENCE + Long.BYTES + 3L * Integer.BYTES);
    private static final float HASH_LOAD_FACTOR = 0.75F;

    // Each bucket covers a 1024-block cube, so a position inside it fits an int key.
    // The methods lock this map. Reading a published snapshot does not.
    private final Map<Key, Bucket<T>> map = new HashMap<>();
    private final AtomicLong modificationRevision = new AtomicLong();
    private transient volatile OrderedSnapshot orderedSnapshot;

    public long modificationRevision() {
        return modificationRevision.get();
    }

    private void changed() {
        modificationRevision.incrementAndGet();
        orderedSnapshot = null;
    }

    public synchronized int size() {
        return map.values().stream().mapToInt(Map::size).sum();
    }

    public synchronized boolean isEmpty() {
        return map.values().stream().allMatch(Map::isEmpty);
    }

    public synchronized boolean containsKey(@NonNull IrisBlockVector vector) {
        if (map.isEmpty()) return false;
        Bucket<T> chunk = map.get(chunk(vector));
        return chunk != null && chunk.containsKey(relative(vector));
    }

    public synchronized boolean containsValue(@NonNull T value) {
        return map.values().stream().anyMatch(m -> m.containsValue(value));
    }

    public synchronized @Nullable T get(@NonNull IrisBlockVector vector) {
        if (map.isEmpty()) return null;
        Bucket<T> chunk = map.get(chunk(vector));
        return chunk == null ? null : chunk.get(relative(vector));
    }

    public synchronized @Nullable T put(@NonNull IrisBlockVector vector, @NonNull T value) {
        T previous = map.computeIfAbsent(chunk(vector), k -> new Bucket<>())
                .put(relative(vector), value);
        changed();
        return previous;
    }

    public synchronized @Nullable T computeIfAbsent(@NonNull IrisBlockVector vector, @NonNull Function<@NonNull IrisBlockVector, @NonNull T> mappingFunction) {
        Key key = chunk(vector);
        int local = relative(vector);
        Bucket<T> bucket = map.get(key);
        T value = bucket == null ? null : bucket.get(local);
        if (value != null) return value;
        T created = mappingFunction.apply(vector);
        if (created != null) {
            map.computeIfAbsent(key, ignored -> new Bucket<>()).put(local, created);
            changed();
        }
        return created;
    }

    public synchronized @Nullable T remove(@NonNull IrisBlockVector vector) {
        if (map.isEmpty()) return null;
        Key key = chunk(vector);
        Bucket<T> bucket = map.get(key);
        if (bucket == null) return null;
        T removed = bucket.remove(relative(vector));
        if (removed != null) {
            if (bucket.isEmpty()) map.remove(key);
            changed();
        }
        return removed;
    }

    public void putAll(@NonNull VectorMap<T> map) {
        map.forEach(this::put);
    }

    public synchronized void clear() {
        if (!map.isEmpty()) {
            map.clear();
            changed();
        }
    }

    public void forEach(@NonNull BiConsumer<@NonNull IrisBlockVector, @NonNull T> consumer) {
        Cursor cursor = cursor();
        while (cursor.next()) {
            consumer.accept(cursor.key().clone(), cursor.value());
        }
    }

    /** The smallest box around all blocks, found without putting them in order. */
    public synchronized @NotNull Box box() {
        int minX = Integer.MAX_VALUE;
        int minY = Integer.MAX_VALUE;
        int minZ = Integer.MAX_VALUE;
        int maxX = Integer.MIN_VALUE;
        int maxY = Integer.MIN_VALUE;
        int maxZ = Integer.MIN_VALUE;
        for (Map.Entry<Key, Bucket<T>> chunk : map.entrySet()) {
            Key from = chunk.getKey();
            var keys = chunk.getValue().keySet().iterator();
            while (keys.hasNext()) {
                int local = keys.nextInt();
                int x = (from.x << 10) | (local >>> 20);
                int y = (from.y << 10) | ((local >>> 10) & 1023);
                int z = (from.z << 10) | (local & 1023);
                minX = Math.min(minX, x);
                minY = Math.min(minY, y);
                minZ = Math.min(minZ, z);
                maxX = Math.max(maxX, x);
                maxY = Math.max(maxY, y);
                maxZ = Math.max(maxZ, z);
            }
        }
        return new Box(minX, minY, minZ, maxX, maxY, maxZ);
    }

    /** Where blocks lie; the smallest numbers are above the largest when there are none. */
    public record Box(int minX, int minY, int minZ, int maxX, int maxY, int maxZ) {
    }

    /**
     * Estimated heap held by the map structure itself: hash tables, nodes and keys. Values are references only, since
     * block states are shared, and the ordered snapshot is weighed by its own budget participant.
     */
    public synchronized long retainedBytes() {
        long bytes = HASH_MAP_BYTES + hashTableBytes(map.size());
        for (Bucket<T> chunk : map.values()) {
            bytes += KEY_BYTES + HASH_NODE_BYTES + chunk.retainedBytes();
        }
        return bytes;
    }

    private static final class Bucket<V> extends Int2ObjectOpenHashMap<V> {
        private Bucket() {
            super(4);
        }

        private long retainedBytes() {
            return HeapBytes.object(HeapBytes.references(6) + 6L * Integer.BYTES + 1)
                    + HeapBytes.ints(key.length) + HeapBytes.array(value.length, HeapBytes.REFERENCE);
        }
    }

    private static long hashTableBytes(int entries) {
        if (entries <= 0) {
            return 0L;
        }
        long needed = (long) Math.ceil(entries / HASH_LOAD_FACTOR);
        long slots = Long.highestOneBit(needed);
        if (slots < needed) {
            slots <<= 1;
        }
        return HeapBytes.array(slots, HeapBytes.REFERENCE);
    }

    private Ordered orderedEntries() {
        long revision = modificationRevision.get();
        OrderedSnapshot cached = orderedSnapshot;
        Ordered ordered = cached == null || cached.revision != revision ? null : cached.ordered;
        if (ordered != null) {
            ORDERED_SNAPSHOTS.hit(cached);
            return ordered;
        }
        synchronized (this) {
            revision = modificationRevision.get();
            cached = orderedSnapshot;
            ordered = cached == null || cached.revision != revision ? null : cached.ordered;
            if (ordered != null) {
                ORDERED_SNAPSHOTS.hit(cached);
                return ordered;
            }
            long started = System.nanoTime();
            ordered = order();
            if (modificationRevision.get() != revision) {
                return ordered;
            }
            OrderedSnapshot snapshot = new OrderedSnapshot(revision, ordered);
            ORDERED_SNAPSHOTS.retain(snapshot, () -> orderedSnapshot = snapshot, ordered.bytes(),
                    System.nanoTime() - started);
            return ordered;
        }
    }

    private Ordered order() {
        int capacity = 0;
        for (Bucket<T> chunk : map.values()) {
            capacity += chunk.size();
        }
        int[] positions = new int[capacity * 3];
        Object[] values = new Object[capacity];
        int size = 0;
        for (var bucket : map.entrySet()) {
            Key chunk = bucket.getKey();
            var entries = bucket.getValue().int2ObjectEntrySet().fastIterator();
            while (entries.hasNext()) {
                var entry = entries.next();
                int local = entry.getIntKey();
                positions[size * 3] = (chunk.x << 10) | (local >>> 20);
                positions[size * 3 + 1] = (chunk.y << 10) | ((local >>> 10) & 1023);
                positions[size * 3 + 2] = (chunk.z << 10) | (local & 1023);
                values[size++] = entry.getValue();
            }
        }
        Arrays.quickSort(0, size, (int left, int right) -> {
            int compared = Integer.compare(positions[left * 3], positions[right * 3]);
            if (compared != 0) {
                return compared;
            }
            compared = Integer.compare(positions[left * 3 + 1], positions[right * 3 + 1]);
            return compared != 0 ? compared : Integer.compare(positions[left * 3 + 2], positions[right * 3 + 2]);
        }, (int left, int right) -> {
            for (int axis = 0; axis < 3; axis++) {
                int swapped = positions[left * 3 + axis];
                positions[left * 3 + axis] = positions[right * 3 + axis];
                positions[right * 3 + axis] = swapped;
            }
            Object value = values[left];
            values[left] = values[right];
            values[right] = value;
        });
        return new Ordered(positions, values, size);
    }

    /**
     * Positions packed as x, y, z triples in traversal order, with the matching values.
     */
    private record Ordered(int[] positions, Object[] values, int size) {
        private long bytes() {
            return HeapBytes.array(positions.length, Integer.BYTES) + HeapBytes.array(values.length, HeapBytes.REFERENCE)
                    + HeapBytes.object(2L * HeapBytes.REFERENCE + Integer.BYTES);
        }

        private IrisBlockVector vector(int index) {
            return new IrisBlockVector(positions[index * 3], positions[index * 3 + 1], positions[index * 3 + 2]);
        }
    }

    private static final class OrderedSnapshot extends WeakLruParticipant.Slot {
        private final long revision;
        private volatile Ordered ordered;

        private OrderedSnapshot(long revision, Ordered ordered) {
            this.revision = revision;
            this.ordered = ordered;
        }

        @Override
        protected void release() {
            ordered = null;
        }
    }

    private static Key chunk(IrisBlockVector vector) {
        return new Key(vector.getBlockX() >> 10, vector.getBlockY() >> 10, vector.getBlockZ() >> 10);
    }

    private static int relative(IrisBlockVector vector) {
        return ((vector.getBlockX() & 1023) << 20) | ((vector.getBlockY() & 1023) << 10) | (vector.getBlockZ() & 1023);
    }

    @Override
    public @NotNull EntryIterator iterator() {
        return new EntryIterator();
    }

    /**
     * Allocation-free entry walk. {@link EntryIterator} allocates a resolved vector plus a Map.Entry per element;
     * the cursor resolves into one reused vector instead. Only valid for callers that do not retain the vector
     * returned by {@link Cursor#key()} beyond the current step - clone it if it must outlive the next
     * {@link Cursor#next()}.
     */
    public @NotNull Cursor cursor() {
        return new Cursor();
    }

    public @NotNull KeyIterator keys() {
        return new KeyIterator();
    }

    public @NotNull ValueIterator values() {
        return new ValueIterator();
    }

    public final class Cursor {
        private final Ordered entries = orderedEntries();
        private final IrisBlockVector position = new IrisBlockVector(0, 0, 0);
        private int index;
        private T value;

        @SuppressWarnings("unchecked")
        public boolean next() {
            if (index >= entries.size()) {
                value = null;
                return false;
            }
            int[] positions = entries.positions();
            position.setX(positions[index * 3]);
            position.setY(positions[index * 3 + 1]);
            position.setZ(positions[index * 3 + 2]);
            value = (T) entries.values()[index];
            index++;
            return true;
        }

        /**
         * The position of the current element. The same instance is returned every step.
         */
        public @NotNull IrisBlockVector key() {
            return position;
        }

        public T value() {
            return value;
        }
    }

    public class EntryIterator implements Iterator<Map.Entry<IrisBlockVector, T>> {
        private final Ordered entries = orderedEntries();
        private int index;
        private int last = -1;

        @Override
        public boolean hasNext() {
            return index < entries.size();
        }

        @Override
        @SuppressWarnings("unchecked")
        public Map.Entry<IrisBlockVector, T> next() {
            if (!hasNext()) {
                throw new NoSuchElementException();
            }
            last = index++;
            return Map.entry(entries.vector(last), (T) entries.values()[last]);
        }

        @Override
        public void remove() {
            if (last < 0) {
                throw new IllegalStateException("No element to remove");
            }
            VectorMap.this.remove(entries.vector(last));
            last = -1;
        }
    }

    public class KeyIterator implements Iterator<IrisBlockVector>, Iterable<IrisBlockVector> {
        private final Ordered entries = orderedEntries();
        private int index;
        private int last = -1;

        @Override
        public boolean hasNext() {
            return index < entries.size();
        }

        @Override
        public IrisBlockVector next() {
            if (!hasNext()) {
                throw new NoSuchElementException();
            }
            last = index++;
            return entries.vector(last);
        }

        @Override
        public void remove() {
            if (last < 0) {
                throw new IllegalStateException("No element to remove");
            }
            VectorMap.this.remove(entries.vector(last));
            last = -1;
        }

        @Override
        public @NotNull Iterator<IrisBlockVector> iterator() {
            return this;
        }
    }

    public class ValueIterator implements Iterator<T>, Iterable<T> {
        private final Ordered entries = orderedEntries();
        private int index;
        private int last = -1;

        @Override
        public boolean hasNext() {
            return index < entries.size();
        }

        @Override
        @SuppressWarnings("unchecked")
        public T next() {
            if (!hasNext()) {
                throw new NoSuchElementException();
            }
            last = index++;
            return (T) entries.values()[last];
        }

        @Override
        public void remove() {
            if (last < 0) {
                throw new IllegalStateException("No element to remove");
            }
            VectorMap.this.remove(entries.vector(last));
            last = -1;
        }

        @Override
        public @NotNull Iterator<T> iterator() {
            return this;
        }
    }

    private static final class Key {
        private final int x;
        private final int y;
        private final int z;
        private final int hashCode;

        private Key(int x, int y, int z) {
            this.x = x;
            this.y = y;
            this.z = z;
            this.hashCode = 31 * (31 * x + y) + z;
        }

        private IrisBlockVector resolve(int rX, int rY, int rZ) {
            return new IrisBlockVector(rX + x, rY + y, rZ + z);
        }

        @Override
        public int hashCode() {
            return hashCode;
        }

        @Override
        public boolean equals(Object o) {
            if (!(o instanceof Key key)) return false;
            return x == key.x && y == key.y && z == key.z;
        }
    }
}
