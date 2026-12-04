/*
 * Iris is a World Generator for Minecraft Bukkit Servers
 * Copyright (c) 2022 Arcane Arts (Volmit Software)
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */

package art.arcane.iris.structure.placement;

/**
 * Saturating squared block distances and the lower bounds a locate search uses to stop scanning rings and skip
 * chunks that cannot beat the best start found so far.
 */
final class StructureLocateDistance {
    private static final int CHUNK_SIZE_BLOCKS = 16;
    private static final long LARGEST_SQUARABLE_DISTANCE = 3_037_000_499L;

    private StructureLocateDistance() {
    }

    static long blockDistanceSquared(StructureStart start, int fromBlockX, int fromBlockZ) {
        long dx = (long) start.originX() - fromBlockX;
        long dz = (long) start.originZ() - fromBlockZ;
        return distanceSquaredSaturated(dx, dz);
    }

    /** The squared distance from the block to the nearest block of the chunk. */
    static long chunkBlockDistanceSquaredLowerBound(int chunkX, int chunkZ, int fromBlockX, int fromBlockZ) {
        long minimumX = (long) chunkX << 4;
        long minimumZ = (long) chunkZ << 4;
        long dx = axisDistance(fromBlockX, minimumX, minimumX + CHUNK_SIZE_BLOCKS - 1L);
        long dz = axisDistance(fromBlockZ, minimumZ, minimumZ + CHUNK_SIZE_BLOCKS - 1L);
        return distanceSquaredSaturated(dx, dz);
    }

    /** The squared block distance no chunk at least {@code chunkDelta} chunks away along an axis can beat. */
    static long chunkDeltaBlockDistanceSquaredLowerBound(long chunkDelta) {
        long blockDistance = chunkDelta <= 0L ? 0L : chunkDelta * CHUNK_SIZE_BLOCKS - (CHUNK_SIZE_BLOCKS - 1L);
        return squareSaturated(blockDistance);
    }

    /** The fewest chunks between the center chunk and any chunk of the cell ring at {@code ring}. */
    static long cellRingDistanceLowerBound(int ring, int spacing, int centerChunkX, int centerChunkZ,
                                           int centerCellX, int centerCellZ) {
        if (ring <= 0) {
            return 0L;
        }
        int localX = centerChunkX - (centerCellX * spacing);
        int localZ = centerChunkZ - (centerCellZ * spacing);
        long ringOffset = (long) ring * spacing;
        long positiveX = ringOffset - localX;
        long negativeX = ringOffset + localX - (spacing - 1L);
        long positiveZ = ringOffset - localZ;
        long negativeZ = ringOffset + localZ - (spacing - 1L);
        return Math.min(Math.min(positiveX, negativeX), Math.min(positiveZ, negativeZ));
    }

    /** Chebyshev distance, matching vanilla's square locate radius. */
    static boolean withinRadius(int chunkX, int chunkZ, int centerChunkX, int centerChunkZ, int radius) {
        return Math.abs((long) chunkX - centerChunkX) <= radius
                && Math.abs((long) chunkZ - centerChunkZ) <= radius;
    }

    private static long axisDistance(long point, long minimum, long maximum) {
        if (point < minimum) {
            return minimum - point;
        }
        if (point > maximum) {
            return point - maximum;
        }
        return 0L;
    }

    private static long distanceSquaredSaturated(long dx, long dz) {
        long xSquared = squareSaturated(dx);
        long zSquared = squareSaturated(dz);
        if (Long.MAX_VALUE - xSquared < zSquared) {
            return Long.MAX_VALUE;
        }
        return xSquared + zSquared;
    }

    private static long squareSaturated(long value) {
        long absolute = Math.abs(value);
        if (absolute > LARGEST_SQUARABLE_DISTANCE) {
            return Long.MAX_VALUE;
        }
        return absolute * absolute;
    }
}
