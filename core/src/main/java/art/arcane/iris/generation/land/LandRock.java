package art.arcane.iris.generation.land;

import art.arcane.iris.generation.datapack.material.BlockStates;
import art.arcane.iris.generation.datapack.terrain.LandBlocks;

/**
 * The rock of a land column. It goes on down to the bottom of the world and takes the place of the land's own bedrock.
 *
 * @param block  the lowest solid block that is not bedrock, or air where there is none or the land is open to the void
 * @param bottom the lowest Y of the land
 */
public record LandRock(BlockStates states, int block, int bottom) {
    /** @param x the column, 0 to 15 like {@code z} */
    public static LandRock of(LandBlocks land, BlockStates states, int x, int z) {
        int bottom = land.minY();
        int floor = land.floor(x, z);
        int y = states.isAir(land.block(x, bottom, z)) ? floor : bottom;
        while (y < floor && (states.isBedrock(land.block(x, y, z)) || !states.blocksMotion(land.block(x, y, z)))) {
            y++;
        }
        return new LandRock(states, y < floor ? land.block(x, y, z) : BlockStates.AIR, bottom);
    }

    /**
     * What the world has where the land has a block.
     *
     * @param landY the height of the block after its move
     */
    public int shown(int landY, int landBlock) {
        return landY < bottom || block != BlockStates.AIR && states.isBedrock(landBlock) ? block : landBlock;
    }
}
