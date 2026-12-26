package art.arcane.iris.generation.land;

import art.arcane.iris.generation.datapack.terrain.ColumnMove;
import art.arcane.iris.generation.datapack.terrain.LandBlocks;

/** The biomes of a land in the world. They lie in cells of 4 x 4 x 4 blocks and move with the ground. */
public final class LandCells {
    private static final int CELL = 4;
    private static final int MIDDLE = 2;

    private LandCells() {
    }

    /** The biome of a block in a land column, as a number of the land's {@code biomes()}. */
    public static int biome(LandRuntime runtime, int blockX, int worldY, int blockZ) {
        Land land = runtime.lands().get(runtime.plan().owner(blockX, blockZ));
        LandBlocks blocks = runtime.chunk(land, blockX >> 4, blockZ >> 4);
        ColumnMove move = runtime.move(middle(blockX), middle(blockZ));
        return biome(blocks, move, land.offset(), blockX >> 2 & 3, worldY, blockZ >> 2 & 3);
    }

    /**
     * The biome of a cell of a finished chunk.
     *
     * @param move  of the column at {@link #middle} of the cell
     * @param cellX the place of the cell in the chunk, from 0 to 3
     */
    public static int biome(LandBlocks blocks, ColumnMove move, int offset, int cellX, int worldY, int cellZ) {
        int landY = move.source(middle(worldY) - offset);
        return blocks.biome(cellX, Math.clamp(landY - blocks.minY() >> 2, 0, (blocks.height() >> 2) - 1), cellZ);
    }

    /** The block that stands for the cell of 4 blocks around another. */
    public static int middle(int block) {
        return Math.floorDiv(block, CELL) * CELL + MIDDLE;
    }
}
