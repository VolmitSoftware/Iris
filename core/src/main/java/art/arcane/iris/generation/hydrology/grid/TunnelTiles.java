package art.arcane.iris.generation.hydrology.grid;

import art.arcane.iris.generation.cave.field.TunnelProgram;
import art.arcane.iris.generation.cave.field.TunnelProgram.Masks;

import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.SequencedSet;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/** Bands are 128 blocks tall. A pregenerator supplies the MCA bounds, ordinary exploration uses 8 by 8 chunks. */
final class TunnelTiles implements AutoCloseable {
    private static final int TILE_BYTES = Masks.wordsFor(TunnelProgram.CELLS) * Long.BYTES;
    private static final int LIMIT = (int) Math.clamp(Runtime.getRuntime().maxMemory() / 64, 8 * TILE_BYTES, 96 << 20);
    private static final int MAX_PENDING = 16;
    private static final int REGION_BLOCKS = TunnelRegions.BLOCKS;
    private static final int REGION_WEIGHT = REGION_BLOCKS / TunnelProgram.BLOCKS * (REGION_BLOCKS / TunnelProgram.BLOCKS);
    // Even an empty band retains one gate bit per cell.
    private static final int MIN_REGION_BYTES = TunnelProgram.REGION_CELLS * TunnelProgram.REGION_CELLS * TunnelProgram.CELLS / Byte.SIZE;
    private static final int FORECAST_HITS = 64;
    private static final int FORECASTS_PER_REGION = 4;
    private static final boolean COUNTERS = Boolean.getBoolean("iris.generation.counters");
    private static final System.Logger LOG = System.getLogger(TunnelTiles.class.getName());

    private final Map<Tile, Cached> tiles = new LinkedHashMap<>(128, 0.75f, true);
    private final SequencedSet<Tile> pending = new LinkedHashSet<>();
    private final TunnelRegions regions = new TunnelRegions();
    private volatile boolean hasRegions;
    private final SequencedSet<Tile> attempted = new LinkedHashSet<>();
    private final ExecutorService worker;
    private final GridCompute owner;
    private final boolean exact;
    private boolean closed;
    private int retainedBytes;
    private int forecastBytes;
    // Only the single device worker accesses these transfer buffers.
    // OpenCL can supply full room masks even on a device limited to tunnel bounds.
    private final Masks[] buffers = new Masks[4];
    private long computed;
    private long hits;
    private long regionBands;
    private long regionHits;
    private long forecasts;
    private long usedForecasts;
    private long roomTiles;
    private long roomHits;

    TunnelTiles(GridCompute owner, boolean exact) {
        this(owner, exact, new ThreadPoolExecutor(1, 1, 0, TimeUnit.MILLISECONDS,
                new ArrayBlockingQueue<>(MAX_PENDING), Thread.ofPlatform().daemon().name("Iris tunnel tiles").factory()));
    }

    TunnelTiles(GridCompute owner, boolean exact, ExecutorService worker) {
        this.exact = exact;
        this.owner = owner;
        this.worker = worker;
    }

    synchronized void prepareRegion(Object runtime, int chunkX, int chunkZ) {
        if (!closed && LIMIT >= REGION_WEIGHT * TILE_BYTES * 2) {
            regions.announce(runtime, chunkX, chunkZ);
            hasRegions = !regions.isEmpty();
        }
    }

    synchronized void forgetRegions(Object runtime) {
        regions.forget(runtime);
        hasRegions = !regions.isEmpty();
    }

    boolean hasRegions() {
        return hasRegions;
    }

    /** No waiting on the device or a peer chunk. Cold and evicted bands use the CPU. */
    synchronized Masks lookup(Object runtime, TunnelProgram program, int x, int y, int z) {
        if (closed) {
            return null;
        }
        int align = -TunnelProgram.BLOCKS;
        boolean waiting = false;
        TunnelRegions.Region region = regions.at(runtime, x, z);
        if (region != null) {
            Tile band = new Tile(program.identity(), region.x, y & align, region.z, true);
            Cached existing = tiles.get(band);
            if (existing != null) {
                regionHits++;
                if (COUNTERS && program.room()) roomHits++;
                if (existing.forecast) {
                    existing.forecast = false;
                    forecastBytes -= existing.masks.bytes();
                    usedForecasts++;
                    markAttempted(band);
                }
                if (++existing.hits % FORECAST_HITS == 0 && pending.isEmpty()) {
                    forecast(runtime, region, program, band.y);
                }
                return existing.masks;
            }
            waiting = pending.contains(band);
            // Expand each shape and height at most once per region while it is in view.
            // Repeating a large survey for isolated cache misses would evict the active bands.
            if (!waiting && !attempted.contains(band) && pending.size() < MAX_PENDING / 2) {
                markAttempted(band);
                submit(band, program, false);
                waiting = true;
            }
        }
        // Exploration may already have filled this tile while the larger band is still in flight.
        Tile key = new Tile(program.identity(), x & align, y & align, z & align, false);
        Cached existing = tiles.get(key);
        if (existing != null) {
            hits++;
            if (COUNTERS && program.room()) roomHits++;
            return existing.masks;
        }
        if (!waiting && pending.size() < MAX_PENDING && !pending.contains(key)) {
            submit(key, program, false);
        }
        return null;
    }

    private void markAttempted(Tile band) {
        attempted.add(band);
        if (attempted.size() > 256) {
            attempted.removeFirst();
        }
    }

    /** Predict only popular layers and submit one at a time while the worker is idle. */
    private void forecast(Object runtime, TunnelRegions.Region current, TunnelProgram program, int y) {
        TunnelRegions.Region next = regions.next(runtime, current);
        if (next == null || next.forecasts >= FORECASTS_PER_REGION || forecastBytes + MIN_REGION_BYTES > LIMIT / 8) {
            return;
        }
        Tile band = new Tile(program.identity(), next.x, y, next.z, true);
        if (!attempted.contains(band) && !tiles.containsKey(band)) {
            next.forecasts++;
            submit(band, program, true);
        }
    }

    private void submit(Tile tile, TunnelProgram program, boolean forecast) {
        pending.add(tile);
        worker.execute(() -> {
            try {
                produce(tile, program, forecast);
            } finally {
                synchronized (this) {
                    pending.remove(tile);
                }
            }
        });
    }

    private void produce(Tile tile, TunnelProgram program, boolean forecast) {
        boolean full = exact || program.room();
        int slot = (tile.region ? 2 : 0) + (full ? 1 : 0);
        Masks result = buffers[slot];
        if (result == null) {
            buffers[slot] = result = new Masks(tile.region, full);
        }
        if (!owner.computeTunnels(program, tile.x, tile.y, tile.z, result)) {
            return;
        }
        // Check the representation that the carver will actually read, including packing.
        Masks cached = result.compact();
        if (!program.verify(tile.x, tile.y, tile.z, cached)) {
            LOG.log(System.Logger.Level.WARNING, "GPU tunnel mask failed its precision check. Using CPU for tunnels.");
            close();
            return;
        }
        synchronized (this) {
            // Unused predictions can occupy at most an eighth of the existing cache budget.
            if (closed || forecast && forecastBytes + cached.bytes() > LIMIT / 8) {
                return;
            }
            while (retainedBytes + cached.bytes() > LIMIT || tiles.size() >= 2048) {
                Tile oldest = tiles.keySet().iterator().next();
                Cached removed = tiles.remove(oldest);
                retainedBytes -= removed.masks.bytes();
                if (removed.forecast) {
                    forecastBytes -= removed.masks.bytes();
                }
            }
            if (forecast) {
                forecastBytes += cached.bytes();
                forecasts++;
            }
            if (program.room()) {
                if (++roomTiles == 1) {
                    String api = owner.usesMetalTunnels() ? "Metal" : "OpenCL";
                    LOG.log(System.Logger.Level.INFO, "Iris using " + api + " for cavern masks");
                }
            } else if (computed + regionBands == roomTiles && owner.usesMetalTunnels()) {
                LOG.log(System.Logger.Level.INFO, "Iris using Metal for tunnel masks");
            }
            tiles.put(tile, new Cached(cached, forecast));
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
        LOG.log(System.Logger.Level.INFO, "Iris GPU tunnel tiles " + computed + ", chunk band hits " + hits
                + ", complete MCA bands " + regionBands + ", MCA chunk band hits " + regionHits
                + ", retained bytes " + retainedBytes + ", MCA bands prefetched " + forecasts
                + ", prefetched bands used " + usedForecasts + ", cavern tiles " + roomTiles + ", cavern hits " + roomHits);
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
        hasRegions = false;
        attempted.clear();
        if (COUNTERS) {
            report();
        }
    }

    // A cache key must not hold a pack or world open after its engine closes.
    private record Tile(Object id, int x, int y, int z, boolean region) {
    }

    private static final class Cached {
        final Masks masks;
        boolean forecast;
        int hits;

        Cached(Masks masks, boolean forecast) {
            this.masks = masks;
            this.forecast = forecast;
        }
    }
}
