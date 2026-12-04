package art.arcane.iris.generation.mantle;

import art.arcane.volmlib.util.documentation.ChunkCoordinates;
import art.arcane.volmlib.util.mantle.runtime.Mantle;
import art.arcane.volmlib.util.mantle.runtime.MantleChunk;
import art.arcane.volmlib.util.matter.Matter;

import java.util.concurrent.atomic.AtomicReferenceArray;

/**
 * The square of mantle chunks a writer may touch around its centre, each pinned with one use on first access and
 * released together on close. Every coordinate a writer accepts lives in this window, so a flat array replaces the
 * boxed per-block map lookup on the placement and carve hot paths.
 */
final class MantleChunkWindow {
    private final Mantle<Matter> mantle;
    private final int centerX;
    private final int centerZ;
    private final int radius;
    private final int side;
    private final AtomicReferenceArray<MantleChunk<Matter>> chunks;

    MantleChunkWindow(Mantle<Matter> mantle, int centerX, int centerZ, int radius) {
        this.mantle = mantle;
        this.centerX = centerX;
        this.centerZ = centerZ;
        this.radius = radius;
        this.side = (radius * 2) + 1;
        this.chunks = new AtomicReferenceArray<>(side * side);
    }

    int size() {
        return chunks.length();
    }

    /** The slot of a chunk, or -1 when it lies outside the window. */
    @ChunkCoordinates
    int index(int cx, int cz) {
        int localX = cx - centerX + radius;
        int localZ = cz - centerZ + radius;
        if (localX < 0 || localX >= side || localZ < 0 || localZ >= side) {
            return -1;
        }
        return (localX * side) + localZ;
    }

    /** The chunk in a slot, pinning it from the mantle the first time any thread asks. */
    @ChunkCoordinates
    MantleChunk<Matter> use(int index, int cx, int cz) {
        MantleChunk<Matter> chunk = chunks.get(index);
        while (chunk == null) {
            // Losing this race must release our own use, never the winner's: the winner is already
            // writing through the chunk it published.
            MantleChunk<Matter> acquired = mantle.useChunk(cx, cz);
            if (chunks.compareAndSet(index, null, acquired)) {
                chunk = acquired;
            } else {
                acquired.release();
                chunk = chunks.get(index);
            }
        }
        return chunk;
    }

    /** Pins a chunk that is already loaded, as the prefetch hands them over; a chunk outside the window is ignored. */
    @ChunkCoordinates
    void store(int cx, int cz, MantleChunk<Matter> chunk) {
        int index = index(cx, cz);
        if (index < 0) {
            return;
        }

        if (!chunks.compareAndSet(index, null, chunk.use())) {
            chunk.release();
        }
    }

    void pin(int cx, int cz, MantleChunk<Matter> chunk) {
        chunks.set(index(cx, cz), chunk.use());
    }

    void releaseAll() {
        for (int index = 0; index < chunks.length(); index++) {
            if (chunks.get(index) == null) {
                continue;
            }
            MantleChunk<Matter> chunk = chunks.getAndSet(index, null);
            if (chunk != null) {
                chunk.release();
            }
        }
    }
}
