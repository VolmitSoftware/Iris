package art.arcane.iris.world.pregen;

import art.arcane.iris.world.history.SavedTerrainChunk;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Path;
import java.util.BitSet;
import java.util.LinkedHashMap;
import java.util.Objects;

public final class PregenSavedChunkStatus implements AutoCloseable {
    private static final int MAXIMUM_REGIONS = 256;

    private final StatusReader reader;
    private SavedTerrainChunk.StatusScan scan;
    private boolean closed;
    private final LinkedHashMap<Long, RegionStatus> regions = new LinkedHashMap<>(16, 0.75f, true);

    public PregenSavedChunkStatus(StatusReader reader) {
        this.reader = Objects.requireNonNull(reader);
    }

    public static PregenSavedChunkStatus fromWorld(Path dimensionRoot) {
        Path root = Objects.requireNonNull(dimensionRoot).toAbsolutePath().normalize();
        return new PregenSavedChunkStatus(root);
    }

    private PregenSavedChunkStatus(Path root) {
        reader = (x, z) -> {
            if (scan == null) {
                scan = SavedTerrainChunk.scanStatuses(root);
            }
            return scan.isFull(x, z);
        };
    }

    public synchronized boolean isFull(int chunkX, int chunkZ) {
        if (closed) {
            throw new IllegalStateException("Saved chunk verifier is closed");
        }
        long key = PregenChunkRetention.regionKey(chunkX >> 5, chunkZ >> 5);
        RegionStatus status = regions.get(key);
        if (status == null) {
            status = new RegionStatus(new BitSet(1024), new BitSet(1024));
            regions.put(key, status);
            if (regions.size() > MAXIMUM_REGIONS) {
                regions.remove(regions.keySet().iterator().next());
            }
        }
        int index = ((chunkZ & 31) << 5) | (chunkX & 31);
        if (!status.checked().get(index)) {
            try {
                status.full().set(index, reader.isFull(chunkX, chunkZ));
                status.checked().set(index);
            } catch (IOException failure) {
                throw new UncheckedIOException("Cannot verify saved pregeneration chunk " + chunkX + "," + chunkZ, failure);
            }
        }
        return status.full().get(index);
    }

    synchronized boolean isRegionFull(int x, int z) {
        RegionStatus status = regions.get(PregenChunkRetention.regionKey(x, z));
        if (status != null) {
            if (status.checked().cardinality() != status.full().cardinality()) {
                return false;
            }
            if (status.full().nextClearBit(0) == 1024) {
                return true;
            }
        }
        for (int dx = 0; dx < 32; dx++) {
            for (int dz = 0; dz < 32; dz++) {
                if (Thread.currentThread().isInterrupted() || !isFull((x << 5) + dx, (z << 5) + dz)) {
                    return false;
                }
            }
        }
        return true;
    }

    @Override
    public synchronized void close() {
        if (closed) {
            return;
        }
        closed = true;
        regions.clear();
        if (scan != null) {
            try {
                scan.close();
            } catch (IOException failure) {
                throw new UncheckedIOException(failure);
            } finally {
                scan = null;
            }
        }
    }

    @FunctionalInterface
    public interface StatusReader {
        boolean isFull(int chunkX, int chunkZ) throws IOException;
    }

    private record RegionStatus(BitSet checked, BitSet full) {
    }
}
