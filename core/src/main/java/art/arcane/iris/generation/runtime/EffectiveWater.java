package art.arcane.iris.generation.runtime;

import art.arcane.iris.generation.hydrology.raster.ChunkWaterRaster;
import art.arcane.iris.generation.hydrology.raster.WaterRole;
import art.arcane.iris.generation.memory.CacheMeter;
import art.arcane.iris.generation.memory.MemoryBudget;

import java.util.concurrent.atomic.AtomicReferenceArray;

final class EffectiveWater {
    static final int DRY = Integer.MIN_VALUE;
    static final long NATURAL = Long.MIN_VALUE;

    private EffectiveWater() {
    }

    static long column(int ground, int head) {
        return ((long) ground << 32) | (head & 0xFFFFFFFFL);
    }

    static int ground(long column) {
        return (int) (column >> 32);
    }

    static int head(long column) {
        return (int) column;
    }

    static long settle(long column, long east, long west, long south, long north) {
        int ground = ground(column);
        int head = head(column);
        int highest = Math.max(Math.max(head(east), head(west)), Math.max(head(south), head(north)));
        if (head == DRY) {
            return highest == DRY ? column : column(Math.max(ground, highest + 1), DRY);
        }
        return column;
    }

    /** Columns outside the grid are read only where a dry column inside it touches them. */
    static void settleGrid(int originX, int originZ, int width, int depth, Columns columns, long[] settled) {
        long[] pre = new long[width * depth];
        for (int index = 0; index < pre.length; index++) {
            pre[index] = columns.pre(originX + index % width, originZ + index / width);
        }
        for (int z = 0; z < depth; z++) {
            for (int x = 0; x < width; x++) {
                int index = z * width + x;
                long column = pre[index];
                int blockX = originX + x;
                int blockZ = originZ + z;
                settled[index] = head(column) != DRY || !columns.rasterWet(blockX, blockZ) ? column : settle(column,
                        x + 1 < width ? pre[index + 1] : columns.pre(blockX + 1, blockZ),
                        x > 0 ? pre[index - 1] : columns.pre(blockX - 1, blockZ),
                        z + 1 < depth ? pre[index + width] : columns.pre(blockX, blockZ + 1),
                        z > 0 ? pre[index - width] : columns.pre(blockX, blockZ - 1));
            }
        }
    }

    interface Columns {
        long pre(int x, int z);

        boolean rasterWet(int x, int z);
    }

    static final class Chunk {
        static final Chunk EMPTY = new Chunk(null, null, null, null, null);

        private final long[] columns;
        private final WaterRole[] roles;
        private final boolean[] owned;
        private final ChunkWaterRaster raster;
        private final String[] seams;

        Chunk(long[] columns, WaterRole[] roles, boolean[] owned, ChunkWaterRaster raster, String[] seams) {
            this.columns = columns;
            this.roles = roles;
            this.owned = owned;
            this.raster = raster;
            this.seams = seams;
        }

        long column(int lx, int lz) {
            return columns == null ? NATURAL : columns[lz << 4 | lx];
        }

        WaterRole role(int lx, int lz) {
            return roles == null ? WaterRole.NONE : roles[lz << 4 | lx];
        }

        boolean owned(int lx, int lz) {
            return owned != null && owned[lz << 4 | lx];
        }

        ChunkWaterRaster raster() {
            return raster;
        }

        String fluid(int lx, int lz) {
            String seam = seams == null ? null : seams[lz << 4 | lx];
            return seam != null ? seam : raster.fluid(lx, lz);
        }
    }

    /** Resolved columns the workers share, one slot per chunk position of a region. Another raster is a miss. */
    static final class Settled implements MemoryBudget.Participant {
        private static final int SLOTS = 32 * 32;
        // 256 resolved columns and the raster they came from, which an entry keeps alive.
        private static final long ENTRY_BYTES = 8L << 10;

        private record Entry(int x, int z, Chunk chunk) {}

        private final AtomicReferenceArray<Entry> recent = new AtomicReferenceArray<>(SLOTS);
        private final CacheMeter meter = new CacheMeter();
        private volatile int usable = SLOTS;

        Chunk get(int x, int z, ChunkWaterRaster raster) {
            Entry entry = recent.getAcquire(index(x, z));
            if (entry == null || entry.x != x || entry.z != z || entry.chunk.raster != raster) {
                return null;
            }
            meter.hit();
            return entry.chunk;
        }

        void put(int x, int z, Chunk chunk, long buildNanos) {
            if (chunk.raster == null || chunk.raster.provisional()) {
                return;
            }
            meter.miss(buildNanos);
            int index = index(x, z);
            if (index < usable) {
                recent.setRelease(index, new Entry(x, z, chunk));
            }
        }

        @Override
        public String name() {
            return "settled water";
        }

        @Override
        public CacheMeter meter() {
            return meter;
        }

        @Override
        public long weightBytes() {
            int held = 0;
            for (int slot = 0; slot < SLOTS; slot++) {
                if (recent.get(slot) != null) {
                    held++;
                }
            }
            return held * ENTRY_BYTES;
        }

        @Override
        public void limit(long bytes) {
            int slots = (int) Math.clamp(bytes / ENTRY_BYTES, 0L, (long) SLOTS);
            usable = slots;
            for (int slot = slots; slot < SLOTS; slot++) {
                recent.set(slot, null);
            }
        }

        private static int index(int x, int z) {
            return (z & 31) << 5 | (x & 31);
        }
    }

    static final class Chunks {
        private static final int SLOTS = 16;

        private final long[] keys = new long[SLOTS];
        private final Chunk[] chunks = new Chunk[SLOTS];
        private final boolean outlined;

        /** @param outlined whether the thread sees an outline of the water, which nobody else may be told */
        Chunks(boolean outlined) {
            this.outlined = outlined;
        }

        boolean outlined() {
            return outlined;
        }

        Chunk get(int chunkX, int chunkZ) {
            int slot = slot(chunkX, chunkZ);
            return chunks[slot] != null && keys[slot] == key(chunkX, chunkZ) ? chunks[slot] : null;
        }

        void put(int chunkX, int chunkZ, Chunk chunk) {
            int slot = slot(chunkX, chunkZ);
            keys[slot] = key(chunkX, chunkZ);
            chunks[slot] = chunk;
        }

        private static int slot(int chunkX, int chunkZ) {
            return ((chunkZ & 3) << 2) | (chunkX & 3);
        }

        private static long key(int chunkX, int chunkZ) {
            return ((long) chunkX << 32) | (chunkZ & 0xFFFFFFFFL);
        }
    }
}
