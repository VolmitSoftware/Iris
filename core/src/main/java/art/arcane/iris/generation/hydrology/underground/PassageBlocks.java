package art.arcane.iris.generation.hydrology.underground;

import art.arcane.iris.generation.hydrology.grid.CavePassages;

import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;

/** The blocks that the cave passages of the pack open in a window, carved where and as high as somebody asks. */
final class PassageBlocks {
    private static final int SHIFT = 4;
    private static final int MASK = (1 << SHIFT) - 1;
    private static final int COLUMNS = 1 << 2 * SHIFT;
    private static final int WORDS = 1 << 3 * SHIFT - 6;

    private final CavePassages passages;
    private final RockCover cover;
    private final int sections;
    private final Map<Long, Chunk> chunks = new HashMap<>();
    private Chunk recent;

    PassageBlocks(CavePassages passages, RockCover cover, int worldHeight) {
        this.passages = passages;
        this.cover = cover;
        this.sections = (worldHeight >> SHIFT) + 1;
    }

    boolean open(int x, int y, int z) {
        return y >= 0 && y >> SHIFT < sections && chunk(x >> SHIFT, z >> SHIFT).open(x & MASK, y, z & MASK);
    }

    /** Whether the passages open anything in a chunk between two heights, both included. */
    boolean any(int chunkX, int chunkZ, int lowest, int highest) {
        int first = Math.max(0, lowest >> SHIFT);
        int last = Math.min(sections - 1, highest >> SHIFT);
        return first <= last && chunk(chunkX, chunkZ).any(first, last);
    }

    private Chunk chunk(int chunkX, int chunkZ) {
        Chunk chunk = recent;
        if (chunk == null || chunk.x != chunkX || chunk.z != chunkZ) {
            chunk = chunks.computeIfAbsent((long) chunkX << 32 | chunkZ & 0xFFFFFFFFL, key -> new Chunk(chunkX, chunkZ));
            recent = chunk;
        }
        return chunk;
    }

    private final class Chunk {
        private final int x;
        private final int z;
        /** The open blocks of each section of 16 layers, null until somebody asks. */
        private final long[][] open = new long[sections][];
        private int[] surface;

        private Chunk(int x, int z) {
            this.x = x;
            this.z = z;
        }

        private boolean open(int localX, int y, int localZ) {
            int section = y >> SHIFT;
            if (open[section] == null) {
                carve(section, section);
            }
            int block = block(localX, y, localZ);
            return (open[section][block >> 6] >>> block & 1L) != 0L;
        }

        private boolean any(int first, int last) {
            for (int section = first; section <= last; section++) {
                if (open[section] == null) {
                    int end = section;
                    while (end < last && open[end + 1] == null) {
                        end++;
                    }
                    carve(section, end);
                }
            }
            for (int section = first; section <= last; section++) {
                for (long blocks : open[section]) {
                    if (blocks != 0L) {
                        return true;
                    }
                }
            }
            return false;
        }

        private void carve(int first, int last) {
            for (int section = first; section <= last; section++) {
                open[section] = new long[WORDS];
            }
            if (surface == null) {
                float ground = cover.ground((x << SHIFT) + 8, (z << SHIFT) + 8, 8f);
                surface = new int[ground == Float.NEGATIVE_INFINITY ? 0 : COLUMNS];
                Arrays.fill(surface, (int) Math.floor(ground));
            }
            if (surface.length > 0) {
                passages.open(x, z, surface, first << SHIFT, (last << SHIFT) + MASK, (localX, y, localZ) -> {
                    int block = block(localX, y, localZ);
                    open[y >> SHIFT][block >> 6] |= 1L << block;
                });
            }
        }

        private static int block(int localX, int y, int localZ) {
            return ((y & MASK) << SHIFT | localZ) << SHIFT | localX;
        }
    }
}
