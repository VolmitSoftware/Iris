package art.arcane.iris.generation.bake;

import art.arcane.iris.generation.cache.ConcurrentClockCache;
import art.arcane.iris.generation.memory.CacheMeter;
import art.arcane.iris.generation.memory.ClockCacheParticipant;
import art.arcane.iris.generation.memory.MemoryBudget;
import art.arcane.iris.generation.runtime.ThreadSlots;
import art.arcane.iris.generation.stream.ProvisionalSampling;

import java.util.Arrays;
import java.util.Objects;

public final class ChunkBakeCache {
    private static final int RECENT_SLOTS = 16;
    private static final ThreadLocal<int[]> SPARSE = ThreadLocal.withInitial(() -> new int[1]);

    private final PlaneSource source;
    private final ConcurrentClockCache<ChunkPlanes> entries;
    private final CacheMeter meter = new CacheMeter();
    private final ClockCacheParticipant<ChunkPlanes> participant;
    private final ThreadSlots<Recent> recent = new ThreadSlots<>(Recent::new);
    private volatile int generation;

    public ChunkBakeCache(PlaneSource source) {
        this.source = Objects.requireNonNull(source, "Bake plane source");
        this.entries = new ConcurrentClockCache<>(ConcurrentClockCache.WAYS);
        this.participant = new ClockCacheParticipant<>("Chunk bake planes", entries, ChunkPlanes::weightBytes,
                ChunkPlanes.allPlanesBytes(), meter);
    }

    /**
     * The budget participant for this cache. The cache keeps it reachable for as long as the cache lives.
     */
    public MemoryBudget.Participant participant() {
        return participant;
    }

    public int capacity() {
        return entries.capacity();
    }

    public synchronized void clear() {
        generation++;
        entries.forEach(ChunkPlanes::release);
        entries.clear();
    }

    public long[] census() {
        long[] counts = new long[BakePlane.PLANES.length + 1];
        entries.forEach(planes -> {
            counts[BakePlane.PLANES.length]++;
            for (BakePlane plane : BakePlane.PLANES) {
                if (planes.planeIfPresent(plane) != null) {
                    counts[plane.ordinal()]++;
                }
            }
        });
        return counts;
    }

    /**
     * The plane when column {@code index} is already baked, counted as a hit; null otherwise.
     */
    public ChunkPlanes.Plane readyPlane(BakePlane plane, int chunkX, int chunkZ, int index) {
        ChunkPlanes.Plane values = planeIfPresent(plane, chunkX, chunkZ);
        if (values == null || !values.ready(index)) {
            return null;
        }
        meter.hit();
        return values;
    }

    public ChunkPlanes.Plane planeIfPresent(BakePlane plane, int chunkX, int chunkZ) {
        long key = key(chunkX, chunkZ);
        int slot = Recent.slot(chunkX, chunkZ);
        Recent last = recent.get();
        int current = generation;
        ChunkPlanes planes = last.get(key, slot, current);
        if (planes == null) {
            planes = entries.get(key);
            if (planes == null) {
                return null;
            }
            last.remember(key, slot, planes, current);
        }
        return planes.planeIfPresent(plane);
    }

    public ChunkPlanes.Plane plane(BakePlane plane, int chunkX, int chunkZ) {
        return planes(chunkX, chunkZ).plane(plane);
    }

    public Object complete(BakePlane plane, int chunkX, int chunkZ) {
        return remembered(chunkX, chunkZ).complete(plane, source, meter);
    }

    public void fillColumns(BakePlane plane, int chunkX, int chunkZ, long[] columns, Object target) {
        remembered(chunkX, chunkZ).plane(plane).fillColumns(source, chunkX, chunkZ, columns, target, meter);
    }

    /**
     * Records columns computed outside the cache for one of its planes.
     */
    public void missed(long columns, long nanos) {
        meter.misses(columns, nanos);
    }

    public boolean memoAllowed() {
        return SPARSE.get()[0] == 0 && !source.mainThread();
    }

    public void storeDouble(BakePlane plane, int blockX, int blockZ, double value, long revision, long nanos) {
        meter.miss(nanos);
        if (revision != ProvisionalSampling.revision()) {
            return;
        }
        remembered(blockX >> 4, blockZ >> 4).plane(plane).storeDouble(((blockZ & 15) << 4) | (blockX & 15), value);
    }

    public void storeObject(BakePlane plane, int blockX, int blockZ, Object value, long revision, long nanos) {
        meter.miss(nanos);
        if (revision != ProvisionalSampling.revision()) {
            return;
        }
        remembered(blockX >> 4, blockZ >> 4).plane(plane).storeObject(((blockZ & 15) << 4) | (blockX & 15), value);
    }

    private ChunkPlanes planes(int chunkX, int chunkZ) {
        long key = key(chunkX, chunkZ);
        ChunkPlanes existing = entries.get(key);
        return existing != null ? existing : entries.putIfAbsent(key, new ChunkPlanes(chunkX, chunkZ));
    }

    private ChunkPlanes remembered(int chunkX, int chunkZ) {
        int current = generation;
        ChunkPlanes planes = planes(chunkX, chunkZ);
        recent.get().remember(key(chunkX, chunkZ), Recent.slot(chunkX, chunkZ), planes, current);
        return planes;
    }

    public static void enterSparse() {
        SPARSE.get()[0]++;
    }

    public static void exitSparse() {
        SPARSE.get()[0]--;
    }

    public static boolean inSparseScope() {
        return SPARSE.get()[0] > 0;
    }

    public static long key(int chunkX, int chunkZ) {
        return ((long) chunkX << 32) ^ (chunkZ & 0xffffffffL);
    }

    private static final class Recent {
        private final long[] keys = new long[RECENT_SLOTS];
        private final ChunkPlanes[] planes = new ChunkPlanes[RECENT_SLOTS];
        private int generation = -1;

        private static int slot(int chunkX, int chunkZ) {
            return ((chunkZ & 3) << 2) | (chunkX & 3);
        }

        private ChunkPlanes get(long key, int slot, int generation) {
            return this.generation == generation && keys[slot] == key ? planes[slot] : null;
        }

        private void remember(long key, int slot, ChunkPlanes value, int generation) {
            if (this.generation != generation) {
                Arrays.fill(planes, null);
                this.generation = generation;
            }
            keys[slot] = key;
            planes[slot] = value;
        }
    }
}
