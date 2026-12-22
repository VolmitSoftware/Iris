package art.arcane.iris.generation.locator;

import art.arcane.iris.generation.subterrain.SubterrainPosition;

public record CaveRange(int x, int y, int z, int radius) {
    public CaveRange {
        if (radius < 0 || radius > 32768) {
            throw new IllegalArgumentException("Search radius must be between 0 and 32768 blocks.");
        }
    }

    int chunkRadius() {
        return (radius + 15) / 16;
    }

    boolean contains(int blockX, int blockZ) {
        double dx = (double) blockX - x;
        double dz = (double) blockZ - z;
        return dx * dx + dz * dz <= (double) radius * radius;
    }

    boolean contains(SubterrainPosition at) {
        return contains(at.x(), at.z());
    }
}
