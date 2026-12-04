package art.arcane.iris.generation.mantle;

import art.arcane.iris.generation.cache.ConcurrentClockCache;
import art.arcane.iris.generation.cache.HeapBytes;
import art.arcane.iris.generation.memory.CacheMeter;
import art.arcane.iris.generation.memory.ClockCacheParticipant;
import art.arcane.iris.generation.memory.MemoryBudget;

import java.lang.invoke.MethodHandles;
import java.lang.invoke.VarHandle;
import java.util.Arrays;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReferenceArray;

/**
 * Shares the adaptive cave planes' 8-block density lattice between neighbouring chunks. Every lattice column on a
 * chunk edge is sampled by two chunks and every corner by four, with identical coordinates and carver noise, so a
 * value computed once is reused bit for bit. Racing writers store the same value. Both column caches are sized by
 * the memory budget.
 */
final class CaveDensityGrid {
    static final int LATTICE_SHIFT = 3;
    private static final int SEGMENT_SHIFT = 5;
    private static final int SEGMENT_SIZE = 1 << SEGMENT_SHIFT;
    private static final long COORDINATE_MASK = 0xFFFFFFL;
    private static final VarHandle VALUES = MethodHandles.arrayElementVarHandle(double[].class);
    private static final AtomicInteger OWNERS = new AtomicInteger();

    private final ConcurrentClockCache<Column> columns = new ConcurrentClockCache<>(ConcurrentClockCache.WAYS);
    private final ConcurrentClockCache<Column> warpColumns = new ConcurrentClockCache<>(ConcurrentClockCache.WAYS);
    private final ConcurrentHashMap<Object, Owner> owners = new ConcurrentHashMap<>();
    private final CacheMeter densityMeter = new CacheMeter();
    private final CacheMeter warpMeter = new CacheMeter();
    private final ClockCacheParticipant<Column> densityParticipant;
    private final ClockCacheParticipant<Column> warpParticipant;
    private final MemoryBudget budget;

    /**
     * @param height the world height in blocks, used to size the caches before any column has been filled
     */
    CaveDensityGrid(int height) {
        this(height, MemoryBudget.get());
    }

    CaveDensityGrid(int height, MemoryBudget budget) {
        long filledColumn = Column.filledBytes(height);
        densityParticipant = new ClockCacheParticipant<>("Cave density columns", columns, Column::retainedBytes, filledColumn, densityMeter);
        warpParticipant = new ClockCacheParticipant<>("Cave warp columns", warpColumns, Column::retainedBytes, filledColumn, warpMeter);
        this.budget = budget;
        budget.register(densityParticipant);
        budget.register(warpParticipant);
    }

    Owner owner(Object fieldKey) {
        return owners.computeIfAbsent(fieldKey, ignored -> new Owner(OWNERS.getAndIncrement()));
    }

    Column column(Owner owner, int height, int latticeX, int latticeZ) {
        return column(columns, owner, height, latticeX, latticeZ);
    }

    Column warpColumn(Owner owner, int height, int latticeX, int latticeZ) {
        return column(warpColumns, owner, height, latticeX, latticeZ);
    }

    void clear() {
        columns.clear();
        warpColumns.clear();
        owners.clear();
    }

    void close() {
        clear();
        budget.unregister(densityParticipant);
        budget.unregister(warpParticipant);
    }

    CacheMeter densityMeter() {
        return densityMeter;
    }

    CacheMeter warpMeter() {
        return warpMeter;
    }

    MemoryBudget.Participant densityParticipant() {
        return densityParticipant;
    }

    private static Column column(ConcurrentClockCache<Column> cache, Owner owner, int height, int latticeX, int latticeZ) {
        long key = (long) (owner.id & 0xFFFF) << 48 | (latticeX & COORDINATE_MASK) << 24 | (latticeZ & COORDINATE_MASK);
        Column cached = cache.get(key);
        if (cached == null) {
            cached = cache.putIfAbsent(key, new Column(owner, latticeX, latticeZ, height));
        }
        return cached.matches(owner, latticeX, latticeZ) ? cached : null;
    }

    static final class Owner {
        private final int id;

        private Owner(int id) {
            this.id = id;
        }
    }

    static final class Column {
        private final Owner owner;
        private final int latticeX;
        private final int latticeZ;
        private final AtomicReferenceArray<double[]> segments;

        private Column(Owner owner, int latticeX, int latticeZ, int height) {
            this.owner = owner;
            this.latticeX = latticeX;
            this.latticeZ = latticeZ;
            segments = new AtomicReferenceArray<>(Math.ceilDiv(Math.max(1, height), SEGMENT_SIZE));
        }

        static long filledBytes(int height) {
            long segmentCount = Math.ceilDiv(Math.max(1, height), SEGMENT_SIZE);
            return shellBytes(segmentCount) + segmentCount * HeapBytes.array(SEGMENT_SIZE, Double.BYTES);
        }

        long retainedBytes() {
            long bytes = shellBytes(segments.length());
            for (int segment = 0; segment < segments.length(); segment++) {
                if (segments.getPlain(segment) != null) {
                    bytes += HeapBytes.array(SEGMENT_SIZE, Double.BYTES);
                }
            }
            return bytes;
        }

        private static long shellBytes(long segmentCount) {
            return HeapBytes.object(HeapBytes.references(2L) + 2L * Integer.BYTES)
                    + HeapBytes.object(HeapBytes.REFERENCE) + HeapBytes.array(segmentCount, HeapBytes.REFERENCE);
        }

        boolean matches(Owner owner, int latticeX, int latticeZ) {
            return this.owner == owner && this.latticeX == latticeX && this.latticeZ == latticeZ;
        }

        double get(int y) {
            int segment = y >> SEGMENT_SHIFT;
            if (segment >= segments.length()) {
                return Double.NaN;
            }
            double[] values = segments.getAcquire(segment);
            return values == null ? Double.NaN : (double) VALUES.getOpaque(values, y & (SEGMENT_SIZE - 1));
        }

        void set(int y, double value) {
            int segment = y >> SEGMENT_SHIFT;
            if (segment >= segments.length()) {
                return;
            }
            double[] values = segments.getAcquire(segment);
            if (values == null) {
                double[] created = new double[SEGMENT_SIZE];
                Arrays.fill(created, Double.NaN);
                double[] published = segments.compareAndExchange(segment, null, created);
                values = published == null ? created : published;
            }
            VALUES.setOpaque(values, y & (SEGMENT_SIZE - 1), value);
        }
    }
}
