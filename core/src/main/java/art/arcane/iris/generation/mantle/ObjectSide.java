package art.arcane.iris.generation.mantle;

import art.arcane.iris.generation.land.LandPlan;
import art.arcane.iris.generation.land.LandRuntime;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * The columns of a chunk that take their objects from the same region and biome. A chunk has one side, or one for each
 * owner where land begins.
 *
 * @param plan  null when the side is the whole chunk
 * @param turn  counts the sides of a chunk from 0
 * @param x     the column whose region and biome count
 */
record ObjectSide(@Nullable LandPlan plan, int owner, int turn, int x, int z) {
    private static final int CELL = 4;
    private static final int CELLS = 4;
    private static final int MIDDLE = 8;

    /** The side at the middle of the chunk comes first. */
    static List<ObjectSide> of(@Nullable LandRuntime land, int chunkX, int chunkZ) {
        LandPlan plan = land == null ? null : land.plan();
        LandPlan.Reach reach = plan == null ? LandPlan.Reach.IRIS : plan.reach(chunkX, chunkZ);
        if (reach != LandPlan.Reach.MIXED && reach != LandPlan.Reach.LAND) {
            return List.of(whole(chunkX, chunkZ));
        }
        int middleX = (chunkX << 4) + MIDDLE;
        int middleZ = (chunkZ << 4) + MIDDLE;
        List<ObjectSide> sides = new ArrayList<>(2);
        sides.add(new ObjectSide(plan, plan.owner(middleX, middleZ), 0, middleX, middleZ));
        for (boolean inner : new boolean[]{true, false}) {
            for (int cell = 0; cell < CELLS * CELLS; cell++) {
                int cellX = cell / CELLS;
                int cellZ = cell % CELLS;
                if ((isInner(cellX) && isInner(cellZ)) != inner) {
                    continue;
                }
                int x = (chunkX << 4) + cellX * CELL + CELL / 2;
                int z = (chunkZ << 4) + cellZ * CELL + CELL / 2;
                int owner = plan.owner(x, z);
                if (sides.stream().noneMatch(side -> side.owner == owner)) {
                    sides.add(new ObjectSide(plan, owner, sides.size(), x, z));
                }
            }
        }
        return sides;
    }

    static ObjectSide whole(int chunkX, int chunkZ) {
        return new ObjectSide(null, LandPlan.IRIS, 0, (chunkX << 4) + MIDDLE, (chunkZ << 4) + MIDDLE);
    }

    boolean isLand() {
        return owner != LandPlan.IRIS;
    }

    boolean holds(int blockX, int blockZ) {
        return plan == null || plan.owner(blockX, blockZ) == owner;
    }

    private static boolean isInner(int cell) {
        return cell > 0 && cell < CELLS - 1;
    }
}
