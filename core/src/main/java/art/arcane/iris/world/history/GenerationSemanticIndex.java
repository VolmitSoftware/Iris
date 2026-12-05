package art.arcane.iris.world.history;

import art.arcane.iris.generation.hydrology.query.HydrologyFeatureType;
import art.arcane.iris.world.storage.DeferredDurability;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.locks.ReentrantLock;
import java.util.concurrent.locks.ReentrantReadWriteLock;
import java.util.function.Predicate;
import art.arcane.iris.generation.locator.ChunkGenerationSemantics;

/**
 * Durable per-chunk generation semantics of one dimension, sharded by region. Claims are appended to a region
 * journal and later compacted into a content-addressed shard that a pointer file and the catalog reference.
 */
public final class GenerationSemanticIndex {
    private static final long JOURNAL_COMPACTION_BYTES = 4L * 1_024L * 1_024L;
    private static final int JOURNAL_COMPACTION_ENTRIES = 256;
    private static final int REGION_SHIFT = 5;

    private final SemanticShardDirectory storage;
    private final Path directory;
    private final SemanticRegionCache cache;
    private final Long2ObjectOpenHashMap<String> shardHashes;
    private final Long2IntOpenHashMap journalEntries;
    private final Long2IntOpenHashMap regionRecordCounts;
    private final ReentrantReadWriteLock lock;
    private final ReentrantLock publicationLock;
    private final ShardPublisher publisher;
    private final PointerPublisher pointerPublisher;
    private final CatalogPublisher catalogPublisher;
    private final boolean unpublished;
    private final DeferredDurability durability;
    private final SemanticNearestSearch search;
    private final AtomicLong riverRevision = new AtomicLong();
    private long regionDecodeCount;
    private volatile IOException journalFailure;
    private long appendingRegionKey;
    private SemanticRegionShard appendingBase;
    private boolean journalStorageReady;

    private GenerationSemanticIndex(
            Path dimensionRoot,
            ShardPublisher publisher,
            PointerPublisher pointerPublisher,
            CatalogPublisher catalogPublisher,
            boolean unpublished
    ) {
        storage = new SemanticShardDirectory(dimensionRoot);
        directory = storage.path();
        cache = new SemanticRegionCache();
        shardHashes = new Long2ObjectOpenHashMap<>();
        journalEntries = new Long2IntOpenHashMap();
        regionRecordCounts = new Long2IntOpenHashMap();
        lock = new ReentrantReadWriteLock();
        publicationLock = new ReentrantLock();
        this.publisher = publisher;
        this.pointerPublisher = pointerPublisher;
        this.catalogPublisher = catalogPublisher;
        this.unpublished = unpublished;
        this.durability = new DeferredDurability(
                DeferredDurability.DEFAULT_FLUSH_DELAY_MILLIS, failure -> journalFailure = failure);
        search = new SemanticNearestSearch(new LockedRegions());
    }

    public static GenerationSemanticIndex load(Path dimensionRoot) throws IOException {
        return load(dimensionRoot, SemanticShardCodec::publish, SemanticShardPointer::publish, SemanticCatalog::publish);
    }

    public static GenerationSemanticIndex initialize(Path dimensionRoot) throws IOException {
        GenerationSemanticIndex index = new GenerationSemanticIndex(
                Objects.requireNonNull(dimensionRoot, "dimensionRoot"),
                SemanticShardCodec::publish,
                SemanticShardPointer::publish,
                SemanticCatalog::publish,
                false
        );
        index.storage.ensureCreated();
        if (!Files.exists(index.storage.catalog(), LinkOption.NOFOLLOW_LINKS)) {
            SemanticCatalog.publish(index.directory, Set.of());
        }
        index.loadShards();
        return index;
    }

    public static GenerationSemanticIndex loadRequired(Path dimensionRoot) throws IOException {
        return loadRequired(dimensionRoot, false);
    }

    static GenerationSemanticIndex loadRequired(Path dimensionRoot, boolean unpublished) throws IOException {
        GenerationSemanticIndex index = new GenerationSemanticIndex(Objects.requireNonNull(dimensionRoot, "dimensionRoot"),
                SemanticShardCodec::publish, SemanticShardPointer::publish, SemanticCatalog::publish, unpublished);
        index.loadShards();
        Path catalog = index.storage.catalog();
        if (!Files.isRegularFile(catalog, LinkOption.NOFOLLOW_LINKS)) {
            throw new IOException("Generation semantic shard catalog is missing: " + catalog);
        }
        return index;
    }

    static GenerationSemanticIndex load(Path dimensionRoot, ShardPublisher publisher) throws IOException {
        return load(dimensionRoot, publisher, SemanticShardPointer::publish, SemanticCatalog::publish);
    }

    static GenerationSemanticIndex loadWithCatalogPublisher(
            Path dimensionRoot,
            CatalogPublisher catalogPublisher
    ) throws IOException {
        return load(dimensionRoot, SemanticShardCodec::publish, SemanticShardPointer::publish, catalogPublisher);
    }

    static GenerationSemanticIndex load(
            Path dimensionRoot,
            ShardPublisher publisher,
            PointerPublisher pointerPublisher,
            CatalogPublisher catalogPublisher
    ) throws IOException {
        GenerationSemanticIndex index = new GenerationSemanticIndex(
                Objects.requireNonNull(dimensionRoot, "dimensionRoot"),
                Objects.requireNonNull(publisher, "publisher"),
                Objects.requireNonNull(pointerPublisher, "pointerPublisher"),
                Objects.requireNonNull(catalogPublisher, "catalogPublisher"),
                false
        );
        index.loadShards();
        return index;
    }

    public Path storageDirectory() {
        return directory;
    }

    public boolean claimAndPersist(ChunkGenerationSemantics claim) throws IOException {
        ChunkGenerationSemantics requiredClaim = Objects.requireNonNull(claim, "claim");
        if (!requiredClaim.sealed()) {
            throw new IllegalArgumentException("Generation semantic claims must be sealed.");
        }
        Claim pending = new Claim(requiredClaim);
        claimAndPersistBatch(List.of(pending));
        return pending.result();
    }

    void claimAndPersistBatch(List<Claim> claims) {
        lock.writeLock().lock();
        publicationLock.lock();
        try {
            requireJournalUsable();
            for (Map.Entry<Long, List<Claim>> batch : sealedClaimsByRegion(claims).entrySet()) {
                persistClaimBatch(batch.getKey(), batch.getValue());
            }
        } catch (IOException failure) {
            for (Claim pending : claims) {
                pending.fail(failure);
            }
        } catch (RuntimeException | Error failure) {
            journalFailure = new IOException("Generation semantic batch failed unexpectedly.", failure);
            for (Claim pending : claims) {
                pending.fail(failure);
            }
            throw failure;
        } finally {
            publicationLock.unlock();
            lock.writeLock().unlock();
        }
    }

    public void sync() throws IOException {
        try {
            durability.sync();
        } catch (IOException failure) {
            journalFailure = failure;
            throw failure;
        }
    }

    public int discardUnstoredClaims(WorldChunkInventory stored, Set<Long> activationIds) throws IOException {
        Objects.requireNonNull(stored, "stored chunks");
        Set<Long> selected = Set.copyOf(activationIds);
        for (long activation : selected) {
            if (activation <= 0L) {
                throw new IllegalArgumentException("Generation activation IDs must be positive.");
            }
        }
        lock.writeLock().lock();
        publicationLock.lock();
        try {
            compactJournals();
            int removed = 0;
            for (long regionKey : allRegionKeys()) {
                if (loadSummaryLocked(regionKey).containsAnyActivation(selected)) {
                    removed += discardUnstoredClaims(regionKey, stored, selected);
                }
            }
            return removed;
        } finally {
            publicationLock.unlock();
            lock.writeLock().unlock();
        }
    }

    public void compactJournals() throws IOException {
        lock.writeLock().lock();
        publicationLock.lock();
        try {
            requireJournalUsable();
            ArrayList<Long> regionKeys = new ArrayList<>(journalEntries.keySet());
            regionKeys.sort(RegionChunkGrid::compareRegionKeys);
            for (long regionKey : regionKeys) {
                compactJournal(regionKey);
            }
        } finally {
            publicationLock.unlock();
            lock.writeLock().unlock();
        }
    }

    public void forEachSealedClaim(long activationId, SealedClaimConsumer consumer) throws IOException {
        if (activationId <= 0L) {
            throw new IllegalArgumentException("Generation activation IDs must be positive.");
        }
        SealedClaimConsumer requiredConsumer = Objects.requireNonNull(consumer, "sealed claim consumer");
        lock.writeLock().lock();
        publicationLock.lock();
        try {
            requireJournalUsable();
            for (long regionKey : allRegionKeys()) {
                if (!loadSummaryLocked(regionKey).hasSealedActivation(activationId)) {
                    continue;
                }
                for (ChunkGenerationSemantics semantics : loadRegionLocked(regionKey).records()) {
                    if (semantics.sealed() && semantics.activationId() == activationId) {
                        requiredConsumer.accept(semantics.chunkX(), semantics.chunkZ());
                    }
                }
            }
        } finally {
            publicationLock.unlock();
            lock.writeLock().unlock();
        }
    }

    public boolean hasSealedClaim(int chunkX, int chunkZ, long activationId) {
        publicationLock.lock();
        try {
            ChunkGenerationSemantics semantics = getRecordLocked(chunkX, chunkZ);
            return semantics != null
                    && semantics.sealed()
                    && semantics.activationId() == activationId;
        } catch (IOException error) {
            throw new IllegalStateException("Unable to resolve a sealed generation semantic claim.", error);
        } finally {
            publicationLock.unlock();
        }
    }

    public boolean recordAndPersist(ChunkGenerationSemantics update) throws IOException {
        ChunkGenerationSemantics requiredUpdate = Objects.requireNonNull(update, "update");
        lock.writeLock().lock();
        publicationLock.lock();
        try {
            requireJournalUsable();
            ChunkGenerationSemantics existing = getRecordLocked(
                    requiredUpdate.chunkX(),
                    requiredUpdate.chunkZ()
            );
            ChunkGenerationSemantics merged = existing == null ? requiredUpdate : existing.merge(requiredUpdate);
            if (merged == existing || merged.equals(existing)) {
                return false;
            }

            int regionX = requiredUpdate.chunkX() >> REGION_SHIFT;
            int regionZ = requiredUpdate.chunkZ() >> REGION_SHIFT;
            long regionKey = RegionChunkGrid.packRegion(regionX, regionZ);
            SemanticRegionShard nextRegion = loadRegionLocked(regionKey).withRecord(merged);
            byte[] encoded = nextRegion.encode();
            storage.ensureCreated();
            String shardHash = publishShard(regionX, regionZ, encoded);
            String previousHash = publishCatalogIfFirstShard(regionKey);

            cache.putRegion(regionKey, nextRegion);
            if (existing == null) {
                regionRecordCounts.addTo(regionKey, 1);
            }
            if (waterChanged(existing, merged)) {
                riverRevision.incrementAndGet();
            }
            shardHashes.put(regionKey, shardHash);
            storage.deleteUnreferencedShard(regionX, regionZ, previousHash, shardHash);
            return true;
        } finally {
            publicationLock.unlock();
            lock.writeLock().unlock();
        }
    }

    public Optional<ChunkGenerationSemantics> get(int chunkX, int chunkZ) {
        publicationLock.lock();
        try {
            return Optional.ofNullable(getRecordLocked(chunkX, chunkZ));
        } catch (IOException error) {
            throw new IllegalStateException("Unable to load generation semantics for chunk "
                    + chunkX + "," + chunkZ + ".", error);
        } finally {
            publicationLock.unlock();
        }
    }

    public long riverRevision() {
        return riverRevision.get();
    }

    public int recordCount() {
        lock.readLock().lock();
        publicationLock.lock();
        try {
            return totalRecordCountLocked();
        } finally {
            publicationLock.unlock();
            lock.readLock().unlock();
        }
    }

    public List<ChunkGenerationSemantics> recordsSnapshot() {
        lock.writeLock().lock();
        publicationLock.lock();
        try {
            requireJournalUsable();
            List<ChunkGenerationSemantics> snapshot = new ArrayList<>(totalRecordCountLocked());
            for (long regionKey : allRegionKeys()) {
                snapshot.addAll(loadRegionLocked(regionKey).records());
            }
            snapshot.sort(Comparator.comparingInt(ChunkGenerationSemantics::chunkX)
                    .thenComparingInt(ChunkGenerationSemantics::chunkZ));
            return List.copyOf(snapshot);
        } catch (IOException error) {
            throw new IllegalStateException("Unable to load generation semantic snapshot.", error);
        } finally {
            publicationLock.unlock();
            lock.writeLock().unlock();
        }
    }

    public void forEachRecord(RecordConsumer consumer) throws IOException {
        RecordConsumer requiredConsumer = Objects.requireNonNull(consumer, "consumer");
        lock.writeLock().lock();
        publicationLock.lock();
        try {
            requireJournalUsable();
            for (long regionKey : allRegionKeys()) {
                for (ChunkGenerationSemantics semantics : loadRegionLocked(regionKey).records()) {
                    requiredConsumer.accept(semantics);
                }
            }
        } finally {
            publicationLock.unlock();
            lock.writeLock().unlock();
        }
    }

    int cachedRegionCount() {
        lock.readLock().lock();
        publicationLock.lock();
        try {
            return cache.regionCount();
        } finally {
            publicationLock.unlock();
            lock.readLock().unlock();
        }
    }

    long regionDecodeCount() {
        lock.readLock().lock();
        publicationLock.lock();
        try {
            return regionDecodeCount;
        } finally {
            publicationLock.unlock();
            lock.readLock().unlock();
        }
    }

    int cachedSummaryCount() {
        lock.readLock().lock();
        publicationLock.lock();
        try {
            return cache.summaryCount();
        } finally {
            publicationLock.unlock();
            lock.readLock().unlock();
        }
    }

    public Optional<Match> findNearest(Query query) {
        return findNearest(query, semantics -> true);
    }

    public Optional<Match> findNearest(
            Query query,
            Predicate<ChunkGenerationSemantics> eligibility
    ) {
        Query requiredQuery = Objects.requireNonNull(query, "query");
        Predicate<ChunkGenerationSemantics> requiredEligibility = Objects.requireNonNull(
                eligibility,
                "eligibility"
        );
        lock.writeLock().lock();
        publicationLock.lock();
        try {
            if (requiredQuery.kind() == SemanticKind.STRUCTURE) {
                return findNearestStructure(requiredQuery, requiredEligibility);
            }
            return findNearestChunk(requiredQuery, requiredEligibility);
        } finally {
            publicationLock.unlock();
            lock.writeLock().unlock();
        }
    }

    public Optional<RiverMatch> findNearestRiver(
            RiverQuery query,
            Predicate<ChunkGenerationSemantics> eligibility
    ) {
        RiverQuery requiredQuery = Objects.requireNonNull(query, "query");
        Predicate<ChunkGenerationSemantics> requiredEligibility = Objects.requireNonNull(
                eligibility,
                "eligibility"
        );
        lock.writeLock().lock();
        publicationLock.lock();
        try {
            return search.nearestRiver(requiredQuery, requiredEligibility);
        } catch (IOException error) {
            throw new IllegalStateException("Unable to search recorded river semantics.", error);
        } finally {
            publicationLock.unlock();
            lock.writeLock().unlock();
        }
    }

    private Optional<Match> findNearestChunk(Query query, Predicate<ChunkGenerationSemantics> eligibility) {
        try {
            return search.nearestChunk(query, eligibility);
        } catch (IOException error) {
            throw new IllegalStateException("Unable to search recorded chunk semantics.", error);
        }
    }

    private Optional<Match> findNearestStructure(Query query, Predicate<ChunkGenerationSemantics> eligibility) {
        try {
            return search.nearestStructure(query, eligibility);
        } catch (IOException error) {
            throw new IllegalStateException("Unable to search recorded structure semantics.", error);
        }
    }

    private static Map<Long, List<Claim>> sealedClaimsByRegion(List<Claim> claims) {
        Map<Long, List<Claim>> batches = new LinkedHashMap<>();
        for (Claim pending : claims) {
            if (!pending.update.sealed()) {
                pending.fail(new IllegalArgumentException("Generation semantic claims must be sealed."));
                continue;
            }
            long regionKey = RegionChunkGrid.packRegion(
                    pending.update.chunkX() >> REGION_SHIFT,
                    pending.update.chunkZ() >> REGION_SHIFT
            );
            batches.computeIfAbsent(regionKey, ignored -> new ArrayList<>()).add(pending);
        }
        return batches;
    }

    private void persistClaimBatch(long regionKey, List<Claim> claims) {
        try {
            requireJournalUsable();
            SemanticRegionShard baseRegion = loadRegionLocked(regionKey);
            ClaimMerge merge = mergeClaims(baseRegion, claims);
            if (merge.updates().isEmpty()) {
                return;
            }
            appendToJournal(regionKey, baseRegion, merge.updates());
            cache.putRegion(regionKey, merge.region());
            regionRecordCounts.put(regionKey, merge.region().recordCount());
            journalEntries.addTo(regionKey, merge.updates().size());
            if (merge.waterChanged()) {
                riverRevision.incrementAndGet();
            }
            for (Claim pending : claims) {
                pending.completed = true;
            }
        } catch (IOException failure) {
            for (Claim pending : claims) {
                pending.fail(failure);
            }
        }
    }

    private record ClaimMerge(SemanticRegionShard region, List<ChunkGenerationSemantics> updates, boolean waterChanged) {
    }

    /**
     * Merges each claim into the region in order. A claim that conflicts fails alone; one that changes nothing
     * completes at once only if the record it matched was already stored before this batch.
     */
    private static ClaimMerge mergeClaims(SemanticRegionShard baseRegion, List<Claim> claims) {
        SemanticRegionShard nextRegion = baseRegion;
        List<ChunkGenerationSemantics> updates = new ArrayList<>(claims.size());
        boolean water = false;
        for (Claim pending : claims) {
            ChunkGenerationSemantics update = pending.update;
            ChunkGenerationSemantics existing = nextRegion.get(update.chunkX(), update.chunkZ());
            ChunkGenerationSemantics merged;
            try {
                merged = existing == null ? update : existing.merge(update);
            } catch (IllegalArgumentException | IllegalStateException failure) {
                pending.fail(failure);
                continue;
            }
            if (merged == existing || merged.equals(existing)) {
                pending.completed = existing == baseRegion.get(update.chunkX(), update.chunkZ());
                continue;
            }
            nextRegion = nextRegion.withRecord(merged);
            updates.add(merged);
            water |= waterChanged(existing, merged);
            pending.persisted = true;
        }
        return new ClaimMerge(nextRegion, updates, water);
    }

    /** Appends without holding the publication lock, so readers see the base region until the append lands. */
    private void appendToJournal(
            long regionKey,
            SemanticRegionShard baseRegion,
            List<ChunkGenerationSemantics> updates
    ) throws IOException {
        ensureJournalStorage();
        boolean existingJournal = journalEntries.containsKey(regionKey);
        appendingRegionKey = regionKey;
        appendingBase = baseRegion;
        publicationLock.unlock();
        try {
            SemanticJournal.append(directory, RegionChunkGrid.regionX(regionKey), RegionChunkGrid.regionZ(regionKey),
                    updates, unpublished, durability, existingJournal);
        } catch (SemanticJournal.AppendFailure failure) {
            journalFailure = failure;
            throw failure;
        } catch (RuntimeException | Error failure) {
            journalFailure = new IOException("Generation semantic batch failed unexpectedly.", failure);
            throw failure;
        } finally {
            publicationLock.lock();
            appendingBase = null;
        }
    }

    private int discardUnstoredClaims(long regionKey, WorldChunkInventory stored, Set<Long> selected) throws IOException {
        int regionX = RegionChunkGrid.regionX(regionKey);
        int regionZ = RegionChunkGrid.regionZ(regionKey);
        SemanticRegionShard previous = loadRegionLocked(regionKey);
        SemanticRegionShard replacement = previous.retainingStoredClaims(stored, selected);
        int count = previous.recordCount() - replacement.recordCount();
        if (count == 0) {
            return 0;
        }
        String hash = publishShard(regionX, regionZ, replacement.encode());
        String previousHash = shardHashes.put(regionKey, hash);
        regionRecordCounts.put(regionKey, replacement.recordCount());
        cache.putRegion(regionKey, replacement);
        storage.deleteUnreferencedShard(regionX, regionZ, previousHash, hash);
        return count;
    }

    private void loadShards() throws IOException {
        if (!storage.existsSafely()) {
            return;
        }
        List<Path> shardFiles = storage.shardFiles();
        List<Path> pointerFiles = storage.pointerFiles();
        Long2ObjectOpenHashMap<Path> journals = storage.journals();
        Path catalogFile = storage.catalog();
        if (!Files.exists(catalogFile, LinkOption.NOFOLLOW_LINKS)) {
            if (!shardFiles.isEmpty() || !pointerFiles.isEmpty()) {
                throw new IOException("Generation semantic shard catalog is missing: " + catalogFile);
            }
            loadRegions(journals);
            return;
        }
        if (!Files.isRegularFile(catalogFile, LinkOption.NOFOLLOW_LINKS)) {
            throw new IOException("Generation semantic shard catalog is not a regular file: " + catalogFile);
        }
        for (long regionKey : SemanticCatalog.read(catalogFile)) {
            loadCatalogedShard(regionKey);
        }
        loadRegions(journals);
    }

    private void loadCatalogedShard(long regionKey) throws IOException {
        int regionX = RegionChunkGrid.regionX(regionKey);
        int regionZ = RegionChunkGrid.regionZ(regionKey);
        Path pointerFile = storage.pointer(regionX, regionZ);
        if (!Files.isRegularFile(pointerFile, LinkOption.NOFOLLOW_LINKS)) {
            throw new IOException("Generation semantic catalog references a missing shard pointer: " + pointerFile);
        }
        String shardHash = SemanticShardPointer.read(pointerFile, regionX, regionZ);
        Path file = storage.shard(regionX, regionZ, shardHash);
        if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) {
            throw new IOException("Generation semantic catalog references a missing shard: " + file);
        }
        SemanticShardCodec.Metadata metadata = SemanticShardCodec.readMetadata(file, shardHash);
        if (metadata.regionX() != regionX || metadata.regionZ() != regionZ) {
            throw new IOException("Generation semantic shard name does not match its coordinates: " + file);
        }
        shardHashes.put(regionKey, shardHash);
        regionRecordCounts.put(regionKey, metadata.recordCount());
    }

    private void loadRegions(Long2ObjectOpenHashMap<Path> journals) throws IOException {
        ArrayList<Long> compact = new ArrayList<>();
        ArrayList<Long> ordered = new ArrayList<>(journals.keySet());
        ordered.sort(RegionChunkGrid::compareRegionKeys);
        for (long regionKey : ordered) {
            SemanticRegionShard region = readBaseRegion(regionKey);
            Path journal = journals.get(regionKey);
            if (journal != null) {
                SemanticJournal.Replay replay = SemanticJournal.replay(
                        journal, RegionChunkGrid.regionX(regionKey), RegionChunkGrid.regionZ(regionKey));
                region = replayClaims(journal, region, replay.claims());
                if (replay.entryCount() > 0) {
                    journalEntries.put(regionKey, replay.entryCount());
                }
                if (replay.entryCount() >= JOURNAL_COMPACTION_ENTRIES
                        || replay.validBytes() >= JOURNAL_COMPACTION_BYTES) {
                    compact.add(regionKey);
                }
            }
            regionRecordCounts.put(regionKey, region.recordCount());
            cache.putRegion(regionKey, region);
        }
        for (long regionKey : compact) {
            compactJournal(regionKey);
        }
        regionDecodeCount = 0L;
    }

    private static SemanticRegionShard replayClaims(
            Path file,
            SemanticRegionShard base,
            List<ChunkGenerationSemantics> claims
    ) throws IOException {
        SemanticRegionShard region = base;
        for (ChunkGenerationSemantics claim : claims) {
            ChunkGenerationSemantics existing = region.get(claim.chunkX(), claim.chunkZ());
            ChunkGenerationSemantics merged;
            try {
                merged = existing == null ? claim : existing.merge(claim);
            } catch (IllegalStateException | IllegalArgumentException error) {
                throw new IOException("Generation semantic journal conflicts with existing truth: " + file, error);
            }
            region = region.withRecord(merged);
        }
        return region;
    }

    private void compactJournal(long regionKey) throws IOException {
        if (!journalEntries.containsKey(regionKey)) {
            return;
        }
        int regionX = RegionChunkGrid.regionX(regionKey);
        int regionZ = RegionChunkGrid.regionZ(regionKey);
        SemanticRegionShard region = loadRegionLocked(regionKey);
        String shardHash = publishShard(regionX, regionZ, region.encode());
        String previousHash = publishCatalogIfFirstShard(regionKey);
        shardHashes.put(regionKey, shardHash);
        if (Files.deleteIfExists(storage.journal(regionX, regionZ))) {
            AtomicFilePublisher.SEMANTICS.forceDirectory(directory);
        }
        journalEntries.remove(regionKey);
        storage.deleteUnreferencedShard(regionX, regionZ, previousHash, shardHash);
    }

    /** Publishes the shard bytes, then repoints the region at them; returns the new shard hash. */
    private String publishShard(int regionX, int regionZ, byte[] encoded) throws IOException {
        String shardHash = SemanticShardCodec.sha256(encoded);
        publisher.publish(directory, regionX, regionZ, encoded);
        pointerPublisher.publish(directory, regionX, regionZ, shardHash);
        return shardHash;
    }

    /** Adds the region to the catalog if it has no shard yet; returns the hash of its current shard, if any. */
    private String publishCatalogIfFirstShard(long regionKey) throws IOException {
        String previousHash = shardHashes.get(regionKey);
        if (previousHash == null) {
            TreeSet<Long> nextRegions = new TreeSet<>(RegionChunkGrid::compareRegionKeys);
            nextRegions.addAll(shardHashes.keySet());
            nextRegions.add(regionKey);
            catalogPublisher.publish(directory, nextRegions);
        }
        return previousHash;
    }

    private ChunkGenerationSemantics getRecordLocked(int chunkX, int chunkZ) throws IOException {
        requireJournalUsable();
        long regionKey = RegionChunkGrid.packRegion(chunkX >> REGION_SHIFT, chunkZ >> REGION_SHIFT);
        if (!regionRecordCounts.containsKey(regionKey)) {
            return null;
        }
        return loadRegionLocked(regionKey).get(chunkX, chunkZ);
    }

    private SemanticRegionShard loadRegionLocked(long regionKey) throws IOException {
        requireJournalUsable();
        if (appendingBase != null && appendingRegionKey == regionKey) {
            return appendingBase;
        }
        SemanticRegionShard cached = cache.region(regionKey);
        if (cached != null) {
            return cached;
        }
        SemanticRegionShard region = readBaseRegion(regionKey);
        if (journalEntries.containsKey(regionKey)) {
            int regionX = RegionChunkGrid.regionX(regionKey);
            int regionZ = RegionChunkGrid.regionZ(regionKey);
            Path journal = storage.journal(regionX, regionZ);
            SemanticJournal.Replay replay = SemanticJournal.replay(journal, regionX, regionZ);
            region = replayClaims(journal, region, replay.claims());
        }
        regionDecodeCount++;
        cache.putRegion(regionKey, region);
        return region;
    }

    private SemanticRegionSummary loadSummaryLocked(long regionKey) throws IOException {
        requireJournalUsable();
        SemanticRegionSummary cached = cache.summary(regionKey);
        if (cached != null) {
            return cached;
        }
        SemanticRegionShard cachedRegion = cache.region(regionKey);
        if (cachedRegion != null) {
            SemanticRegionSummary summary = cachedRegion.summary();
            cache.putSummary(regionKey, summary);
            return summary;
        }
        if (journalEntries.containsKey(regionKey)) {
            return loadRegionLocked(regionKey).summary();
        }
        String shardHash = shardHashes.get(regionKey);
        if (shardHash == null) {
            return SemanticRegionSummary.empty();
        }
        int regionX = RegionChunkGrid.regionX(regionKey);
        int regionZ = RegionChunkGrid.regionZ(regionKey);
        Path file = storage.shard(regionX, regionZ, shardHash);
        SemanticShardCodec.Summary stored = SemanticShardCodec.readSummary(file, shardHash);
        if (stored.regionX() != regionX || stored.regionZ() != regionZ) {
            throw new IOException("Generation semantic shard name does not match its coordinates: " + file);
        }
        cache.putSummary(regionKey, stored.semantics());
        return stored.semantics();
    }

    private SemanticRegionShard readBaseRegion(long regionKey) throws IOException {
        int regionX = RegionChunkGrid.regionX(regionKey);
        int regionZ = RegionChunkGrid.regionZ(regionKey);
        String shardHash = shardHashes.get(regionKey);
        if (shardHash == null) {
            return new SemanticRegionShard(regionX, regionZ);
        }
        Path file = storage.shard(regionX, regionZ, shardHash);
        SemanticRegionShard region = SemanticShardCodec.read(file, shardHash);
        if (region.regionX() != regionX || region.regionZ() != regionZ) {
            throw new IOException("Generation semantic shard name does not match its coordinates: " + file);
        }
        return region;
    }

    private void requireJournalUsable() throws IOException {
        if (journalFailure != null) {
            throw new IOException("Generation semantic journal requires recovery before further access.", journalFailure);
        }
    }

    private void ensureJournalStorage() throws IOException {
        if (journalStorageReady) {
            return;
        }
        storage.ensureCreated();
        journalStorageReady = true;
    }

    private List<Long> allRegionKeys() {
        ArrayList<Long> ordered = new ArrayList<>(regionRecordCounts.keySet());
        ordered.sort(RegionChunkGrid::compareRegionKeys);
        return ordered;
    }

    private int totalRecordCountLocked() {
        int total = 0;
        for (int count : regionRecordCounts.values()) {
            total = Math.addExact(total, count);
        }
        return total;
    }

    private static boolean waterChanged(ChunkGenerationSemantics existing, ChunkGenerationSemantics merged) {
        return existing == null ? !merged.riverFeatures().isEmpty() : !existing.riverFeatures().equals(merged.riverFeatures());
    }

    /** The search's view of the regions; callers already hold both locks. */
    private final class LockedRegions implements SemanticNearestSearch.Regions {
        @Override
        public List<Long> regionKeys() throws IOException {
            requireJournalUsable();
            return allRegionKeys();
        }

        @Override
        public SemanticRegionSummary summary(long regionKey) throws IOException {
            return loadSummaryLocked(regionKey);
        }

        @Override
        public SemanticRegionShard region(long regionKey) throws IOException {
            return loadRegionLocked(regionKey);
        }
    }

    public enum SemanticKind {
        SURFACE_BIOME,
        CAVE_BIOME,
        REGION,
        RIVER_PROFILE,
        OBJECT,
        STRUCTURE
    }

    public record Query(
            SemanticKind kind,
            String key,
            ChunkGenerationSemantics.BlockPosition origin,
            int maxChunkRadius,
            OptionalLong activationFilter
    ) {
        public Query {
            kind = Objects.requireNonNull(kind, "kind");
            key = ChunkGenerationSemantics.requireResourceKey(key);
            origin = Objects.requireNonNull(origin, "origin");
            if (maxChunkRadius < 0) {
                throw new IllegalArgumentException("Maximum chunk radius must not be negative: " + maxChunkRadius);
            }
            activationFilter = Objects.requireNonNull(activationFilter, "activationFilter");
            if (activationFilter.isPresent() && activationFilter.getAsLong() <= 0L) {
                throw new IllegalArgumentException(
                        "Generation activation IDs must be positive: " + activationFilter.getAsLong()
                );
            }
        }

        public static Query acrossActivations(
                SemanticKind kind,
                String key,
                ChunkGenerationSemantics.BlockPosition origin,
                int maxChunkRadius
        ) {
            return new Query(kind, key, origin, maxChunkRadius, OptionalLong.empty());
        }

        public static Query forActivation(
                SemanticKind kind,
                String key,
                ChunkGenerationSemantics.BlockPosition origin,
                int maxChunkRadius,
                long activationId
        ) {
            return new Query(kind, key, origin, maxChunkRadius, OptionalLong.of(activationId));
        }
    }

    public record ChunkReference(int chunkX, int chunkZ, long activationId) {
        public ChunkReference {
            if (activationId <= 0L) {
                throw new IllegalArgumentException("Generation activation IDs must be positive: " + activationId);
            }
        }
    }

    public record Match(
            SemanticKind kind,
            String key,
            ChunkReference chunk,
            Optional<ChunkGenerationSemantics.BlockPosition> exactPosition
    ) {
        public Match {
            kind = Objects.requireNonNull(kind, "kind");
            key = ChunkGenerationSemantics.requireResourceKey(key);
            chunk = Objects.requireNonNull(chunk, "chunk");
            exactPosition = Objects.requireNonNull(exactPosition, "exactPosition");
            if ((kind == SemanticKind.STRUCTURE) != exactPosition.isPresent()) {
                throw new IllegalArgumentException("Only structure matches have an exact block position");
            }
        }
    }

    public record RiverQuery(
            Set<HydrologyFeatureType> types,
            ChunkGenerationSemantics.BlockPosition origin,
            int maxChunkRadius,
            OptionalLong activationFilter
    ) {
        public RiverQuery {
            types = Set.copyOf(Objects.requireNonNull(types, "types"));
            if (types.isEmpty()) {
                throw new IllegalArgumentException("River semantic queries require a feature type.");
            }
            origin = Objects.requireNonNull(origin, "origin");
            if (maxChunkRadius < 0) {
                throw new IllegalArgumentException("Maximum chunk radius must not be negative.");
            }
            activationFilter = Objects.requireNonNull(activationFilter, "activationFilter");
        }

        public static RiverQuery acrossActivations(
                Set<HydrologyFeatureType> types,
                ChunkGenerationSemantics.BlockPosition origin,
                int maxChunkRadius
        ) {
            return new RiverQuery(
                    types,
                    origin,
                    maxChunkRadius,
                    OptionalLong.empty()
            );
        }
    }

    public record RiverMatch(
            ChunkGenerationSemantics.RiverFeatureOccurrence occurrence,
            ChunkReference chunk
    ) {
        public RiverMatch {
            occurrence = Objects.requireNonNull(occurrence, "occurrence");
            chunk = Objects.requireNonNull(chunk, "chunk");
        }
    }

    @FunctionalInterface
    public interface RecordConsumer {
        void accept(ChunkGenerationSemantics semantics) throws IOException;
    }

    @FunctionalInterface
    public interface SealedClaimConsumer {
        void accept(int chunkX, int chunkZ) throws IOException;
    }


    @FunctionalInterface
    interface ShardPublisher {
        void publish(Path directory, int regionX, int regionZ, byte[] encoded) throws IOException;
    }

    @FunctionalInterface
    interface PointerPublisher {
        void publish(Path directory, int regionX, int regionZ, String hash) throws IOException;
    }

    @FunctionalInterface
    interface CatalogPublisher {
        void publish(Path directory, Set<Long> regionKeys) throws IOException;
    }

    static final class Claim {
        final ChunkGenerationSemantics update;
        boolean persisted;
        boolean completed;
        private Throwable failure;

        Claim(ChunkGenerationSemantics update) {
            this.update = update;
        }

        boolean fail(Throwable failure) {
            if (!completed) {
                this.failure = failure;
                persisted = false;
                completed = true;
                return true;
            }
            return this.failure == failure;
        }

        boolean result() throws IOException {
            if (failure instanceof IOException ioFailure) {
                throw ioFailure;
            }
            if (failure instanceof RuntimeException runtimeFailure) {
                throw runtimeFailure;
            }
            if (failure instanceof Error error) {
                throw error;
            }
            return persisted;
        }
    }
}
