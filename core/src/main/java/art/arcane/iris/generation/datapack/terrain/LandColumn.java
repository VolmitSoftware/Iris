package art.arcane.iris.generation.datapack.terrain;

import art.arcane.iris.generation.datapack.material.BlockStates;

import java.util.Arrays;

/**
 * One column of the bare land: rock, air and fluids, without what surface rules and carvers do to it. Structures of the
 * game look at the same column before their chunk exists.
 */
public final class LandColumn {
    /** Rock. Surface rules alone know which block it becomes. */
    public static final int ROCK = Substance.SOLID;

    private final int minY;
    private int[] blocks = new int[0];
    private int height;
    private int surface;
    private int floor;

    LandColumn(int minY) {
        this.minY = minY;
    }

    /** @param blocks the column from the lowest block up, as {@link #block} gives them */
    public LandColumn(int minY, int[] blocks) {
        this.minY = minY;
        this.blocks = blocks.clone();
        measure(blocks.length);
    }

    void read(Substance rock, int height) {
        if (blocks.length < height) {
            blocks = new int[height];
        }
        for (int y = 0; y < height; y++) {
            blocks[y] = rock.block(y);
        }
        measure(height);
    }

    /** One that later calls of the generator leave alone. */
    public LandColumn copy() {
        return new LandColumn(minY, Arrays.copyOf(blocks, height));
    }

    private void measure(int height) {
        this.height = height;
        surface = minY;
        floor = minY;
        for (int y = 0; y < height; y++) {
            int block = blocks[y];
            if (block != BlockStates.AIR) {
                surface = minY + y + 1;
            }
            if (block == ROCK) {
                floor = surface;
            }
        }
    }

    /** The first height that is free above the highest block, which can be water. */
    public int surface() {
        return surface;
    }

    /** The first height that is free above the highest rock. */
    public int floor() {
        return floor;
    }

    /** {@link #ROCK}, or air or a fluid as a number of {@link LandDimension#states}. */
    public int block(int landY) {
        return landY < minY || landY >= minY + height ? BlockStates.AIR : blocks[landY - minY];
    }
}
