package art.arcane.iris.generation.land;

import art.arcane.iris.generation.datapack.terrain.LandDimension;
import art.arcane.iris.generation.datapack.terrain.LandGenerator;

/**
 * The ground and the water of a chunk before surface rules and carvers, in land Y. Cheaper than the chunk.
 *
 * @param floors   the first free Y above the ground by X, then Z, or the bottom of the dimension where a column is empty
 * @param surfaces the first free Y above the ground or the fluid on it
 */
record LandHeights(short[] floors, short[] surfaces) {
    static final int BYTES = 4 * 256;
    private static final int WIDTH = 16;

    static LandHeights of(LandDimension source, LandGenerator generator, int chunkX, int chunkZ) {
        int[] surface = new int[WIDTH * WIDTH];
        int[] floor = new int[WIDTH * WIDTH];
        generator.heights(chunkX * WIDTH, chunkZ * WIDTH, 1, WIDTH, surface, floor);
        short[] floors = new short[floor.length];
        short[] surfaces = new short[surface.length];
        // Noise that starts higher than its dimension leaves empty columns at its own bottom.
        int empty = Math.max(source.groundMinY(), source.minY());
        for (int column = 0; column < floors.length; column++) {
            floors[column] = (short) (floor[column] == empty ? source.minY() : floor[column]);
            surfaces[column] = (short) (surface[column] == empty ? source.minY() : surface[column]);
        }
        return new LandHeights(floors, surfaces);
    }

    int floor(int blockX, int blockZ) {
        return floors[column(blockX, blockZ)];
    }

    int surface(int blockX, int blockZ) {
        return surfaces[column(blockX, blockZ)];
    }

    /** Whether a fluid stands on the ground. */
    boolean isWet(int blockX, int blockZ) {
        int column = column(blockX, blockZ);
        return surfaces[column] > floors[column];
    }

    private static int column(int blockX, int blockZ) {
        return (blockX & WIDTH - 1) * WIDTH + (blockZ & WIDTH - 1);
    }
}
