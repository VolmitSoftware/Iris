package art.arcane.iris.generation.land;

import java.util.List;
import java.util.function.DoubleBinaryOperator;

/**
 * The grounds that meet at a border before any of them bends, in world Y.
 *
 * @param regions    the regions with land and where they show
 * @param irisHeight the ground of Iris as it is without any land
 * @param sea        the highest water block of the Iris sea
 * @param top        the first Y above the world
 */
record LandGrounds(List<Land> lands, LandRegions regions, Heights heights, DoubleBinaryOperator irisHeight, int sea, int top) {
    LandHeights heights(int land, int blockX, int blockZ) {
        return heights.of(land, blockX >> 4, blockZ >> 4);
    }

    int offset(int land) {
        return lands.get(land).offset();
    }

    int bottom(int land) {
        return lands.get(land).source().minY();
    }

    /** What the pack says about the land of a column. */
    IrisRegionLand setting(int blockX, int blockZ) {
        return regions.at(blockX, blockZ).getLand();
    }

    @FunctionalInterface
    interface Heights {
        LandHeights of(int land, int chunkX, int chunkZ);
    }
}
