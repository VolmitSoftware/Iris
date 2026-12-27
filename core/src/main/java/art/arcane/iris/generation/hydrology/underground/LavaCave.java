package art.arcane.iris.generation.hydrology.underground;

import art.arcane.iris.generation.hydrology.cave.HydrologyCaveCell;
import art.arcane.iris.generation.mantle.MantleWriter;

import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;

/** The lava of one place: what every chunk of it puts into its caves, and the room that other water and lava leaves it. */
public final class LavaCave {
    /** A place without a cave that lava could lie in. */
    public static final LavaCave DRY = new LavaCave(0, 0, 0, 0);
    /** Blocks around the lava that nothing else is put in. */
    static final int ROOM = 7;

    private final int minX;
    private final int minZ;
    private final int span;
    private final int surface;
    private final int[] lowest;
    private final int[] highest;
    private final Map<Long, CaveCells> chunks = new HashMap<>();

    /** @param surface square blocks of the lake */
    LavaCave(int minX, int minZ, int span, int surface) {
        this.minX = minX;
        this.minZ = minZ;
        this.span = span;
        this.surface = surface;
        this.lowest = new int[span * span];
        this.highest = new int[span * span];
        Arrays.fill(lowest, Integer.MAX_VALUE);
        Arrays.fill(highest, Integer.MIN_VALUE);
    }

    int surface() {
        return surface;
    }

    void add(int x, int y, int z, HydrologyCaveCell cell) {
        chunks.computeIfAbsent(chunk(x >> 4, z >> 4), key -> new CaveCells()).add(x, y, z, cell);
        int column = (z - minZ) * span + x - minX;
        lowest[column] = Math.min(lowest[column], y - ROOM);
        highest[column] = Math.max(highest[column], y + ROOM);
    }

    /** Spreads the room over the columns around, once all blocks are known. */
    void close() {
        spread(1, span);
        spread(span, 1);
    }

    private void spread(int step, int across) {
        for (int line = 0; line < span; line++) {
            int[] low = new int[span];
            int[] high = new int[span];
            for (int at = 0; at < span; at++) {
                low[at] = lowest[line * across + at * step];
                high[at] = highest[line * across + at * step];
            }
            for (int at = 0; at < span; at++) {
                for (int near = Math.max(0, at - ROOM); near <= Math.min(span - 1, at + ROOM); near++) {
                    lowest[line * across + at * step] = Math.min(lowest[line * across + at * step], low[near]);
                    highest[line * across + at * step] = Math.max(highest[line * across + at * step], high[near]);
                }
            }
        }
    }

    boolean touches(int chunkX, int chunkZ) {
        return chunks.containsKey(chunk(chunkX, chunkZ));
    }

    /** Whether nothing else may be put at the block. */
    public boolean holds(int x, int y, int z) {
        if (x < minX || x >= minX + span || z < minZ || z >= minZ + span) {
            return false;
        }
        int column = (z - minZ) * span + x - minX;
        return y >= lowest[column] && y <= highest[column];
    }

    public void write(int chunkX, int chunkZ, MantleWriter writer) {
        CaveCells cells = chunks.get(chunk(chunkX, chunkZ));
        if (cells != null) {
            cells.flush(writer);
        }
    }

    private static long chunk(int chunkX, int chunkZ) {
        return (long) chunkX << 32 | chunkZ & 0xffffffffL;
    }
}
