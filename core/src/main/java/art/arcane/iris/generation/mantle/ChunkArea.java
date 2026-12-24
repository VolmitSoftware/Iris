package art.arcane.iris.generation.mantle;

import art.arcane.iris.structure.layout.LayoutBounds;

/** A rectangle of chunks, both corners included. */
public record ChunkArea(int minX, int minZ, int maxX, int maxZ) {
    public static ChunkArea around(int chunkX, int chunkZ, int chunks) {
        return new ChunkArea(chunkX - chunks, chunkZ - chunks, chunkX + chunks, chunkZ + chunks);
    }

    public static ChunkArea of(LayoutBounds blocks) {
        return new ChunkArea(blocks.minX() >> 4, blocks.minZ() >> 4, blocks.maxX() >> 4, blocks.maxZ() >> 4);
    }

    public ChunkArea grown(int chunks) {
        return new ChunkArea(minX - chunks, minZ - chunks, maxX + chunks, maxZ + chunks);
    }

    public ChunkArea union(ChunkArea other) {
        return new ChunkArea(Math.min(minX, other.minX), Math.min(minZ, other.minZ), Math.max(maxX, other.maxX), Math.max(maxZ, other.maxZ));
    }

    public boolean contains(int chunkX, int chunkZ) {
        return chunkX >= minX && chunkX <= maxX && chunkZ >= minZ && chunkZ <= maxZ;
    }

    public boolean contains(ChunkArea other) {
        return contains(other.minX, other.minZ) && contains(other.maxX, other.maxZ);
    }

    public boolean overlaps(ChunkArea other) {
        return minX <= other.maxX && maxX >= other.minX && minZ <= other.maxZ && maxZ >= other.minZ;
    }

    /** How many chunks around the given one it takes to cover the area. */
    public int radiusFrom(int chunkX, int chunkZ) {
        return Math.max(Math.max(chunkX - minX, maxX - chunkX), Math.max(chunkZ - minZ, maxZ - chunkZ));
    }
}
