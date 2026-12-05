package art.arcane.iris.world.history;

import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;

import java.util.List;

/**
 * The few nearest terrain signatures to every column of one chunk, within a search width. Ties break by signature
 * coordinate, so the kept set does not depend on the order cells are offered in.
 */
final class NearestSignatureColumns {
    private static final int NEIGHBOURS = 4;
    private static final int COLUMNS = GenerationBoundary.CHUNK_SIZE * GenerationBoundary.CHUNK_SIZE;

    private final BlockBounds chunk;
    private final TerrainBoundarySignature[][] signatures = new TerrainBoundarySignature[COLUMNS][NEIGHBOURS];
    private final double[][] distancesSquared = new double[COLUMNS][NEIGHBOURS];
    private final int[] counts = new int[COLUMNS];
    private final double maximumDistanceSquared;
    private double limitSquared;

    NearestSignatureColumns(BlockBounds chunk, int searchWidth) {
        this.chunk = chunk;
        this.maximumDistanceSquared = (double) searchWidth * searchWidth;
        this.limitSquared = maximumDistanceSquared;
    }

    /** The farthest distance any column would still accept a signature from. */
    double limitSquared() {
        return limitSquared;
    }

    boolean canImprove(BlockBounds bounds) {
        for (int column = 0; column < COLUMNS; column++) {
            if (bounds.distanceSquared(blockX(column), blockZ(column)) <= limitSquared(column)) {
                return true;
            }
        }
        return false;
    }

    void offer(BlockBounds bounds, List<TerrainBoundarySignature> candidates) {
        limitSquared = 0D;
        for (int column = 0; column < COLUMNS; column++) {
            long blockX = blockX(column);
            long blockZ = blockZ(column);
            if (bounds.distanceSquared(blockX, blockZ) <= limitSquared(column)) {
                for (TerrainBoundarySignature candidate : candidates) {
                    long x = candidate.blockX() - blockX;
                    long z = candidate.blockZ() - blockZ;
                    offer(column, candidate, (double) x * x + (double) z * z);
                }
            }
            limitSquared = Math.max(limitSquared, limitSquared(column));
        }
    }

    List<TerrainBoundarySignature> candidates() {
        Long2ObjectOpenHashMap<TerrainBoundarySignature> candidates = new Long2ObjectOpenHashMap<>();
        for (int column = 0; column < COLUMNS; column++) {
            for (int index = 0; index < counts[column]; index++) {
                TerrainBoundarySignature signature = signatures[column][index];
                candidates.put(TerrainCellGrid.pack(signature.blockX(), signature.blockZ()), signature);
            }
        }
        return List.copyOf(candidates.values());
    }

    private double limitSquared(int column) {
        return counts[column] < NEIGHBOURS ? maximumDistanceSquared : distancesSquared[column][NEIGHBOURS - 1];
    }

    private void offer(int column, TerrainBoundarySignature candidate, double distanceSquared) {
        if (distanceSquared > limitSquared(column)) {
            return;
        }
        int count = counts[column];
        int insertion = insertionPoint(column, candidate, distanceSquared);
        if (insertion >= NEIGHBOURS) {
            return;
        }
        int copyLength = Math.min(count, NEIGHBOURS - 1) - insertion;
        if (copyLength > 0) {
            System.arraycopy(signatures[column], insertion, signatures[column], insertion + 1, copyLength);
            System.arraycopy(distancesSquared[column], insertion, distancesSquared[column], insertion + 1, copyLength);
        }
        signatures[column][insertion] = candidate;
        distancesSquared[column][insertion] = distanceSquared;
        counts[column] = Math.min(NEIGHBOURS, count + 1);
    }

    private int insertionPoint(int column, TerrainBoundarySignature candidate, double distanceSquared) {
        int insertion = 0;
        while (insertion < counts[column]) {
            int comparison = Double.compare(distancesSquared[column][insertion], distanceSquared);
            TerrainBoundarySignature existing = signatures[column][insertion];
            if (comparison > 0 || comparison == 0 && TerrainCellGrid.compareCoordinates(
                    TerrainCellGrid.pack(existing.blockX(), existing.blockZ()),
                    TerrainCellGrid.pack(candidate.blockX(), candidate.blockZ())
            ) > 0) {
                break;
            }
            insertion++;
        }
        return insertion;
    }

    private long blockX(int column) {
        return chunk.minimumX() + column / GenerationBoundary.CHUNK_SIZE;
    }

    private long blockZ(int column) {
        return chunk.minimumZ() + column % GenerationBoundary.CHUNK_SIZE;
    }
}
