package art.arcane.iris.generation.hydrology.underground;

import java.util.HashSet;
import java.util.Set;
import java.util.function.IntBinaryOperator;

/** A cave between a floor and a ceiling height, with single cells changed by hand. */
final class TestCave implements CarvedTerrain {
    static final int SURFACE = 140;

    private final IntBinaryOperator floor;
    private final IntBinaryOperator ceiling;
    private final Set<Long> air = new HashSet<>();
    private final Set<Long> foreign = new HashSet<>();
    private PolicyMap policies = (x, y, z) -> null;
    boolean structures;

    interface PolicyMap {
        CavePolicy at(int x, int y, int z);
    }

    /** Air from the block above floor(x, z) up to ceiling(x, z). A floor at or above the ceiling is solid rock. */
    TestCave(IntBinaryOperator floor, IntBinaryOperator ceiling) {
        this.floor = floor;
        this.ceiling = ceiling;
    }

    TestCave policy(CavePolicy policy) {
        return policies((x, y, z) -> policy);
    }

    TestCave policies(PolicyMap policies) {
        this.policies = policies;
        return this;
    }

    void open(int x, int y, int z) {
        air.add(CavePos.pack(x, y, z));
    }

    /** Low flat caves over and under this one, wide enough for the chunks next to 0, 0. */
    TestCave between(int... floors) {
        for (int bottom : floors) {
            for (int x = -40; x < 56; x++) {
                for (int z = -40; z < 56; z++) {
                    for (int y = bottom + 1; y <= bottom + 4; y++) {
                        open(x, y, z);
                    }
                }
            }
        }
        return this;
    }

    void foreign(int x, int y, int z) {
        foreign.add(CavePos.pack(x, y, z));
    }

    @Override
    public CaveVoxel voxel(int x, int y, int z) {
        long cell = CavePos.pack(x, y, z);
        if (y <= 0 || y > SURFACE || foreign.contains(cell)) {
            return CaveVoxel.FOREIGN;
        }
        return air.contains(cell) || y > floor.applyAsInt(x, z) && y <= ceiling.applyAsInt(x, z) ? CaveVoxel.AIR : CaveVoxel.SOLID;
    }

    @Override
    public int surface(int x, int z) {
        return SURFACE;
    }

    @Override
    public CavePolicy policy(int x, int y, int z) {
        return policies.at(x, y, z);
    }

    @Override
    public boolean structureNear(int x, int y, int z) {
        return structures;
    }
}
