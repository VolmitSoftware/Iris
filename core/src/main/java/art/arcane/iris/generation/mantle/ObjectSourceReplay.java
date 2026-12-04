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

package art.arcane.iris.generation.mantle;

/**
 * Which source chunks a destination chunk replays. Object placement anchors at a source chunk and may spill into
 * neighbours within the placement radius, so each destination replays every source in that square, and a source
 * with collision rules first replays the predecessors whose placements it could collide with.
 */
final class ObjectSourceReplay {
    private static final int CHUNK_WIDTH = 16;

    private ObjectSourceReplay() {
    }

    @FunctionalInterface
    interface SourceChunkConsumer {
        void accept(int chunkX, int chunkZ);
    }

    static int sourceChunkRadius(int radius) {
        return radius > 0 ? Math.ceilDiv(radius, CHUNK_WIDTH) : 0;
    }

    /**
     * Every replayed source chunk plus one chunk of placement footprint. Larger footprints read past it and
     * get their terrain generated on first access.
     */
    static int calculateEagerInputRadius(int radius, boolean sourceAnchoredCollisions) {
        int normalizedRadius = Math.max(0, radius);
        long sourceLegs = sourceAnchoredCollisions ? 2L : 1L;
        long inputRadius = ((long) sourceChunkRadius(normalizedRadius) * CHUNK_WIDTH * sourceLegs) + Math.min(normalizedRadius, CHUNK_WIDTH) + 1L;
        return inputRadius >= Integer.MAX_VALUE ? Integer.MAX_VALUE : (int) inputRadius;
    }

    static int calculateInputRadius(int radius, int inputReach, boolean sourceAnchoredCollisions) {
        int normalizedRadius = Math.max(0, radius);
        long sourceChunkRadius = sourceChunkRadius(normalizedRadius);
        long sourceLegs = sourceAnchoredCollisions ? 2L : 1L;
        long inputRadius = (sourceChunkRadius * CHUNK_WIDTH * sourceLegs) + Math.max(normalizedRadius, inputReach) + 1L;
        return inputRadius >= Integer.MAX_VALUE ? Integer.MAX_VALUE : (int) inputRadius;
    }

    static void replaySourceChunks(
            int destinationChunkX,
            int destinationChunkZ,
            int radius,
            SourceChunkConsumer consumer
    ) {
        int chunkRadius = sourceChunkRadius(radius);
        for (int offsetX = -chunkRadius; offsetX <= chunkRadius; offsetX++) {
            int sourceChunkX = destinationChunkX + offsetX;
            for (int offsetZ = -chunkRadius; offsetZ <= chunkRadius; offsetZ++) {
                consumer.accept(sourceChunkX, destinationChunkZ + offsetZ);
            }
        }
    }

    static void replaySourcePredecessors(
            int sourceChunkX,
            int sourceChunkZ,
            int radius,
            SourceChunkConsumer consumer
    ) {
        int chunkRadius = sourceChunkRadius(radius);
        for (int offsetX = -chunkRadius; offsetX <= 0; offsetX++) {
            int predecessorX = sourceChunkX + offsetX;
            int maximumOffsetZ = offsetX < 0 ? chunkRadius : -1;
            for (int offsetZ = -chunkRadius; offsetZ <= maximumOffsetZ; offsetZ++) {
                consumer.accept(predecessorX, sourceChunkZ + offsetZ);
            }
        }
    }
}
