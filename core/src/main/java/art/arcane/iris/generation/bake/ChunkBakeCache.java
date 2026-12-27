package art.arcane.iris.generation.bake;

import art.arcane.iris.generation.cache.ConcurrentClockCache;
import art.arcane.iris.generation.memory.CacheMeter;
import art.arcane.iris.generation.memory.ChunksInFlight;
import art.arcane.iris.generation.memory.ClockCacheParticipant;
import art.arcane.iris.generation.memory.MemoryBudget;
import art.arcane.iris.generation.runtime.ThreadSlots;
import art.arcane.iris.generation.stream.ProvisionalSampling;
import art.arcane.volmlib.util.stream.ProceduralStream;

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
    private final ThreadSlots<Passing> passing = new ThreadSlots<>(Passing::new);
    private volatile int generation;

    public ChunkBakeCache(PlaneSource source) {
        this.source = Objects.requireNonNull(source, "Bake plane source");
        this.entries = new ConcurrentClockCache<>(ConcurrentClockCache.WAYS);
        this.participant = new ClockCacheParticipant<>("Chunk bake planes", entries, ChunkPlanes::weightBytes,
                ChunkPlanes.allPlanesBytes(), ChunksInFlight.COUNT, meter);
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

    /**
     * A column of an object plane inside a sparse scope. It fills no plane, but the thread keeps the last columns, because
     * whoever asks about a place asks several questions that need its region and biome.
     */
    public Object passing(BakePlane plane, int blockX, int blockZ, ProceduralStream<?> scalar) {
        Passing last = passing.get();
        int current = generation;
        long key = key(blockX, blockZ);
        int slot = Passing.slot(key);
        Object known = last.get(plane, key, slot, current);
        if (known != null) {
            return known;
        }
        int index = ((blockZ & 15) << 4) | (blockX & 15);
        ChunkPlanes.Plane values = readyPlane(plane, blockX >> 4, blockZ >> 4, index);
        if (values != null) {
            return values.objectAt(index);
        }
        long revision = ProvisionalSampling.revision();
        Object value = scalar.get(blockX, blockZ);
        if (revision == ProvisionalSampling.revision()) {
            last.remember(plane, key, slot, value, current);
        }
        return value;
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

    /** The thread's own planes of a chunk go first: the shared cache may have dropped them, and with them the columns baked so far. */
    private ChunkPlanes remembered(int chunkX, int chunkZ) {
        long key = key(chunkX, chunkZ);
        int slot = Recent.slot(chunkX, chunkZ);
        Recent last = recent.get();
        int current = generation;
        ChunkPlanes planes = last.get(key, slot, current);
        if (planes == null) {
            planes = planes(chunkX, chunkZ);
            last.remember(key, slot, planes, current);
        }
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

    private static final class Passing {
        private static final int SLOT_BITS = 10;

        private final long[][] keys = new long[BakePlane.PLANES.length][];
        private final Object[][] values = new Object[BakePlane.PLANES.length][];
        private int generation = -1;

        private static int slot(long key) {
            return (int) (key * 0x9E3779B97F4A7C15L >>> Long.SIZE - SLOT_BITS);
        }

        private Object get(BakePlane plane, long key, int slot, int generation) {
            long[] known = this.generation == generation ? keys[plane.ordinal()] : null;
            return known != null && known[slot] == key ? values[plane.ordinal()][slot] : null;
        }

        private void remember(BakePlane plane, long key, int slot, Object value, int generation) {
            if (this.generation != generation) {
                Arrays.fill(keys, null);
                Arrays.fill(values, null);
                this.generation = generation;
            }
            if (keys[plane.ordinal()] == null) {
                keys[plane.ordinal()] = new long[1 << SLOT_BITS];
                values[plane.ordinal()] = new Object[1 << SLOT_BITS];
            }
            keys[plane.ordinal()][slot] = key;
            values[plane.ordinal()][slot] = value;
        }
    }
}
