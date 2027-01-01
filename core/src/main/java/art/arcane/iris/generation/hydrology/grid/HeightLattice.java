package art.arcane.iris.generation.hydrology.grid;

import art.arcane.iris.generation.cache.HeapBytes;
import art.arcane.iris.generation.memory.CacheMeter;
import art.arcane.iris.generation.memory.ChunksInFlight;
import art.arcane.iris.generation.memory.MemoryBudget;

import java.util.Arrays;
import java.util.Objects;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReferenceArray;

public final class HeightLattice {
    private static final int TILE_SHIFT = 5;
    private static final int COLUMN_TILE_SHIFT = 3;
    private static final CompletableFuture<Void> READY = CompletableFuture.completedFuture(null);
    private static final int[] NO_NODES = new int[0];
    private static final Tile[] NO_TILES = new Tile[0];

    private final HydrologyTerrainSource source;
    private final int cell;
    private final boolean baseOnly;
    private final int tileShift;
    private final int tileMask;
    private final int tileCells;
    private final long tileBytes;
    private final ConcurrentHashMap<Long, Tile> tiles;
    /** Every kept tile, the next to go first. One used since it was queued gets another turn. */
    private final ConcurrentLinkedQueue<Tile> order;
    private final AtomicLong clock;
    private final AtomicBoolean evicting;
    private final HeightLattice columns;
    private final CacheMeter meter;
    private final Participant participant;
    private volatile long limitBytes = Long.MAX_VALUE;

    public HeightLattice(HydrologyTerrainSource source, int cell, boolean baseOnly) {
        this(source, cell, baseOnly, MemoryBudget.get());
    }

    public HeightLattice(HydrologyTerrainSource source, int cell, boolean baseOnly, MemoryBudget budget) {
        this(source, cell, baseOnly, TILE_SHIFT, budget, new HeightLattice(source, 1, baseOnly, COLUMN_TILE_SHIFT, budget, null));
    }

    private HeightLattice(HydrologyTerrainSource source, int cell, boolean baseOnly, int tileShift, MemoryBudget budget, HeightLattice columns) {
        if (cell <= 0) {
            throw new IllegalArgumentException("Invalid lattice cell=" + cell);
        }
        this.source = Objects.requireNonNull(source, "source");
        this.cell = cell;
        this.baseOnly = baseOnly;
        this.tileShift = tileShift;
        this.tileMask = (1 << tileShift) - 1;
        this.tileCells = 1 << (2 * tileShift);
        this.tileBytes = Tile.retainedBytes(tileCells);
        this.tiles = new ConcurrentHashMap<>();
        this.order = new ConcurrentLinkedQueue<>();
        this.clock = new AtomicLong();
        this.evicting = new AtomicBoolean();
        this.columns = columns;
        this.meter = new CacheMeter();
        this.participant = new Participant((columns == null ? "Hydrology column lattice " : "Hydrology lattice ") + cell);
        budget.register(participant);
    }

    public int cell() {
        return cell;
    }

    public HydrologyTerrainSource source() {
        return source;
    }

    public void fill(int cellX0, int cellZ0, int width, int depth, HydrologySampleBuffer out) {
        fill(cellX0, cellZ0, width, depth, 1, out);
    }

    public void fill(int cellX0, int cellZ0, int width, int depth, int stride, HydrologySampleBuffer out) {
        if (width <= 0 || depth <= 0 || stride <= 0) {
            throw new IllegalArgumentException("Invalid lattice fill width=" + width + " depth=" + depth + " stride=" + stride);
        }
        int count = Math.multiplyExact(width, depth);
        requireCapacity(out, count);
        checkBlockRange(cellX0, width, stride);
        checkBlockRange(cellZ0, depth, stride);
        resolve(new Span(cellX0, cellZ0, width, stride), count, out);
    }

    public void fill(int[] cellXs, int[] cellZs, HydrologySampleBuffer out) {
        if (cellXs.length != cellZs.length) {
            throw new IllegalArgumentException("Lattice fill has " + cellXs.length + " x cells and " + cellZs.length + " z cells");
        }
        requireCapacity(out, cellXs.length);
        for (int index = 0; index < cellXs.length; index++) {
            Math.multiplyExact(cellXs[index], cell);
            Math.multiplyExact(cellZs[index], cell);
        }
        resolve(new Scatter(cellXs, cellZs), cellXs.length, out);
    }

    public void sampleColumns(int[] xs, int[] zs, HydrologySampleBuffer out) {
        if (xs.length != zs.length) {
            throw new IllegalArgumentException("Column sample has " + xs.length + " x and " + zs.length + " z coordinates");
        }
        requireCapacity(out, xs.length);
        if (xs.length == 0) {
            return;
        }
        if (columns == null) {
            source.sample(xs, zs, out, baseOnly);
            return;
        }
        columns.resolve(new Scatter(xs, zs), xs.length, out);
    }

    private void resolve(Nodes nodes, int count, HydrologySampleBuffer out) {
        Pass pass = new Pass(nodes, out, clock.incrementAndGet());
        int[] open = null;
        int remaining = count;
        while (remaining > 0) {
            open = pass.run(open, remaining);
            remaining = open == null ? 0 : open.length;
        }
        evictOverflow();
    }

    private static void requireCapacity(HydrologySampleBuffer out, int count) {
        if (out.height().length < count) {
            throw new IllegalArgumentException("Sample buffer capacity " + out.height().length + " is below " + count);
        }
    }

    private void checkBlockRange(int cell0, int extent, int stride) {
        Math.multiplyExact(cell0, cell);
        Math.multiplyExact(Math.addExact(cell0, Math.multiplyExact(extent - 1, stride)), cell);
    }

    private Tile tile(int tileX, int tileZ, long stamp) {
        Long key = key(tileX, tileZ);
        Tile known = tiles.get(key);
        if (known == null) {
            Tile created = new Tile(key, tileCells, stamp);
            known = tiles.putIfAbsent(key, created);
            if (known == null) {
                order.add(created);
                return created;
            }
        }
        known.used = stamp;
        return known;
    }

    MemoryBudget.Participant participant() {
        return participant;
    }

    long tileBytes() {
        return tileBytes;
    }

    private long weightBytes() {
        return tiles.size() * tileBytes;
    }

    private void evictOverflow() {
        if (weightBytes() <= limitBytes || !evicting.compareAndSet(false, true)) {
            return;
        }
        try {
            for (int turns = 2 * tiles.size(); turns > 0 && weightBytes() > limitBytes; turns--) {
                Tile oldest = order.poll();
                if (oldest == null) {
                    return;
                }
                long used = oldest.used;
                if (oldest.pending.get() != 0 || used != oldest.queued) {
                    oldest.queued = used;
                    order.add(oldest);
                } else {
                    tiles.remove(oldest.key, oldest);
                }
            }
        } finally {
            evicting.set(false);
        }
    }

    static long key(int cellX, int cellZ) {
        long packed = ((long) cellX << 32) | (cellZ & 0xFFFFFFFFL);
        long mixed = (packed ^ (packed >>> 30)) * 0xbf58476d1ce4e5b9L;
        mixed = (mixed ^ (mixed >>> 27)) * 0x94d049bb133111ebL;
        return mixed ^ (mixed >>> 31);
    }

    private static boolean await(CompletableFuture<Void> batch) {
        if (!batch.isDone()) {
            try {
                batch.get();
            } catch (ExecutionException | CancellationException failure) {
                return false;
            } catch (InterruptedException interruption) {
                Thread.currentThread().interrupt();
                throw new CancellationException("Hydrology lattice wait interrupted.");
            }
        }
        return !batch.isCompletedExceptionally();
    }

    private final class Pass {
        private final Nodes nodes;
        private final HydrologySampleBuffer out;
        private final long stamp;
        private int[] claimedIndex = NO_NODES;
        private Tile[] claimedTile = NO_TILES;
        private int[] claimedLocal = NO_NODES;
        private int claimed;
        private CompletableFuture<Void> batch;
        private int[] waitingIndex = NO_NODES;
        private Tile[] waitingTile = NO_TILES;
        private int[] waitingLocal = NO_NODES;
        private int waiting;
        private Tile current;
        private int currentX;
        private int currentZ;

        private Pass(Nodes nodes, HydrologySampleBuffer out, long stamp) {
            this.nodes = nodes;
            this.out = out;
            this.stamp = stamp;
        }

        private int[] run(int[] open, int remaining) {
            claimed = 0;
            waiting = 0;
            batch = null;
            for (int position = 0; position < remaining; position++) {
                visit(open == null ? position : open[position]);
            }
            meter.hits(remaining - claimed - waiting);
            if (claimed > 0) {
                sample(batch);
            }
            return awaitWaiting();
        }

        private void visit(int index) {
            int cellX = nodes.cellX(index);
            int cellZ = nodes.cellZ(index);
            Tile tile = tileOf(cellX >> tileShift, cellZ >> tileShift);
            int local = ((cellZ & tileMask) << tileShift) | (cellX & tileMask);
            while (true) {
                CompletableFuture<Void> mark = tile.marks.get(local);
                if (mark == READY) {
                    tile.copy(local, out, index);
                    return;
                }
                if (mark != null) {
                    addWaiting(index, tile, local);
                    return;
                }
                if (batch == null) {
                    batch = new CompletableFuture<>();
                }
                if (tile.marks.compareAndSet(local, null, batch)) {
                    tile.pending.incrementAndGet();
                    addClaimed(index, tile, local);
                    return;
                }
            }
        }

        private Tile tileOf(int tileX, int tileZ) {
            if (current == null || currentX != tileX || currentZ != tileZ) {
                current = tile(tileX, tileZ, stamp);
                currentX = tileX;
                currentZ = tileZ;
            }
            return current;
        }

        private void sample(CompletableFuture<Void> batch) {
            try {
                int[] xs = new int[claimed];
                int[] zs = new int[claimed];
                for (int position = 0; position < claimed; position++) {
                    xs[position] = nodes.cellX(claimedIndex[position]) * cell;
                    zs[position] = nodes.cellZ(claimedIndex[position]) * cell;
                }
                HydrologySampleBuffer samples = new HydrologySampleBuffer(claimed);
                long started = System.nanoTime();
                source.sample(xs, zs, samples, baseOnly);
                meter.misses(claimed, System.nanoTime() - started);
                for (int position = 0; position < claimed; position++) {
                    Tile tile = claimedTile[position];
                    int local = claimedLocal[position];
                    tile.store(local, samples, position);
                    tile.marks.set(local, READY);
                    tile.pending.decrementAndGet();
                    samples.copyTo(out, position, claimedIndex[position]);
                }
                batch.complete(null);
            } catch (Throwable failure) {
                try {
                    release(batch);
                } finally {
                    batch.completeExceptionally(failure);
                }
                throw failure;
            }
        }

        private void release(CompletableFuture<Void> batch) {
            for (int position = 0; position < claimed; position++) {
                Tile tile = claimedTile[position];
                if (tile.marks.compareAndSet(claimedLocal[position], batch, null)) {
                    tile.pending.decrementAndGet();
                }
            }
        }

        private int[] awaitWaiting() {
            int[] open = null;
            int unresolved = 0;
            for (int position = 0; position < waiting; position++) {
                Tile tile = waitingTile[position];
                int local = waitingLocal[position];
                CompletableFuture<Void> mark = tile.marks.get(local);
                if (mark != READY && (mark == null || !await(mark) || tile.marks.get(local) != READY)) {
                    if (open == null) {
                        open = new int[waiting - position];
                    }
                    open[unresolved++] = waitingIndex[position];
                    continue;
                }
                tile.copy(local, out, waitingIndex[position]);
            }
            return open == null ? null : Arrays.copyOf(open, unresolved);
        }

        private void addClaimed(int index, Tile tile, int local) {
            if (claimed == claimedIndex.length) {
                int grown = Math.max(16, claimed * 2);
                claimedIndex = Arrays.copyOf(claimedIndex, grown);
                claimedTile = Arrays.copyOf(claimedTile, grown);
                claimedLocal = Arrays.copyOf(claimedLocal, grown);
            }
            claimedIndex[claimed] = index;
            claimedTile[claimed] = tile;
            claimedLocal[claimed] = local;
            claimed++;
        }

        private void addWaiting(int index, Tile tile, int local) {
            if (waiting == waitingIndex.length) {
                int grown = Math.max(16, waiting * 2);
                waitingIndex = Arrays.copyOf(waitingIndex, grown);
                waitingTile = Arrays.copyOf(waitingTile, grown);
                waitingLocal = Arrays.copyOf(waitingLocal, grown);
            }
            waitingIndex[waiting] = index;
            waitingTile[waiting] = tile;
            waitingLocal[waiting] = local;
            waiting++;
        }
    }

    private static final class Tile {
        private final float[] height;
        private final boolean[] ocean;
        private final float[] rainfall;
        private final float[] pondDensity;
        private final float[] wetness;
        private final boolean[] climateZoned;
        private final byte[] permission;
        private final String[] fluidProfile;
        private final AtomicReferenceArray<CompletableFuture<Void>> marks;
        private final AtomicInteger pending = new AtomicInteger();
        private final Long key;
        private volatile long used;
        /** The use it was queued with; only the evicting thread changes it. */
        private long queued;

        private static long retainedBytes(int cells) {
            long tile = HeapBytes.object(HeapBytes.references(11) + 2L * Long.BYTES)
                    + 4L * HeapBytes.array(cells, Float.BYTES)
                    + 2L * HeapBytes.array(cells, 1L)
                    + HeapBytes.array(cells, Byte.BYTES)
                    + 2L * HeapBytes.array(cells, HeapBytes.REFERENCE)
                    + HeapBytes.object(HeapBytes.REFERENCE)
                    + HeapBytes.object(Integer.BYTES);
            long mapEntry = HeapBytes.object(Integer.BYTES + HeapBytes.references(3)) + HeapBytes.BOXED_LONG + HeapBytes.REFERENCE;
            long queueNode = HeapBytes.object(HeapBytes.references(2));
            return tile + mapEntry + queueNode;
        }

        private Tile(Long key, int cells, long stamp) {
            this.key = key;
            this.used = stamp;
            this.queued = stamp;
            this.height = new float[cells];
            this.ocean = new boolean[cells];
            this.rainfall = new float[cells];
            this.pondDensity = new float[cells];
            this.wetness = new float[cells];
            this.climateZoned = new boolean[cells];
            this.permission = new byte[cells];
            this.fluidProfile = new String[cells];
            this.marks = new AtomicReferenceArray<>(cells);
        }

        private void store(int local, HydrologySampleBuffer samples, int sample) {
            height[local] = samples.height()[sample];
            ocean[local] = samples.ocean()[sample];
            rainfall[local] = samples.rainfall()[sample];
            pondDensity[local] = samples.pondDensity()[sample];
            wetness[local] = samples.wetness()[sample];
            climateZoned[local] = samples.climateZoned()[sample];
            permission[local] = samples.permission()[sample];
            fluidProfile[local] = samples.fluidProfile()[sample];
        }

        private void copy(int local, HydrologySampleBuffer out, int index) {
            out.height()[index] = height[local];
            out.ocean()[index] = ocean[local];
            out.rainfall()[index] = rainfall[local];
            out.pondDensity()[index] = pondDensity[local];
            out.wetness()[index] = wetness[local];
            out.climateZoned()[index] = climateZoned[local];
            out.permission()[index] = permission[local];
            out.fluidProfile()[index] = fluidProfile[local];
        }
    }

    private final class Participant implements MemoryBudget.Participant {
        private final String name;

        private Participant(String name) {
            this.name = name;
        }

        @Override
        public String name() {
            return name;
        }

        @Override
        public long weightBytes() {
            return HeightLattice.this.weightBytes();
        }

        @Override
        public long neededBytes() {
            int tilesAcrossChunk = Math.max(1, 16 / (cell << tileShift));
            return (long) ChunksInFlight.COUNT * tilesAcrossChunk * tilesAcrossChunk * tileBytes;
        }

        @Override
        public CacheMeter meter() {
            return meter;
        }

        @Override
        public void limit(long bytes) {
            limitBytes = Math.max(0L, bytes);
            evictOverflow();
        }
    }

    private interface Nodes {
        int cellX(int index);

        int cellZ(int index);
    }

    private record Span(int cellX0, int cellZ0, int width, int stride) implements Nodes {
        @Override
        public int cellX(int index) {
            return cellX0 + (index % width) * stride;
        }

        @Override
        public int cellZ(int index) {
            return cellZ0 + (index / width) * stride;
        }
    }

    private record Scatter(int[] cellXs, int[] cellZs) implements Nodes {
        @Override
        public int cellX(int index) {
            return cellXs[index];
        }

        @Override
        public int cellZ(int index) {
            return cellZs[index];
        }
    }
}
