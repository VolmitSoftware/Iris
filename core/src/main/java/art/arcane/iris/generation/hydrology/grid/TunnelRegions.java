package art.arcane.iris.generation.hydrology.grid;

import java.lang.ref.WeakReference;
import java.util.Arrays;

/** Recent MCA announcements in traversal order. All access is under the tunnel cache lock. */
final class TunnelRegions {
    static final int BLOCKS = 512;
    private final Region[] order = new Region[8];
    private int size;

    static final class Region {
        final WeakReference<Object> runtime;
        final int x;
        final int z;
        int forecasts;

        Region(Object runtime, int x, int z) {
            this.runtime = new WeakReference<>(runtime);
            this.x = x;
            this.z = z;
        }
    }

    void announce(Object runtime, int chunkX, int chunkZ) {
        if (runtime == null || ((chunkX | chunkZ) & 31) != 0) {
            return;
        }
        int x = chunkX << 4;
        int z = chunkZ << 4;
        // The structure planner may repeat the pregenerator's hint out of order.
        if (at(runtime, x, z) != null) {
            return;
        }
        if (size == order.length) {
            size--;
            System.arraycopy(order, 1, order, 0, size);
        }
        order[size++] = new Region(runtime, x, z);
    }

    Region at(Object runtime, int x, int z) {
        if (runtime != null) {
            for (int i = size - 1; i >= 0; i--) {
                Region region = order[i];
                if (region.x == (x & -BLOCKS) && region.z == (z & -BLOCKS) && region.runtime.get() == runtime) {
                    return region;
                }
            }
        }
        return null;
    }

    /** Only predict across a shared edge or corner. A jump can start a different pregeneration. */
    Region next(Object runtime, Region current) {
        boolean seen = false;
        for (int i = 0; i < size; i++) {
            Region region = order[i];
            if (seen && region.runtime.get() == runtime) {
                return Math.abs((long) region.x - current.x) <= BLOCKS && Math.abs((long) region.z - current.z) <= BLOCKS
                        ? region : null;
            }
            if (region == current) {
                seen = true;
            }
        }
        return null;
    }

    boolean isEmpty() {
        return size == 0;
    }

    void forget(Object runtime) {
        int kept = 0;
        for (int i = 0; i < size; i++) {
            Object owner = order[i].runtime.get();
            if (owner != null && owner != runtime) {
                order[kept++] = order[i];
            }
        }
        Arrays.fill(order, kept, size, null);
        size = kept;
    }

    void clear() {
        Arrays.fill(order, null);
        size = 0;
    }
}
