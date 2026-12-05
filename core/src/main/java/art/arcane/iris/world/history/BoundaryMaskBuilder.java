package art.arcane.iris.world.history;

import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongArrays;

import java.io.IOException;

/** Collects a boundary's historical chunks into per-region masks, then publishes them with their catalog. */
final class BoundaryMaskBuilder {
    private final Long2ObjectOpenHashMap<byte[]> masks = new Long2ObjectOpenHashMap<>();
    private int chunkCount;

    void add(int chunkX, int chunkZ) {
        long regionKey = RegionChunkGrid.packRegion(
                Math.floorDiv(chunkX, RegionChunkGrid.CHUNKS_PER_SIDE),
                Math.floorDiv(chunkZ, RegionChunkGrid.CHUNKS_PER_SIDE)
        );
        byte[] mask = masks.computeIfAbsent(regionKey, ignored -> new byte[BoundaryMaskShard.MASK_BYTES]);
        if (BoundaryMaskShard.add(mask, RegionChunkGrid.chunkIndex(chunkX, chunkZ))) {
            chunkCount = Math.addExact(chunkCount, 1);
        }
    }

    PublishedBoundaryCatalog publish(BoundaryStorage storage, long activationId) throws IOException {
        if (masks.size() > BoundaryMaskCatalog.MAX_REGION_COUNT) {
            throw new IOException("Generation boundary exceeds the maximum region count");
        }
        long[] regionKeys = masks.keySet().toLongArray();
        LongArrays.quickSort(regionKeys, RegionChunkGrid::compareRegionKeys);
        Long2ObjectOpenHashMap<String> shardHashes = new Long2ObjectOpenHashMap<>(regionKeys.length);
        for (long regionKey : regionKeys) {
            shardHashes.put(regionKey, BoundaryMaskShard.publish(storage, masks.get(regionKey)));
        }
        return new BoundaryMaskCatalog.Contents(activationId, chunkCount, regionKeys, shardHashes).publication();
    }
}
