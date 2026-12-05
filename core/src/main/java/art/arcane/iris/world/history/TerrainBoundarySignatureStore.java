package art.arcane.iris.world.history;

import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongArrays;

import java.io.IOException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Consumer;

import static art.arcane.iris.world.history.TerrainCellGrid.CELL_SIZE;
import static art.arcane.iris.world.history.TerrainCellGrid.cellX;
import static art.arcane.iris.world.history.TerrainCellGrid.cellZ;

public final class TerrainBoundarySignatureStore {
    public static final String SNAPSHOT_FILE_SUFFIX = ".irts";

    private static final int PREPARED_CELL_WINDOW = 8;

    private final BoundaryStorage storage;

    public TerrainBoundarySignatureStore(Path dimensionRoot) {
        this.storage = new BoundaryStorage(dimensionRoot, "Terrain boundary", ".terrain-boundary-");
    }

    public Path directory() {
        return storage.directory();
    }

    public Path snapshotPath(long activationId) {
        requireActivation(activationId);
        return storage.directory().resolve("activation-" + activationId + SNAPSHOT_FILE_SUFFIX);
    }

    public synchronized Snapshot publish(
            long activationId,
            Collection<TerrainBoundarySignature> signatures
    ) throws IOException {
        requireActivation(activationId);
        List<TerrainBoundarySignature> normalized = normalize(signatures);
        storage.ensureDirectory();
        try (GenerationPublicationLock ignored = acquirePublicationLock(activationId)) {
            storage.ensureDirectory();
            PublishedBoundaryCatalog catalog = publishShards(activationId, normalized);
            return publishCatalog(activationId, catalog);
        }
    }

    /**
     * Samples every exposed column of the boundary and publishes the result. Cells are sampled a bounded window
     * at a time, and the sampler is told each window's chunks before any of them is sampled.
     */
    public synchronized Snapshot publish(
            long activationId,
            GenerationBoundary boundary,
            SignatureSampler sampler
    ) throws IOException {
        requireActivation(activationId);
        Objects.requireNonNull(boundary, "boundary");
        Objects.requireNonNull(sampler, "sampler");
        storage.ensureDirectory();
        try (GenerationPublicationLock ignored = acquirePublicationLock(activationId)) {
            storage.ensureDirectory();
            Long2ObjectOpenHashMap<BitSet> columns = exposedColumnsByCell(boundary);
            long[] cellKeys = columns.keySet().toLongArray();
            LongArrays.quickSort(cellKeys, TerrainCellGrid::compareCoordinates);
            Long2ObjectOpenHashMap<TerrainSignatureCatalog.CellReference> cells =
                    new Long2ObjectOpenHashMap<>(cellKeys.length);
            int count = 0;
            for (int offset = 0; offset < cellKeys.length; offset += PREPARED_CELL_WINDOW) {
                int end = Math.min(cellKeys.length, offset + PREPARED_CELL_WINDOW);
                sampler.prepareChunks(sampledChunks(cellKeys, offset, end, columns));
                for (int cellIndex = offset; cellIndex < end; cellIndex++) {
                    long cellKey = cellKeys[cellIndex];
                    List<TerrainBoundarySignature> signatures = sampleCell(cellKey, columns.remove(cellKey), sampler);
                    String hash = TerrainSignatureShard.publish(storage, signatures, cellX(cellKey), cellZ(cellKey));
                    cells.put(cellKey, new TerrainSignatureCatalog.CellReference(hash, signatures.size()));
                    count = Math.addExact(count, signatures.size());
                }
            }
            TerrainSignatureCatalog.Contents contents =
                    new TerrainSignatureCatalog.Contents(activationId, count, cellKeys, cells);
            return publishCatalog(activationId, contents.publication());
        }
    }

    public Snapshot load(long activationId) throws IOException {
        requireActivation(activationId);
        storage.validateAncestors();
        Path snapshot = snapshotPath(activationId);
        BoundaryStorage.requireRegularFile(snapshot, "Terrain boundary catalog");
        TerrainSignatureCatalog.Loaded loaded = TerrainSignatureCatalog.read(storage, snapshot, activationId);
        TerrainSignatureCatalog.Contents contents = loaded.contents();
        TerrainSignatureCells source = new TerrainSignatureCells(storage.directory(), contents);
        return new Snapshot(activationId, loaded.identity(), contents.signatureCount(), source);
    }

    private GenerationPublicationLock acquirePublicationLock(long activationId) throws IOException {
        return GenerationPublicationLock.acquire(
                storage.directory(),
                ".activation-" + activationId + SNAPSHOT_FILE_SUFFIX + ".lock"
        );
    }

    private static Long2ObjectOpenHashMap<BitSet> exposedColumnsByCell(GenerationBoundary boundary)
            throws IOException {
        Long2ObjectOpenHashMap<BitSet> columns = new Long2ObjectOpenHashMap<>();
        boundary.forEachExposedBlockColumn((blockX, blockZ) -> {
            columns.computeIfAbsent(TerrainCellGrid.cellOf(blockX, blockZ),
                            unused -> new BitSet(TerrainCellGrid.MAX_CELL_ENTRIES))
                    .set(Math.floorMod(blockX, CELL_SIZE) * CELL_SIZE + Math.floorMod(blockZ, CELL_SIZE));
            if (columns.size() > TerrainSignatureCatalog.MAX_CELL_COUNT) {
                throw new IOException("Terrain boundary exceeds the maximum cell count");
            }
        });
        return columns;
    }

    private static List<GenerationBoundary.ChunkCoordinate> sampledChunks(
            long[] cellKeys,
            int offset,
            int end,
            Long2ObjectOpenHashMap<BitSet> columns
    ) {
        List<GenerationBoundary.ChunkCoordinate> chunks = new ArrayList<>((end - offset) * 4);
        for (int index = offset; index < end; index++) {
            long cellKey = cellKeys[index];
            addSampledChunks(cellKey, columns.get(cellKey), chunks);
        }
        return List.copyOf(chunks);
    }

    private static void addSampledChunks(long cellKey, BitSet columns,
                                         List<GenerationBoundary.ChunkCoordinate> chunks) {
        int minimumX = Math.multiplyExact(cellX(cellKey), CELL_SIZE);
        int minimumZ = Math.multiplyExact(cellZ(cellKey), CELL_SIZE);
        int chunksPerSide = CELL_SIZE / GenerationBoundary.CHUNK_SIZE;
        int prepared = 0;
        for (int index = columns.nextSetBit(0); index >= 0; index = columns.nextSetBit(index + 1)) {
            int localX = index / CELL_SIZE;
            int localZ = index % CELL_SIZE;
            int chunkIndex = localX / GenerationBoundary.CHUNK_SIZE * chunksPerSide
                    + localZ / GenerationBoundary.CHUNK_SIZE;
            int chunkBit = 1 << chunkIndex;
            if ((prepared & chunkBit) == 0) {
                prepared |= chunkBit;
                chunks.add(new GenerationBoundary.ChunkCoordinate(
                        Math.floorDiv(Math.addExact(minimumX, localX), GenerationBoundary.CHUNK_SIZE),
                        Math.floorDiv(Math.addExact(minimumZ, localZ), GenerationBoundary.CHUNK_SIZE)));
            }
        }
    }

    private static List<TerrainBoundarySignature> sampleCell(long cellKey, BitSet mask, SignatureSampler sampler)
            throws IOException {
        List<TerrainBoundarySignature> signatures = new ArrayList<>(mask.cardinality());
        for (int index = mask.nextSetBit(0); index >= 0; index = mask.nextSetBit(index + 1)) {
            int blockX = Math.addExact(Math.multiplyExact(cellX(cellKey), CELL_SIZE), index / CELL_SIZE);
            int blockZ = Math.addExact(Math.multiplyExact(cellZ(cellKey), CELL_SIZE), index % CELL_SIZE);
            TerrainBoundarySignature signature = Objects.requireNonNull(
                    sampler.sample(blockX, blockZ), "boundary signature"
            );
            if (signature.blockX() != blockX || signature.blockZ() != blockZ) {
                throw new IOException("Boundary signature coordinates changed while sampling "
                        + blockX + "," + blockZ + ".");
            }
            signatures.add(TerrainSignatureCodec.canonical(signature));
        }
        return signatures;
    }

    private Snapshot publishCatalog(long activationId, PublishedBoundaryCatalog catalog) throws IOException {
        storage.forceDirectory();
        Path target = snapshotPath(activationId);
        if (Files.exists(target, LinkOption.NOFOLLOW_LINKS)) {
            Snapshot existing = load(activationId);
            if (!existing.identity().equals(catalog.identity())) {
                throw new FileAlreadyExistsException(
                        "Terrain boundary activation " + activationId
                                + " already has a different snapshot: " + target
                );
            }
            return existing;
        }
        storage.publishAtomic(target, catalog.encoded(), "terrain signature catalog");
        storage.forceDirectory();
        return load(activationId);
    }

    private PublishedBoundaryCatalog publishShards(
            long activationId,
            List<TerrainBoundarySignature> signatures
    ) throws IOException {
        Long2ObjectOpenHashMap<ArrayList<TerrainBoundarySignature>> grouped = new Long2ObjectOpenHashMap<>();
        for (TerrainBoundarySignature signature : signatures) {
            grouped.computeIfAbsent(TerrainCellGrid.cellOf(signature.blockX(), signature.blockZ()),
                    ignored -> new ArrayList<>()).add(signature);
        }
        if (grouped.size() > TerrainSignatureCatalog.MAX_CELL_COUNT) {
            throw new IOException("Terrain boundary exceeds the maximum cell count");
        }
        long[] cellKeys = grouped.keySet().toLongArray();
        LongArrays.quickSort(cellKeys, TerrainCellGrid::compareCoordinates);
        Long2ObjectOpenHashMap<TerrainSignatureCatalog.CellReference> cells =
                new Long2ObjectOpenHashMap<>(cellKeys.length);
        for (long cellKey : cellKeys) {
            List<TerrainBoundarySignature> cell = List.copyOf(grouped.get(cellKey));
            String hash = TerrainSignatureShard.publish(storage, cell, cellX(cellKey), cellZ(cellKey));
            cells.put(cellKey, new TerrainSignatureCatalog.CellReference(hash, cell.size()));
        }
        return new TerrainSignatureCatalog.Contents(activationId, signatures.size(), cellKeys, cells).publication();
    }

    private static List<TerrainBoundarySignature> normalize(
            Collection<TerrainBoundarySignature> signatures
    ) throws IOException {
        Collection<TerrainBoundarySignature> requiredSignatures = Objects.requireNonNull(
                signatures,
                "Terrain boundary signatures"
        );
        ArrayList<TerrainBoundarySignature> normalized = new ArrayList<>(requiredSignatures.size());
        for (TerrainBoundarySignature signature : requiredSignatures) {
            normalized.add(TerrainSignatureCodec.canonical(Objects.requireNonNull(
                    signature,
                    "Terrain boundary signature"
            )));
        }
        normalized.sort(Comparator
                .comparingInt(TerrainBoundarySignature::blockX)
                .thenComparingInt(TerrainBoundarySignature::blockZ));
        for (int index = 1; index < normalized.size(); index++) {
            TerrainBoundarySignature previous = normalized.get(index - 1);
            TerrainBoundarySignature current = normalized.get(index);
            if (previous.blockX() == current.blockX() && previous.blockZ() == current.blockZ()) {
                throw new IllegalArgumentException(
                        "Duplicate terrain boundary signature at " + current.blockX() + "," + current.blockZ()
                );
            }
        }
        return List.copyOf(normalized);
    }

    private static void requireActivation(long activationId) {
        if (activationId <= 0L) {
            throw new IllegalArgumentException("Generation activation IDs must be positive: " + activationId);
        }
    }

    @FunctionalInterface
    public interface SignatureSampler extends AutoCloseable {
        TerrainBoundarySignature sample(int blockX, int blockZ) throws IOException;

        default void prepareChunks(List<GenerationBoundary.ChunkCoordinate> chunks) throws IOException {
        }

        @Override
        default void close() throws IOException {
        }
    }

    public static final class Snapshot {
        private final long activationId;
        private final String identity;
        private final int size;
        private final TerrainSignatureCells source;

        private Snapshot(long activationId, String identity, int size, TerrainSignatureCells source) {
            this.activationId = activationId;
            this.identity = Objects.requireNonNull(identity, "Terrain boundary identity");
            this.size = size;
            this.source = Objects.requireNonNull(source, "Terrain boundary source");
        }

        public long activationId() {
            return activationId;
        }

        public String identity() {
            return identity;
        }

        public int size() {
            return size;
        }

        public Optional<TerrainBoundarySignature> signatureAt(int blockX, int blockZ) {
            try {
                return Optional.ofNullable(source.signatureAt(blockX, blockZ));
            } catch (IOException error) {
                throw new IllegalStateException("Unable to load terrain boundary signature", error);
            }
        }

        public List<TerrainBoundarySignature> signatures() {
            try {
                return source.all();
            } catch (IOException error) {
                throw new IllegalStateException("Unable to materialize terrain boundary signatures", error);
            }
        }

        List<TerrainBoundarySignature> nearestCandidatesForChunk(int chunkX, int chunkZ, int searchWidth) {
            try {
                return source.nearestCandidatesForChunk(chunkX, chunkZ, searchWidth);
            } catch (IOException error) {
                throw new IllegalStateException("Unable to query terrain boundary signatures", error);
            }
        }

        void forEachSignature(BlockBounds bounds, Consumer<TerrainBoundarySignature> consumer) {
            try {
                source.forEachSignature(bounds, consumer);
            } catch (IOException error) {
                throw new IllegalStateException("Unable to query terrain boundary signatures", error);
            }
        }

        boolean intersectsTerrainBand(BlockBounds footprint, int width) {
            try {
                return source.intersectsTerrainBand(footprint, width);
            } catch (IOException error) {
                throw new IllegalStateException("Unable to query terrain boundary signatures", error);
            }
        }

        long catalogProbeCount() {
            return source.catalogProbeCount();
        }

        long shardLoadCount() {
            return source.shardLoadCount();
        }

        int cachedShardCount() {
            return source.cachedShardCount();
        }
    }
}
