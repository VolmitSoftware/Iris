package art.arcane.iris.generation.datapack.terrain;

import art.arcane.iris.generation.datapack.biome.BiomeCells;
import art.arcane.iris.generation.datapack.density.DensityEvaluator;

/** The biome of each block of a chunk, as Minecraft 26.4 and newer stores it. */
public final class LandBlockBiomes {
    private static final int WIDTH = 16;

    private final BiomeCells cells;
    private int minX;
    private int minZ;

    public LandBlockBiomes(LandDimension dimension) {
        cells = new BiomeCells(dimension.source, dimension.functions.climate(), new DensityEvaluator(dimension.program, true), dimension.seed,
                dimension.minY, dimension.height);
    }

    public void fill(int chunkX, int chunkZ) {
        minX = chunkX * WIDTH;
        minZ = chunkZ * WIDTH;
        cells.fill(chunkX, chunkZ);
    }

    /** All places are from 0 to 15. */
    public int at(int x, int blockY, int z) {
        return cells.block(minX + x, blockY, minZ + z);
    }
}
