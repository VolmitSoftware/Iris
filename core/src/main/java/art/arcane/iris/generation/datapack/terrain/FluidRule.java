package art.arcane.iris.generation.datapack.terrain;

import art.arcane.iris.generation.datapack.material.BlockStates;

/** The fluid below the sea level of a dimension, and the lava below everything. A fluid is its level and its block in one number. */
final class FluidRule {
    private static final int LAVA_LEVEL = -54;

    private final int lavaBelow;
    private final long lava;
    private final long sea;

    FluidRule(int seaLevel, int fluid, int lavaBlock) {
        lavaBelow = Math.min(LAVA_LEVEL, seaLevel);
        lava = fluid(LAVA_LEVEL, lavaBlock);
        sea = fluid(seaLevel, fluid);
    }

    static long fluid(int level, int block) {
        return (long) level << 32 | block;
    }

    static int level(long fluid) {
        return (int) (fluid >> 32);
    }

    static int block(long fluid) {
        return (int) fluid;
    }

    static int blockAt(long fluid, int blockY) {
        return blockY < level(fluid) ? block(fluid) : BlockStates.AIR;
    }

    long at(int blockY) {
        return blockY < lavaBelow ? lava : sea;
    }
}
