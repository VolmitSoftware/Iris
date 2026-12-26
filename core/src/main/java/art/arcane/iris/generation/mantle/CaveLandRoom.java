package art.arcane.iris.generation.mantle;

import art.arcane.iris.generation.land.LandPlan;
import art.arcane.iris.generation.land.LandRuntime;
import art.arcane.volmlib.util.math.PowerOfTwoCoordinates;

/** The rock between Iris' caves and the land of other dimensions. */
final class CaveLandRoom {
    /** Blocks beside the land that no cave opens. */
    static final int ROCK = 6;
    /** Blocks behind the rock over which caves open up to their full size. */
    private static final double RAMP = 10D;

    private CaveLandRoom() {
    }

    /** The share of its caves that each column of a chunk keeps, from 0 to 1 in packLocal16 order. Null where no land is near. */
    static double[] of(LandRuntime land, int chunkX, int chunkZ) {
        LandPlan plan = land == null ? null : land.plan();
        if (plan == null || plan.reach(chunkX, chunkZ) == LandPlan.Reach.IRIS) {
            return null;
        }
        double[] room = new double[256];
        if (plan.reach(chunkX, chunkZ) == LandPlan.Reach.LAND) {
            return room;
        }
        int blockX = chunkX << 4;
        int blockZ = chunkZ << 4;
        for (int x = 0; x < 16; x++) {
            for (int z = 0; z < 16; z++) {
                if (!keepsRock(plan, blockX + x, blockZ + z)) {
                    room[PowerOfTwoCoordinates.packLocal16(x, z)] = Math.min(1D, (plan.distance(blockX + x, blockZ + z) - ROCK) / RAMP);
                }
            }
        }
        return room;
    }

    static boolean keepsRock(LandPlan plan, int x, int z) {
        return plan.owner(x, z) != LandPlan.IRIS || plan.distance(x, z) <= ROCK;
    }
}
