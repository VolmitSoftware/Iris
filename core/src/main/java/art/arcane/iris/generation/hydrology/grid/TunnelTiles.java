package art.arcane.iris.generation.hydrology.grid;

import art.arcane.iris.generation.cave.field.TunnelProgram;
import art.arcane.iris.generation.cave.field.TunnelProgram.Masks;

import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.SequencedSet;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/** Bands are 128 blocks tall. A pregenerator supplies the MCA bounds, ordinary exploration uses 8 by 8 chunks. */
final class TunnelTiles implements AutoCloseable {
    private static final int TILE_BYTES = Masks.wordsFor(TunnelProgram.CELLS) * Long.BYTES;
    private static final int LIMIT = (int) Math.clamp(Runtime.getRuntime().maxMemory() / 64, 8 * TILE_BYTES, 96 << 20);
    private static final int MAX_PENDING = 16;
    private static final int REGION_BLOCKS = 512;
    private static final int REGION_WEIGHT = REGION_BLOCKS / TunnelProgram.BLOCKS * (REGION_BLOCKS / TunnelProgram.BLOCKS);
    private static final boolean COUNTERS = Boolean.getBoolean("iris.generation.counters");
    private static final System.Logger LOG = System.getLogger(TunnelTiles.class.getName());

    private final Map<Tile, Masks> tiles = new LinkedHashMap<>(128, 0.75f, true);
    private final SequencedSet<Tile> pending = new LinkedHashSet<>();
    private final SequencedSet<Long> regions = new LinkedHashSet<>();
    private final SequencedSet<Tile> attempted = new LinkedHashSet<>();
    private final ThreadPoolExecutor worker = new ThreadPoolExecutor(1, 1, 0, TimeUnit.MILLISECONDS,
            new ArrayBlockingQueue<>(MAX_PENDING), Thread.ofPlatform().daemon().name("Iris tunnel tiles").factory());
    private final GridCompute owner;
    private final boolean exact;
    private boolean closed;
    private int retainedBytes;
    // Only the single device worker accesses these transfer buffers.
    private Masks tileBuffer;
    private Masks regionBuffer;
    private long computed;
    private long hits;
    private long regionBands;
    private long regionHits;

    TunnelTiles(GridCompute owner, boolean exact) {
        this.exact = exact;
        this.owner = owner;
    }

    /** A hint about batch size only. Seeds and packs are always isolated by the shape's identity. */
    synchronized void prepareRegion(int chunkX, int chunkZ) {
        if (!closed && LIMIT >= REGION_WEIGHT * TILE_BYTES * 2 && ((chunkX | chunkZ) & 31) == 0) {
            regions.addLast(region(chunkX << 4, chunkZ << 4));
            if (regions.size() > 8) {
                regions.removeFirst();
            }
        }
    }

    private static long region(int x, int z) {
        return ((long) (x >> 9) << 32) | ((z >> 9) & 0xffffffffL);
    }

    /** No waiting on the device or a peer chunk. Cold and evicted bands use the CPU. */
    synchronized Masks lookup(TunnelProgram program, int x, int y, int z) {
        if (closed) {
            return null;
        }
        int align = -TunnelProgram.BLOCKS;
        if (!regions.isEmpty() && regions.contains(region(x, z))) {
            Tile band = new Tile(program.identity(), x & -REGION_BLOCKS, y & align, z & -REGION_BLOCKS, true);
            Masks existing = tiles.get(band);
            if (existing != null) {
                regionHits++;
                return existing;
            }
            if (pending.contains(band)) {
                return null;
            }
            // Expand each shape and height at most once per region while it is in view.
            // Repeating a large survey for isolated cache misses would evict the active bands.
            if (!attempted.contains(band) && pending.size() < MAX_PENDING / 2) {
                attempted.add(band);
                if (attempted.size() > 256) {
                    attempted.removeFirst();
                }
                submit(band, program);
                return null;
            }
        }
        Tile key = new Tile(program.identity(), x & align, y & align, z & align, false);
        Masks existing = tiles.get(key);
        if (existing != null) {
            hits++;
            return existing;
        }
        if (pending.size() < MAX_PENDING && !pending.contains(key)) {
            submit(key, program);
        }
        return null;
    }

    private void submit(Tile tile, TunnelProgram program) {
        pending.add(tile);
        worker.execute(() -> {
            try {
                produce(tile, program);
            } finally {
                synchronized (this) {
                    pending.remove(tile);
                }
            }
        });
    }

    private void produce(Tile tile, TunnelProgram program) {
        Masks result = tile.region ? regionBuffer : tileBuffer;
        if (result == null) {
            result = new Masks(tile.region, exact);
            if (exact) {
                // Exact results are copied into a smaller representation before publication.
                if (tile.region) {
                    regionBuffer = result;
                } else {
                    tileBuffer = result;
                }
            }
        }
        if (!owner.computeTunnels(program, tile.x, tile.y, tile.z, result)) {
            return;
        }
        if (!program.verify(tile.x, tile.y, tile.z, result)) {
            LOG.log(System.Logger.Level.WARNING, "OpenCL tunnel mask failed its precision check. Using CPU for tunnels.");
            close();
            return;
        }
        Masks cached = result.compact();
        synchronized (this) {
            if (closed) {
                return;
            }
            while (retainedBytes + cached.bytes() > LIMIT || tiles.size() >= 2048) {
                Tile oldest = tiles.keySet().iterator().next();
                retainedBytes -= tiles.remove(oldest).bytes();
            }
            tiles.put(tile, cached);
            retainedBytes += cached.bytes();
            if (tile.region) {
                regionBands++;
            } else {
                computed++;
            }
            if (COUNTERS && ((regionBands + computed) & 1023) == 0) {
                report();
            }
        }
    }

    private void report() {
        LOG.log(System.Logger.Level.INFO, "Iris OpenCL tunnel tiles " + computed + ", chunk band hits " + hits
                + ", complete MCA bands " + regionBands + ", MCA chunk band hits " + regionHits
                + ", retained bytes " + retainedBytes);
    }

    @Override
    public synchronized void close() {
        if (closed) {
            return;
        }
        closed = true;
        worker.shutdownNow();
        pending.clear();
        tiles.clear();
        regions.clear();
        attempted.clear();
        if (COUNTERS) {
            report();
        }
    }

    // A cache key must not hold a pack or world open after its engine closes.
    private record Tile(Object id, int x, int y, int z, boolean region) {
    }
}
