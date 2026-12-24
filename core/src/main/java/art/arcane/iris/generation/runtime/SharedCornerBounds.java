package art.arcane.iris.generation.runtime;

import java.util.concurrent.atomic.AtomicReferenceArray;

/**
 * Direct-mapped, lock-free cache of the generator bounds at grid corners, shared by every thread that samples a
 * complex. A corner's bounds depend only on its coordinates, so one thread's biome lookups serve all others and
 * survive from hydrology planning into chunk generation.
 */
final class SharedCornerBounds {
    private final AtomicReferenceArray<Corner> corners;
    private final int mask;

    SharedCornerBounds(int capacity) {
        if (capacity < 2 || Integer.bitCount(capacity) != 1) {
            throw new IllegalArgumentException("capacity must be a power of two of at least 2");
        }
        corners = new AtomicReferenceArray<>(capacity);
        mask = capacity - 1;
    }

    int slot(int x, int z) {
        long mixed = ((long) x << 32) | (z & 0xFFFFFFFFL);
        mixed = (mixed ^ (mixed >>> 30)) * 0xBF58476D1CE4E5B9L;
        mixed = (mixed ^ (mixed >>> 27)) * 0x94D049BB133111EBL;
        return (int) ((mixed ^ (mixed >>> 31)) & mask);
    }

    GeneratorBounds get(int x, int z) {
        Corner corner = corners.getAcquire(slot(x, z));
        return corner != null && corner.x == x && corner.z == z ? corner.bounds : null;
    }

    void put(int x, int z, GeneratorBounds bounds) {
        corners.setRelease(slot(x, z), new Corner(x, z, bounds));
    }

    private record Corner(int x, int z, GeneratorBounds bounds) {
    }
}
