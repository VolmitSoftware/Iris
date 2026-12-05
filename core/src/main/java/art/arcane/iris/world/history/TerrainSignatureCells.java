package art.arcane.iris.world.history;

import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongArrayList;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.atomic.LongAdder;
import java.util.function.Consumer;

/**
 * A loaded terrain boundary's signatures, read from their cell shards on demand. Cells are grouped into super
 * cells so area queries probe the catalog per super cell, a bounded number of shards stays resident, and
 * concurrent readers of one shard share a single load.
 */
final class TerrainSignatureCells {
    private static final int SUPER_CELL_SIZE = 32;
    private static final int SUPER_CELL_BLOCKS = TerrainCellGrid.CELL_SIZE * SUPER_CELL_SIZE;
    private static final int MAXIMUM_CACHED_SHARDS = 64;

    private final Path directory;
    private final long[] cellKeys;
    private final Long2ObjectOpenHashMap<TerrainSignatureCatalog.CellReference> cells;
    private final Long2ObjectOpenHashMap<long[]> cellsBySuperCell;
    private final LinkedHashMap<Long, List<TerrainBoundarySignature>> cache =
            new LinkedHashMap<>(MAXIMUM_CACHED_SHARDS, 0.75F, true);
    private final Map<Long, CompletableFuture<List<TerrainBoundarySignature>>> pendingLoads = new HashMap<>();
    private final LongAdder catalogProbes = new LongAdder();
    private final LongAdder shardLoads = new LongAdder();

    TerrainSignatureCells(Path directory, TerrainSignatureCatalog.Contents catalog) {
        this.directory = directory;
        this.cellKeys = catalog.cellKeys();
        this.cells = catalog.cells();
        this.cellsBySuperCell = indexSuperCells(cellKeys);
    }

    TerrainBoundarySignature signatureAt(int blockX, int blockZ) throws IOException {
        long cellKey = TerrainCellGrid.cellOf(blockX, blockZ);
        TerrainSignatureCatalog.CellReference reference = cells.get(cellKey);
        if (reference == null) {
            return null;
        }
        for (TerrainBoundarySignature signature : load(cellKey, reference)) {
            if (signature.blockX() == blockX && signature.blockZ() == blockZ) {
                return signature;
            }
        }
        return null;
    }

    List<TerrainBoundarySignature> all() throws IOException {
        ArrayList<TerrainBoundarySignature> signatures = new ArrayList<>();
        for (long cellKey : cellKeys) {
            signatures.addAll(load(cellKey));
        }
        signatures.sort(Comparator
                .comparingInt(TerrainBoundarySignature::blockX)
                .thenComparingInt(TerrainBoundarySignature::blockZ));
        return List.copyOf(signatures);
    }

    /**
     * Visits super cells, then cells, nearest first, and stops once nothing left can come closer than what every
     * column of the chunk already holds.
     */
    List<TerrainBoundarySignature> nearestCandidatesForChunk(int chunkX, int chunkZ, int searchWidth)
            throws IOException {
        BlockBounds chunk = BlockBounds.cell(TerrainCellGrid.pack(chunkX, chunkZ), GenerationBoundary.CHUNK_SIZE);
        NearestSignatureColumns nearest = new NearestSignatureColumns(chunk, searchWidth);
        PriorityQueue<CellCandidate> candidates = new PriorityQueue<>(Comparator
                .comparingDouble(CellCandidate::distanceSquared)
                .thenComparingLong(CellCandidate::key)
                .thenComparing(CellCandidate::superCell));
        visitSuperCells(chunk.expanded(searchWidth), key -> {
            double distanceSquared = chunk.distanceSquared(BlockBounds.cell(key, SUPER_CELL_BLOCKS));
            if (distanceSquared <= nearest.limitSquared()) {
                candidates.add(new CellCandidate(key, true, distanceSquared));
            }
            return false;
        });
        while (!candidates.isEmpty()) {
            CellCandidate candidate = candidates.remove();
            if (candidate.distanceSquared() > nearest.limitSquared()) {
                break;
            }
            if (candidate.superCell()) {
                queueCellsOf(candidate.key(), chunk, nearest, candidates);
                continue;
            }
            BlockBounds bounds = BlockBounds.cell(candidate.key(), TerrainCellGrid.CELL_SIZE);
            if (nearest.canImprove(bounds)) {
                nearest.offer(bounds, load(candidate.key()));
            }
        }
        return nearest.candidates();
    }

    boolean intersectsTerrainBand(BlockBounds footprint, int width) throws IOException {
        double distanceSquared = (double) width * width;
        return visitSuperCells(footprint.expanded(width - 1L), superKey -> {
            if (footprint.distanceSquared(BlockBounds.cell(superKey, SUPER_CELL_BLOCKS)) >= distanceSquared) {
                return false;
            }
            for (long cellKey : cellsBySuperCell.get(superKey)) {
                if (footprint.distanceSquared(BlockBounds.cell(cellKey, TerrainCellGrid.CELL_SIZE)) >= distanceSquared) {
                    continue;
                }
                for (TerrainBoundarySignature signature : load(cellKey)) {
                    if (footprint.distanceSquared(signature.blockX(), signature.blockZ()) < distanceSquared) {
                        return true;
                    }
                }
            }
            return false;
        });
    }

    void forEachSignature(BlockBounds bounds, Consumer<TerrainBoundarySignature> consumer) throws IOException {
        visitSuperCells(bounds, superKey -> {
            for (long cellKey : cellsBySuperCell.get(superKey)) {
                if (!BlockBounds.cell(cellKey, TerrainCellGrid.CELL_SIZE).overlaps(bounds)) {
                    continue;
                }
                for (TerrainBoundarySignature signature : load(cellKey)) {
                    if (bounds.contains(signature.blockX(), signature.blockZ())) {
                        consumer.accept(signature);
                    }
                }
            }
            return false;
        });
    }

    long catalogProbeCount() {
        return catalogProbes.sum();
    }

    long shardLoadCount() {
        return shardLoads.sum();
    }

    synchronized int cachedShardCount() {
        return cache.size();
    }

    private void queueCellsOf(
            long superKey,
            BlockBounds chunk,
            NearestSignatureColumns nearest,
            PriorityQueue<CellCandidate> candidates
    ) {
        for (long key : cellsBySuperCell.get(superKey)) {
            double distanceSquared = chunk.distanceSquared(BlockBounds.cell(key, TerrainCellGrid.CELL_SIZE));
            if (distanceSquared <= nearest.limitSquared()) {
                candidates.add(new CellCandidate(key, false, distanceSquared));
            }
        }
    }

    /**
     * Visits the occupied super cells the bounds touch until the visitor reports a hit. Huge bounds walk the
     * occupied super cells instead of every coordinate pair in range.
     */
    private boolean visitSuperCells(BlockBounds bounds, SuperCellVisitor visitor) throws IOException {
        int minimumX = saturatedFloorDiv(bounds.minimumX(), SUPER_CELL_BLOCKS);
        int minimumZ = saturatedFloorDiv(bounds.minimumZ(), SUPER_CELL_BLOCKS);
        int maximumX = saturatedFloorDiv(bounds.maximumX(), SUPER_CELL_BLOCKS);
        int maximumZ = saturatedFloorDiv(bounds.maximumZ(), SUPER_CELL_BLOCKS);
        long width = (long) maximumX - minimumX + 1L;
        long height = (long) maximumZ - minimumZ + 1L;
        if (width > cellsBySuperCell.size() / height) {
            return visitOccupiedSuperCells(minimumX, minimumZ, maximumX, maximumZ, visitor);
        }
        for (long x = minimumX; x <= maximumX; x++) {
            for (long z = minimumZ; z <= maximumZ; z++) {
                catalogProbes.increment();
                long key = TerrainCellGrid.pack((int) x, (int) z);
                if (cellsBySuperCell.containsKey(key) && visitor.visit(key)) {
                    return true;
                }
            }
        }
        return false;
    }

    private boolean visitOccupiedSuperCells(int minimumX, int minimumZ, int maximumX, int maximumZ,
                                            SuperCellVisitor visitor) throws IOException {
        for (long key : cellsBySuperCell.keySet()) {
            catalogProbes.increment();
            int superX = TerrainCellGrid.cellX(key);
            int superZ = TerrainCellGrid.cellZ(key);
            if (superX >= minimumX && superX <= maximumX && superZ >= minimumZ && superZ <= maximumZ
                    && visitor.visit(key)) {
                return true;
            }
        }
        return false;
    }

    private List<TerrainBoundarySignature> load(long cellKey) throws IOException {
        return load(cellKey, cells.get(cellKey));
    }

    private List<TerrainBoundarySignature> load(long cellKey, TerrainSignatureCatalog.CellReference reference)
            throws IOException {
        CompletableFuture<List<TerrainBoundarySignature>> pending;
        boolean claimedByThisThread;
        synchronized (this) {
            List<TerrainBoundarySignature> cached = cache.get(cellKey);
            if (cached != null) {
                return cached;
            }
            pending = pendingLoads.get(cellKey);
            claimedByThisThread = pending == null;
            if (claimedByThisThread) {
                pending = new CompletableFuture<>();
                pendingLoads.put(cellKey, pending);
            }
        }
        return claimedByThisThread ? loadClaimed(cellKey, reference, pending) : awaitOtherLoad(pending);
    }

    private static List<TerrainBoundarySignature> awaitOtherLoad(
            CompletableFuture<List<TerrainBoundarySignature>> pending
    ) throws IOException {
        try {
            return pending.join();
        } catch (CompletionException failure) {
            if (failure.getCause() instanceof IOException io) {
                throw io;
            }
            throw failure;
        }
    }

    private List<TerrainBoundarySignature> loadClaimed(
            long cellKey,
            TerrainSignatureCatalog.CellReference reference,
            CompletableFuture<List<TerrainBoundarySignature>> claimed
    ) throws IOException {
        try {
            List<TerrainBoundarySignature> loaded = TerrainSignatureShard.load(
                    directory, reference.hash(), TerrainCellGrid.cellX(cellKey), TerrainCellGrid.cellZ(cellKey));
            if (loaded.size() != reference.count()) {
                throw new IOException("Terrain boundary shard count does not match its catalog entry");
            }
            synchronized (this) {
                shardLoads.increment();
                cache.put(cellKey, loaded);
                trimCache();
            }
            claimed.complete(loaded);
            return loaded;
        } catch (IOException | RuntimeException | Error failure) {
            claimed.completeExceptionally(failure);
            throw failure;
        } finally {
            synchronized (this) {
                pendingLoads.remove(cellKey, claimed);
            }
        }
    }

    private void trimCache() {
        while (cache.size() > MAXIMUM_CACHED_SHARDS) {
            Iterator<?> entries = cache.entrySet().iterator();
            entries.next();
            entries.remove();
        }
    }

    private static Long2ObjectOpenHashMap<long[]> indexSuperCells(long[] cellKeys) {
        Long2ObjectOpenHashMap<LongArrayList> mutable = new Long2ObjectOpenHashMap<>();
        for (long cellKey : cellKeys) {
            int superX = Math.floorDiv(TerrainCellGrid.cellX(cellKey), SUPER_CELL_SIZE);
            int superZ = Math.floorDiv(TerrainCellGrid.cellZ(cellKey), SUPER_CELL_SIZE);
            mutable.computeIfAbsent(TerrainCellGrid.pack(superX, superZ), ignored -> new LongArrayList()).add(cellKey);
        }
        Long2ObjectOpenHashMap<long[]> indexed = new Long2ObjectOpenHashMap<>(mutable.size());
        for (Map.Entry<Long, LongArrayList> entry : mutable.long2ObjectEntrySet()) {
            indexed.put(entry.getKey().longValue(), entry.getValue().toLongArray());
        }
        return indexed;
    }

    private static int saturatedFloorDiv(long value, int divisor) {
        long divided = Math.floorDiv(value, divisor);
        if (divided < Integer.MIN_VALUE) {
            return Integer.MIN_VALUE;
        }
        return divided > Integer.MAX_VALUE ? Integer.MAX_VALUE : (int) divided;
    }

    private record CellCandidate(long key, boolean superCell, double distanceSquared) {
    }

    @FunctionalInterface
    private interface SuperCellVisitor {
        boolean visit(long key) throws IOException;
    }
}
