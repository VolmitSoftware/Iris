package art.arcane.iris.generation.datapack.terrain;

import art.arcane.iris.generation.datapack.material.BlockStates;

import java.util.Arrays;

/** The land of a chunk that never changes, with equal blocks above each other kept as one. */
public final class PackedLand implements LandBlocks {
    private static final int WIDTH = 16;
    private static final int COLUMNS = WIDTH * WIDTH;
    private static final int CELLS = 4;
    private static final int OBJECTS = 256;

    private final int chunkX;
    private final int chunkZ;
    private final int minY;
    private final int height;
    // The runs of column i are those from starts[i] to starts[i + 1], from the lowest up.
    private final int[] starts = new int[COLUMNS + 1];
    private final short[] ends;
    private final char[] blocks;
    private final char[] biomes;
    private final short[] surfaces = new short[COLUMNS];
    private final short[] floors = new short[COLUMNS];
    private final int[] updates;

    /** @param updates the places of fluids that begin to flow, by Y, then Z, then X */
    PackedLand(LandChunk land, int biomeHeight, int[] updates) {
        chunkX = land.x();
        chunkZ = land.z();
        minY = land.minY();
        height = land.height();
        this.updates = updates;
        int[] source = land.blocks();
        char[] runs = new char[4096];
        short[] runEnds = new short[4096];
        int count = 0;
        for (int column = 0; column < COLUMNS; column++) {
            surfaces[column] = (short) land.surface(column / WIDTH, column % WIDTH);
            floors[column] = (short) land.floor(column / WIDTH, column % WIDTH);
            int bottom = column * height;
            for (int y = 0; y < surfaces[column] - minY; ) {
                int block = source[bottom + y];
                do {
                    y++;
                } while (y < surfaces[column] - minY && source[bottom + y] == block);
                if (count == runs.length) {
                    runs = Arrays.copyOf(runs, count * 2);
                    runEnds = Arrays.copyOf(runEnds, count * 2);
                }
                runs[count] = (char) block;
                runEnds[count++] = (short) (minY + y);
            }
            starts[column + 1] = count;
        }
        blocks = Arrays.copyOf(runs, count);
        ends = Arrays.copyOf(runEnds, count);
        biomes = new char[CELLS * CELLS * biomeHeight];
        for (int i = 0; i < biomes.length; i++) {
            biomes[i] = (char) land.biome(i / biomeHeight / CELLS, i % biomeHeight, i / biomeHeight % CELLS);
        }
    }

    @Override
    public int x() {
        return chunkX;
    }

    @Override
    public int z() {
        return chunkZ;
    }

    @Override
    public int minY() {
        return minY;
    }

    @Override
    public int height() {
        return height;
    }

    @Override
    public int block(int x, int landY, int z) {
        int column = x * WIDTH + z;
        if (landY < minY || landY >= surfaces[column]) {
            return BlockStates.AIR;
        }
        int low = starts[column];
        int high = starts[column + 1] - 1;
        while (low < high) {
            int middle = low + high >>> 1;
            if (landY < ends[middle]) {
                high = middle;
            } else {
                low = middle + 1;
            }
        }
        return blocks[low];
    }

    @Override
    public int biome(int cellX, int cellY, int cellZ) {
        return biomes[(cellX * CELLS + cellZ) * (biomes.length / (CELLS * CELLS)) + cellY];
    }

    @Override
    public int surface(int x, int z) {
        return surfaces[x * WIDTH + z];
    }

    @Override
    public int floor(int x, int z) {
        return floors[x * WIDTH + z];
    }

    @Override
    public void updates(UpdateConsumer consumer) {
        for (int update : updates) {
            int column = update / height;
            consumer.at(column / WIDTH, minY + update % height, column % WIDTH);
        }
    }

    /** About how much memory it takes. */
    public long bytes() {
        return OBJECTS + 4L * (starts.length + updates.length) + 2L * (ends.length + blocks.length + biomes.length + 2 * COLUMNS);
    }
}
