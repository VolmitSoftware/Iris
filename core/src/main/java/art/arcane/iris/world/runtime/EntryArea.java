package art.arcane.iris.world.runtime;

import art.arcane.iris.generation.mantle.ChunkArea;
import art.arcane.volmlib.util.math.Position2;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** The chunks that are finished around the entry point of a new world before anybody arrives. */
public record EntryArea(int chunkX, int chunkZ, int finishedAround) {
    // A client is only sent a chunk whose neighbours are finished too.
    private static final int SEEN_FINISHED_AROUND = 1;
    // Decoration reads the carved chunks beside it, and light the decorated ones beside it.
    private static final int TERRAIN_AROUND_FINISHED = 2;

    /** For a player, who has to see the ground on arrival. */
    public static EntryArea seenFrom(int blockX, int blockZ) {
        return new EntryArea(blockX >> 4, blockZ >> 4, SEEN_FINISHED_AROUND);
    }

    /** For a world nobody enters yet: its spawn point only needs the ground under it. */
    public static EntryArea under(int blockX, int blockZ) {
        return new EntryArea(blockX >> 4, blockZ >> 4, 0);
    }

    /** Every chunk that has to be finished, the entry chunk first and the others by their distance from it. */
    public List<Position2> finishedChunks() {
        List<Position2> chunks = new ArrayList<>();
        for (int offsetX = -finishedAround; offsetX <= finishedAround; offsetX++) {
            for (int offsetZ = -finishedAround; offsetZ <= finishedAround; offsetZ++) {
                chunks.add(new Position2(chunkX + offsetX, chunkZ + offsetZ));
            }
        }
        chunks.sort(Comparator.comparingInt(this::squaredDistance));
        return chunks;
    }

    /** The chunks whose terrain is generated for the finished ones. */
    public ChunkArea terrain() {
        return ChunkArea.around(chunkX, chunkZ, finishedAround + TERRAIN_AROUND_FINISHED);
    }

    public int terrainChunks() {
        int across = 2 * (finishedAround + TERRAIN_AROUND_FINISHED) + 1;
        return across * across;
    }

    private int squaredDistance(Position2 chunk) {
        int offsetX = chunk.getX() - chunkX;
        int offsetZ = chunk.getZ() - chunkZ;
        return offsetX * offsetX + offsetZ * offsetZ;
    }
}
