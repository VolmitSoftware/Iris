package art.arcane.iris.world.history;

import art.arcane.iris.generation.runtime.ThreadSlots;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * A loaded boundary's chunks, read from their region masks on demand. A bounded number of masks stays resident, and
 * each thread remembers the last region it asked about, so a run of queries in one region skips the shared cache.
 */
final class BoundaryMaskSource implements GenerationBoundary.HistoricalChunkSource {
    private static final int MAXIMUM_CACHED_MASKS = 64;

    private final Path directory;
    private final long[] regionKeys;
    private final Long2ObjectOpenHashMap<String> shardHashes;
    private final LinkedHashMap<Long, byte[]> masks = new LinkedHashMap<>(MAXIMUM_CACHED_MASKS, 0.75F, true);
    private final ThreadSlots<RegionMask> lastRegion = ThreadSlots.bindings();

    BoundaryMaskSource(Path directory, long[] regionKeys, Long2ObjectOpenHashMap<String> shardHashes) {
        this.directory = directory;
        this.regionKeys = regionKeys;
        this.shardHashes = shardHashes;
    }

    @Override
    public boolean contains(int chunkX, int chunkZ) throws IOException {
        long regionKey = RegionChunkGrid.packRegion(
                Math.floorDiv(chunkX, RegionChunkGrid.CHUNKS_PER_SIDE),
                Math.floorDiv(chunkZ, RegionChunkGrid.CHUNKS_PER_SIDE)
        );
        RegionMask region = lastRegion.get();
        if (region == null || region.key() != regionKey) {
            region = new RegionMask(regionKey, residentMask(regionKey));
            lastRegion.set(region);
        }
        byte[] mask = region.mask();
        return mask != null && BoundaryMaskShard.contains(mask, RegionChunkGrid.chunkIndex(chunkX, chunkZ));
    }

    @Override
    public synchronized void forEach(GenerationBoundary.ChunkConsumer consumer) throws IOException {
        for (long regionKey : regionKeys) {
            byte[] mask = load(regionKey, shardHashes.get(regionKey));
            int minimumChunkX = RegionChunkGrid.regionX(regionKey) * RegionChunkGrid.CHUNKS_PER_SIDE;
            int minimumChunkZ = RegionChunkGrid.regionZ(regionKey) * RegionChunkGrid.CHUNKS_PER_SIDE;
            for (int chunkIndex = 0; chunkIndex < RegionChunkGrid.CHUNK_COUNT; chunkIndex++) {
                if (!BoundaryMaskShard.contains(mask, chunkIndex)) {
                    continue;
                }
                consumer.accept(
                        minimumChunkX + chunkIndex % RegionChunkGrid.CHUNKS_PER_SIDE,
                        minimumChunkZ + chunkIndex / RegionChunkGrid.CHUNKS_PER_SIDE
                );
            }
        }
    }

    @Override
    public synchronized int cachedRegionCount() {
        return masks.size();
    }

    private byte[] residentMask(long regionKey) throws IOException {
        String hash = shardHashes.get(regionKey);
        if (hash == null) {
            return null;
        }
        synchronized (this) {
            return load(regionKey, hash);
        }
    }

    private byte[] load(long regionKey, String hash) throws IOException {
        byte[] cached = masks.get(regionKey);
        if (cached != null) {
            return cached;
        }
        byte[] loaded = BoundaryMaskShard.load(directory, hash);
        masks.put(regionKey, loaded);
        while (masks.size() > MAXIMUM_CACHED_MASKS) {
            Iterator<Map.Entry<Long, byte[]>> entries = masks.entrySet().iterator();
            entries.next();
            entries.remove();
        }
        return loaded;
    }

    private record RegionMask(long key, byte[] mask) {
    }
}
