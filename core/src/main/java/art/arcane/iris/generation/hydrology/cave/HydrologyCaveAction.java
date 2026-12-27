package art.arcane.iris.generation.hydrology.cave;

/**
 * What hydrology puts in one cave cell. Neighbouring chunks may both claim a cell, so the higher rank keeps it
 * whichever chunk ran first. Fluids and the walls that hold them outrank anything that opens rock.
 */
public enum HydrologyCaveAction {
    WET_SOURCE(14, Fill.FLUID),
    DRY_AIR(14, Fill.AIR),
    SEAL_GUARD(9, Fill.ROCK),
    POOL_SOURCE(13, Fill.FLUID),
    /** Fluid that comes down from the block above. */
    POOL_FALL(12, Fill.FLUID),
    /** Fluid that has left a source sideways and falls from here. */
    POOL_LIP(11, Fill.FLUID),
    SPRING_SOURCE(2, Fill.FLUID),
    /** A pool wall made of the pack's own block. */
    POOL_LINING(10, Fill.BLOCK),
    POOL_CRUST(8, Fill.BLOCK),
    /** Rock cleared above a pool that was cut into the floor. */
    POOL_AIR(7, Fill.AIR),
    /** Shore beyond the pool wall. It holds nothing back, so it yields to every other claim. */
    POOL_RIM(1, Fill.BLOCK),
    CREVASSE_SOURCE(6, Fill.FLUID),
    CREVASSE_LID(5, Fill.BLOCK),
    CREVASSE_AIR(4, Fill.AIR),
    CREVASSE_BLOCK(3, Fill.BLOCK);

    private final int rank;
    private final Fill fill;

    HydrologyCaveAction(int rank, Fill fill) {
        this.rank = rank;
        this.fill = fill;
    }

    int rank() {
        return rank;
    }

    boolean fluid() {
        return fill == Fill.FLUID;
    }

    boolean opens() {
        return fill == Fill.FLUID || fill == Fill.AIR;
    }

    public boolean placesBlock() {
        return fill == Fill.BLOCK;
    }

    private enum Fill {
        FLUID,
        AIR,
        ROCK,
        BLOCK
    }
}
