package art.arcane.iris.world.history;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import art.arcane.iris.generation.locator.ChunkGenerationSemantics;

/** The generation semantics of every recorded chunk in one region; updates return a new shard. */
final class SemanticRegionShard {
    private final int regionX;
    private final int regionZ;
    private final ChunkGenerationSemantics[] records;
    private int recordCount;
    private SemanticRegionSummary summary;

    SemanticRegionShard(int regionX, int regionZ) {
        this.regionX = regionX;
        this.regionZ = regionZ;
        records = new ChunkGenerationSemantics[RegionChunkGrid.CHUNK_COUNT];
    }

    int regionX() {
        return regionX;
    }

    int regionZ() {
        return regionZ;
    }

    int recordCount() {
        return recordCount;
    }

    SemanticRegionSummary summary() {
        if (summary == null) {
            summary = SemanticRegionSummary.of(records());
        }
        return summary;
    }

    /** The summary if one has been computed or decoded already, else null. */
    SemanticRegionSummary cachedSummary() {
        return summary;
    }

    ChunkGenerationSemantics get(int chunkX, int chunkZ) {
        if (!contains(chunkX, chunkZ)) {
            return null;
        }
        return records[RegionChunkGrid.chunkIndex(chunkX, chunkZ)];
    }

    ChunkGenerationSemantics recordAt(int chunkIndex) {
        return records[chunkIndex];
    }

    byte[] encode() throws IOException {
        return SemanticShardCodec.encode(this);
    }

    SemanticRegionShard retainingStoredClaims(WorldChunkInventory stored, Set<Long> activationIds) {
        SemanticRegionShard replacement = new SemanticRegionShard(regionX, regionZ);
        for (int index = 0; index < records.length; index++) {
            ChunkGenerationSemantics record = records[index];
            if (record != null && (!activationIds.contains(record.activationId())
                    || stored.contains(record.chunkX(), record.chunkZ()))) {
                replacement.records[index] = record;
                replacement.recordCount++;
            }
        }
        return replacement;
    }

    SemanticRegionShard withRecord(ChunkGenerationSemantics semantics) {
        if (!contains(semantics.chunkX(), semantics.chunkZ())) {
            throw new IllegalArgumentException("Chunk does not belong to generation semantic shard");
        }
        int index = RegionChunkGrid.chunkIndex(semantics.chunkX(), semantics.chunkZ());
        SemanticRegionShard replacement = new SemanticRegionShard(regionX, regionZ);
        System.arraycopy(records, 0, replacement.records, 0, records.length);
        replacement.recordCount = recordCount;
        if (replacement.records[index] == null) {
            replacement.recordCount++;
        }
        replacement.records[index] = semantics;
        return replacement;
    }

    void addLoaded(int index, ChunkGenerationSemantics semantics) {
        if (records[index] != null) {
            throw new IllegalArgumentException("Duplicate generation semantic chunk record");
        }
        records[index] = semantics;
        recordCount++;
        summary = null;
    }

    List<ChunkGenerationSemantics> records() {
        List<ChunkGenerationSemantics> snapshot = new ArrayList<>(recordCount);
        for (ChunkGenerationSemantics semantics : records) {
            if (semantics != null) {
                snapshot.add(semantics);
            }
        }
        return snapshot;
    }

    private boolean contains(int chunkX, int chunkZ) {
        return (chunkX >> 5) == regionX && (chunkZ >> 5) == regionZ;
    }
}
