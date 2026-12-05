package art.arcane.iris.world.history;

import java.io.IOException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.Collection;
import java.util.Objects;

public final class GenerationBoundaryStore {
    public static final String SNAPSHOT_FILE_SUFFIX = ".irgb";

    private final BoundaryStorage storage;

    public GenerationBoundaryStore(Path dimensionRoot) {
        this.storage = new BoundaryStorage(dimensionRoot, "Generation boundary", ".boundary-");
    }

    public Path directory() {
        return storage.directory();
    }

    public Path snapshotPath(long activationId) {
        requireActivation(activationId);
        return storage.directory().resolve("activation-" + activationId + SNAPSHOT_FILE_SUFFIX);
    }

    public synchronized GenerationBoundary publish(
            long activationId,
            Collection<GenerationBoundary.ChunkCoordinate> historicalChunks
    ) throws IOException {
        Collection<GenerationBoundary.ChunkCoordinate> requiredChunks = Objects.requireNonNull(
                historicalChunks,
                "Historical chunks"
        );
        BoundaryMaskBuilder builder = new BoundaryMaskBuilder();
        for (GenerationBoundary.ChunkCoordinate chunk : requiredChunks) {
            GenerationBoundary.ChunkCoordinate requiredChunk = Objects.requireNonNull(
                    chunk,
                    "Historical chunk"
            );
            builder.add(requiredChunk.chunkX(), requiredChunk.chunkZ());
        }
        return publishCatalog(activationId, builder);
    }

    public synchronized GenerationBoundary publishPacked(long activationId, long[] historicalChunks)
            throws IOException {
        long[] requiredChunks = Objects.requireNonNull(historicalChunks, "Historical chunks");
        BoundaryMaskBuilder builder = new BoundaryMaskBuilder();
        for (long chunk : requiredChunks) {
            builder.add((int) (chunk >> Integer.SIZE), (int) chunk);
        }
        return publishCatalog(activationId, builder);
    }

    synchronized GenerationBoundary publishOwnership(
            long activationId,
            ChunkGenerationOwnership ownership
    ) throws IOException {
        ChunkGenerationOwnership requiredOwnership = Objects.requireNonNull(ownership, "Generation ownership");
        BoundaryMaskBuilder builder = new BoundaryMaskBuilder();
        requiredOwnership.forEachAssignment((chunkX, chunkZ, owner) -> builder.add(chunkX, chunkZ));
        return publishCatalog(activationId, builder);
    }

    public GenerationBoundary load(long activationId) throws IOException {
        requireActivation(activationId);
        storage.validateAncestors();
        Path snapshot = snapshotPath(activationId);
        BoundaryStorage.requireRegularFile(snapshot, "Generation boundary snapshot");
        BoundaryMaskCatalog.Loaded loaded = BoundaryMaskCatalog.read(storage, snapshot, activationId);
        BoundaryMaskCatalog.Contents contents = loaded.contents();
        BoundaryMaskSource source = new BoundaryMaskSource(
                storage.directory(), contents.regionKeys(), contents.shardHashes());
        return GenerationBoundary.backed(loaded.identity(), contents.chunkCount(), source);
    }

    private GenerationBoundary publishCatalog(long activationId, BoundaryMaskBuilder builder) throws IOException {
        requireActivation(activationId);
        storage.ensureDirectory();
        try (GenerationPublicationLock ignored = GenerationPublicationLock.acquire(
                storage.directory(),
                ".activation-" + activationId + SNAPSHOT_FILE_SUFFIX + ".lock"
        )) {
            storage.ensureDirectory();
            PublishedBoundaryCatalog catalog = builder.publish(storage, activationId);
            Path target = snapshotPath(activationId);
            if (Files.exists(target, LinkOption.NOFOLLOW_LINKS)) {
                return requireSameIdentity(activationId, catalog, target);
            }
            storage.publishAtomic(target, catalog.encoded(), "generation boundary catalog");
            storage.forceDirectory();
            return load(activationId);
        }
    }

    private GenerationBoundary requireSameIdentity(long activationId, PublishedBoundaryCatalog catalog, Path target)
            throws IOException {
        GenerationBoundary existing = load(activationId);
        if (!existing.identity().equals(catalog.identity())) {
            throw new FileAlreadyExistsException(
                    "Generation boundary activation " + activationId
                            + " already has a different snapshot: " + target
            );
        }
        return existing;
    }

    private static void requireActivation(long activationId) {
        if (activationId <= 0L) {
            throw new IllegalArgumentException("Generation activation IDs must be positive: " + activationId);
        }
    }
}
