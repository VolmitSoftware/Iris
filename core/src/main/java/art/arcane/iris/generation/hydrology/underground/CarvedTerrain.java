package art.arcane.iris.generation.hydrology.underground;

public interface CarvedTerrain {
    CaveVoxel voxel(int x, int y, int z);

    int surface(int x, int z);

    /** What the hydrology policies say about this cell, or null where none applies. */
    CavePolicy policy(int x, int y, int z);

    default String caveFluid(int x, int y, int z) {
        CavePolicy policy = policy(x, y, z);
        return policy == null ? null : policy.fluid();
    }

    boolean structureNear(int x, int y, int z);
}
