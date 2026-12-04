package art.arcane.iris.world.history;

import art.arcane.iris.world.storage.DeferredDurability;

import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.locks.LockSupport;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static art.arcane.iris.world.history.SavedBiomeRegionFile.REGION_CHUNKS;
import static art.arcane.iris.world.history.SavedBiomeRegionFile.REGION_SHIFT;
import static art.arcane.iris.world.history.SavedBiomeRegionFile.slot;

public final class SavedBiomeStore {
    private static final Pattern REGION_FILE = Pattern.compile("r\\.(-?[0-9]+)\\.(-?[0-9]+)\\.ibio");
    private static final int MAXIMUM_CACHED_REGIONS = 64;
    private static final int MAXIMUM_CACHED_CHUNKS = 128;
    private static final long MAXIMUM_CACHED_BYTES = 64L * 1024L * 1024L;
    private static final int MAXIMUM_WRITE_BATCH = 64;
    private static final long WRITE_PARK_NANOS = 10_000_000L;
    private static final int WRITE_STRIPES = 64;
    private static final int REGION_SLOT_MASK = 31;

    private final Path dimensionRoot;
    private final Path directory;
    private final boolean unpublished;
    private final DeferredDurability durability;
    private final WriteStripe[] regionLocks = new WriteStripe[WRITE_STRIPES];
    private final LinkedHashMap<Long, SavedBiomeRegionFile> regions = new LinkedHashMap<>(64, 0.75F, true);
    private final LinkedHashMap<Long, Optional<SavedBiomeChunk>> chunks = new LinkedHashMap<>(128, 0.75F, true);
    private long cachedBytes;
    private volatile IOException writeFailure;

    private SavedBiomeStore(Path dimensionRoot, boolean unpublished) throws IOException {
        this.dimensionRoot = Objects.requireNonNull(dimensionRoot, "dimensionRoot").toAbsolutePath().normalize();
        this.unpublished = unpublished;
        this.durability = new DeferredDurability(
                DeferredDurability.DEFAULT_FLUSH_DELAY_MILLIS, failure -> writeFailure = failure);
        directory = this.dimensionRoot.resolve("iris/generation/biomes");
        requireSafeAncestors();
        for (int index = 0; index < regionLocks.length; index++) {
            regionLocks[index] = new WriteStripe();
        }
    }

    public static SavedBiomeStore open(Path dimensionRoot) throws IOException {
        return open(dimensionRoot, false);
    }

    static SavedBiomeStore open(Path dimensionRoot, boolean unpublished) throws IOException {
        return new SavedBiomeStore(dimensionRoot, unpublished);
    }

    public Path storageDirectory() {
        return directory;
    }

    public Optional<SavedBiomeChunk> get(int chunkX, int chunkZ) throws IOException {
        long chunkKey = key(chunkX, chunkZ);
        synchronized (chunks) {
            Optional<SavedBiomeChunk> cached = chunks.get(chunkKey);
            if (cached != null) {
                return cached;
            }
        }
        synchronized (regionLock(chunkX, chunkZ)) {
            requireWritable();
            synchronized (chunks) {
                Optional<SavedBiomeChunk> cached = chunks.get(chunkKey);
                if (cached != null) {
                    return cached;
                }
            }
            SavedBiomeRegionFile region = region(chunkX, chunkZ);
            int slot = slot(chunkX, chunkZ);
            Optional<SavedBiomeChunk> result = region.contains(slot)
                    ? Optional.of(region.read(slot)) : Optional.empty();
            cacheChunk(chunkKey, result);
            return result;
        }
    }

    public Optional<SavedBiomeChunk> cached(int chunkX, int chunkZ) {
        synchronized (chunks) {
            return chunks.getOrDefault(key(chunkX, chunkZ), Optional.empty());
        }
    }

    public boolean claimAndPersist(SavedBiomeChunk chunk) throws IOException {
        SavedBiomeChunk required = Objects.requireNonNull(chunk, "chunk");
        WriteStripe lock = regionLock(required.chunkX(), required.chunkZ());
        requireWritable();
        if (cached(required.chunkX(), required.chunkZ()).isPresent()) {
            synchronized (lock) {
                if (alreadyClaimed(required)) {
                    return false;
                }
            }
        }
        PendingWrite pending = new PendingWrite(required, SavedBiomeRegionFile.frame(SavedBiomeCodec.encode(required)));
        lock.pending.add(pending);
        while (!pending.settled) {
            if (!lock.writer.compareAndSet(false, true)) {
                LockSupport.parkNanos(pending, WRITE_PARK_NANOS);
                continue;
            }
            try {
                synchronized (lock) {
                    while (!pending.completed) {
                        persistPending(lock);
                    }
                }
            } finally {
                lock.writer.set(false);
                PendingWrite next = lock.pending.peek();
                if (next != null) {
                    LockSupport.unpark(next.owner);
                }
            }
        }
        if (pending.failure != null) {
            throw pending.failure;
        }
        return pending.persisted;
    }

    private void persistPending(WriteStripe stripe) {
        Map<Long, List<PendingWrite>> batches = new LinkedHashMap<>();
        List<PendingWrite> polled = new ArrayList<>(MAXIMUM_WRITE_BATCH);
        PendingWrite grouping = null;
        try {
            for (int count = 0; count < MAXIMUM_WRITE_BATCH; count++) {
                grouping = stripe.pending.poll();
                if (grouping == null) {
                    break;
                }
                polled.add(grouping);
                long regionKey = key(grouping.chunk.chunkX() >> REGION_SHIFT, grouping.chunk.chunkZ() >> REGION_SHIFT);
                batches.computeIfAbsent(regionKey, ignored -> new ArrayList<>()).add(grouping);
                grouping = null;
            }
            for (List<PendingWrite> batch : batches.values()) {
                persistBatch(batch);
            }
        } catch (RuntimeException | Error failure) {
            IOException unavailable = new IOException("Saved biome append failed unexpectedly", failure);
            writeFailure = unavailable;
            if (grouping != null) {
                grouping.fail(unavailable);
            }
            for (List<PendingWrite> batch : batches.values()) {
                for (PendingWrite pending : batch) {
                    if (!pending.completed) {
                        pending.fail(unavailable);
                    }
                }
            }
            throw failure;
        } finally {
            for (PendingWrite pending : polled) {
                pending.settle();
            }
        }
    }

    private void persistBatch(List<PendingWrite> batch) {
        Map<Integer, PendingWrite> claimed = claimSlots(batch);
        if (claimed.isEmpty()) {
            return;
        }
        try {
            appendClaimed(batch.getFirst().chunk, claimed);
        } catch (IOException failure) {
            for (PendingWrite pending : batch) {
                if (!pending.completed) {
                    pending.failure = failure;
                }
            }
        }
        for (PendingWrite pending : batch) {
            pending.completed = true;
        }
    }

    /** One write per region slot; chunks already stored complete at once, and conflicting claims fail alone. */
    private Map<Integer, PendingWrite> claimSlots(List<PendingWrite> batch) {
        Map<Integer, PendingWrite> claimed = new LinkedHashMap<>();
        for (PendingWrite pending : batch) {
            try {
                if (alreadyClaimed(pending.chunk)) {
                    pending.completed = true;
                    continue;
                }
                int slot = slot(pending.chunk.chunkX(), pending.chunk.chunkZ());
                PendingWrite previous = claimed.get(slot);
                if (previous == null) {
                    claimed.put(slot, pending);
                } else if (!previous.chunk.equals(pending.chunk)) {
                    throw new IOException("Conflicting saved biome claim at chunk "
                            + pending.chunk.chunkX() + ", " + pending.chunk.chunkZ());
                }
            } catch (IOException failure) {
                pending.fail(failure);
            }
        }
        return claimed;
    }

    private void appendClaimed(SavedBiomeChunk first, Map<Integer, PendingWrite> claimed) throws IOException {
        requireWritable();
        SavedBiomeRegionFile region = region(first.chunkX(), first.chunkZ());
        ensureRegionFile(region);
        List<byte[]> records = new ArrayList<>(claimed.size());
        for (PendingWrite pending : claimed.values()) {
            records.add(pending.record);
        }
        long offset = region.append(records, !unpublished, durability, failure -> writeFailure = failure);
        for (PendingWrite pending : claimed.values()) {
            SavedBiomeChunk chunk = pending.chunk;
            region.index(slot(chunk.chunkX(), chunk.chunkZ()), offset,
                    pending.record.length - SavedBiomeRegionFile.RECORD_FRAME_BYTES);
            cacheChunk(key(chunk.chunkX(), chunk.chunkZ()), Optional.of(chunk));
            pending.persisted = true;
            offset += pending.record.length;
        }
    }

    public void sync() throws IOException {
        try {
            durability.sync();
        } catch (IOException failure) {
            writeFailure = failure;
            throw failure;
        }
    }

    public int discardUnstoredClaims(WorldChunkInventory inventory, Set<Long> selectedActivations) throws IOException {
        Objects.requireNonNull(inventory, "inventory");
        Set<Long> selected = Set.copyOf(selectedActivations);
        for (long activationId : selected) {
            if (activationId <= 0L) {
                throw new IllegalArgumentException("Saved biome activation must be positive");
            }
        }
        requireSafeAncestors();
        if (selected.isEmpty() || !Files.exists(directory, LinkOption.NOFOLLOW_LINKS)) {
            return 0;
        }
        int removed = 0;
        try (DirectoryStream<Path> files = Files.newDirectoryStream(directory, "r.*.*.ibio")) {
            for (Path path : files) {
                Matcher matcher = REGION_FILE.matcher(path.getFileName().toString());
                if (!matcher.matches()) {
                    continue;
                }
                int regionX = parseRegionCoordinate(matcher.group(1));
                int regionZ = parseRegionCoordinate(matcher.group(2));
                removed = Math.addExact(removed, discardRegionClaims(regionX, regionZ, inventory, selected));
            }
        }
        return removed;
    }

    int cachedRegionCount() {
        synchronized (regions) {
            return regions.size();
        }
    }

    int cachedChunkCount() {
        synchronized (chunks) {
            return chunks.size();
        }
    }

    long cachedByteCount() {
        synchronized (chunks) {
            return cachedBytes;
        }
    }

    private int discardRegionClaims(
            int regionX,
            int regionZ,
            WorldChunkInventory inventory,
            Set<Long> selected
    ) throws IOException {
        int firstChunkX = regionX << REGION_SHIFT;
        int firstChunkZ = regionZ << REGION_SHIFT;
        synchronized (regionLock(firstChunkX, firstChunkZ)) {
            requireWritable();
            SavedBiomeRegionFile region = region(firstChunkX, firstChunkZ);
            boolean[] discarded = new boolean[REGION_CHUNKS];
            int count = 0;
            for (int slot = 0; slot < REGION_CHUNKS; slot++) {
                int chunkX = firstChunkX + (slot & REGION_SLOT_MASK);
                int chunkZ = firstChunkZ + (slot >> REGION_SHIFT);
                if (region.contains(slot) && !inventory.contains(chunkX, chunkZ)
                        && selected.contains(region.read(slot).activationId())) {
                    discarded[slot] = true;
                    count++;
                }
            }
            if (count != 0) {
                rewriteRegion(region, discarded);
            }
            return count;
        }
    }

    private boolean alreadyClaimed(SavedBiomeChunk chunk) throws IOException {
        requireWritable();
        Optional<SavedBiomeChunk> existing = get(chunk.chunkX(), chunk.chunkZ());
        if (existing.isEmpty()) {
            return false;
        }
        if (!existing.get().equals(chunk)) {
            throw new IOException("Conflicting saved biome claim at chunk " + chunk.chunkX() + ", " + chunk.chunkZ());
        }
        return true;
    }

    private SavedBiomeRegionFile region(int chunkX, int chunkZ) throws IOException {
        int regionX = chunkX >> REGION_SHIFT;
        int regionZ = chunkZ >> REGION_SHIFT;
        long regionKey = key(regionX, regionZ);
        synchronized (regions) {
            SavedBiomeRegionFile cached = regions.get(regionKey);
            if (cached != null) {
                return cached;
            }
        }
        requireSafeAncestors();
        SavedBiomeRegionFile loaded = SavedBiomeRegionFile.open(directory, regionX, regionZ);
        synchronized (regions) {
            regions.put(regionKey, loaded);
            while (regions.size() > MAXIMUM_CACHED_REGIONS) {
                regions.remove(regions.keySet().iterator().next());
            }
        }
        return loaded;
    }

    private void ensureRegionFile(SavedBiomeRegionFile region) throws IOException {
        if (region.isReady()) {
            return;
        }
        requireSafeAncestors();
        region.createIfMissing(directory);
    }

    private void rewriteRegion(SavedBiomeRegionFile region, boolean[] discarded) throws IOException {
        region.rewriteWithout(discarded, directory);
        synchronized (regions) {
            regions.remove(key(region.regionX(), region.regionZ()));
        }
        synchronized (chunks) {
            for (int slot = 0; slot < REGION_CHUNKS; slot++) {
                long chunkKey = key((region.regionX() << REGION_SHIFT) + (slot & REGION_SLOT_MASK),
                        (region.regionZ() << REGION_SHIFT) + (slot >> REGION_SHIFT));
                Optional<SavedBiomeChunk> removed = chunks.remove(chunkKey);
                if (removed != null && removed.isPresent()) {
                    cachedBytes -= removed.get().estimatedBytes();
                }
            }
        }
        SavedBiomeRegionFile.forceDirectory(directory);
    }

    private static int parseRegionCoordinate(String coordinate) throws IOException {
        try {
            int parsed = Integer.parseInt(coordinate);
            if (parsed < Integer.MIN_VALUE >> REGION_SHIFT || parsed > Integer.MAX_VALUE >> REGION_SHIFT) {
                throw new IOException("Saved biome region coordinate is out of range");
            }
            return parsed;
        } catch (NumberFormatException failure) {
            throw new IOException("Invalid saved biome region coordinate", failure);
        }
    }

    private void requireSafeAncestors() throws IOException {
        for (Path path = directory; path != null && path.startsWith(dimensionRoot); path = path.getParent()) {
            if (Files.isSymbolicLink(path)) {
                throw new IOException("Saved biome storage must not use symbolic links: " + path);
            }
        }
    }

    private void cacheChunk(long key, Optional<SavedBiomeChunk> value) {
        synchronized (chunks) {
            Optional<SavedBiomeChunk> previous = chunks.remove(key);
            if (previous != null && previous.isPresent()) {
                cachedBytes -= previous.get().estimatedBytes();
            }
            long weight = value.map(SavedBiomeChunk::estimatedBytes).orElse(0L);
            if (weight > MAXIMUM_CACHED_BYTES) {
                return;
            }
            chunks.put(key, value);
            cachedBytes += weight;
            Iterator<Map.Entry<Long, Optional<SavedBiomeChunk>>> entries = chunks.entrySet().iterator();
            while (chunks.size() > MAXIMUM_CACHED_CHUNKS || cachedBytes > MAXIMUM_CACHED_BYTES) {
                Optional<SavedBiomeChunk> removed = entries.next().getValue();
                cachedBytes -= removed.map(SavedBiomeChunk::estimatedBytes).orElse(0L);
                entries.remove();
            }
        }
    }

    private WriteStripe regionLock(int chunkX, int chunkZ) {
        long mixed = key(chunkX >> REGION_SHIFT, chunkZ >> REGION_SHIFT);
        mixed ^= mixed >>> 33;
        mixed *= 0xff51afd7ed558ccdL;
        mixed ^= mixed >>> 33;
        mixed *= 0xc4ceb9fe1a85ec53L;
        mixed ^= mixed >>> 33;
        return regionLocks[(int) (mixed ^ (mixed >>> 32)) & (regionLocks.length - 1)];
    }

    private static long key(int x, int z) {
        return (long) x << 32 | z & 0xffffffffL;
    }

    private void requireWritable() throws IOException {
        if (writeFailure != null) {
            throw new IOException("Saved biome writes are unavailable after an uncertain append", writeFailure);
        }
    }

    private static final class WriteStripe {
        private final ConcurrentLinkedQueue<PendingWrite> pending = new ConcurrentLinkedQueue<>();
        private final AtomicBoolean writer = new AtomicBoolean();
    }

    private static final class PendingWrite {
        private final SavedBiomeChunk chunk;
        private final byte[] record;
        private final Thread owner = Thread.currentThread();
        private boolean completed;
        private boolean persisted;
        private IOException failure;
        private volatile boolean settled;

        private PendingWrite(SavedBiomeChunk chunk, byte[] record) {
            this.chunk = chunk;
            this.record = record;
        }

        private void fail(IOException cause) {
            failure = cause;
            completed = true;
        }

        private void settle() {
            if (!completed || settled) {
                return;
            }
            settled = true;
            LockSupport.unpark(owner);
        }
    }
}
