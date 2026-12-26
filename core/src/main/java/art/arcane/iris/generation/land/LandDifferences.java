package art.arcane.iris.generation.land;

import art.arcane.iris.generation.memory.MemoryBudget;

/** How far the ground of the land has to move at its border to do its part of the way to the ground of Iris. */
final class LandDifferences implements AutoCloseable {
    private static final int TILE = LandRegions.TILE;
    private static final int CELL = LandRegions.CELL;
    private static final int CELLS = LandRegions.CELLS;
    private static final int AVERAGE = 12;
    static final int[] SIDES_X = {-CELL, CELL, 0, 0};
    static final int[] SIDES_Z = {0, 0, -CELL, CELL};

    private final LandPlan plan;
    private final LandDistances distances;
    private final LandGrounds grounds;
    private final LandCache<BorderPoints> measured;
    private final LandCache<BorderPoints> averaged;

    LandDifferences(LandPlan plan, LandDistances distances, LandGrounds grounds, MemoryBudget budget) {
        this.plan = plan;
        this.distances = distances;
        this.grounds = grounds;
        measured = new LandCache<>("Land differences", budget, BorderPoints::bytes, this::measure);
        averaged = new LandCache<>("Land pulls", budget, BorderPoints::bytes, this::average);
    }

    /** All points between two corners. */
    BorderPoints between(int minX, int minZ, int maxX, int maxZ) {
        return between(averaged, minX, minZ, maxX, maxZ);
    }

    static BorderPoints between(LandCache<BorderPoints> tiles, int minX, int minZ, int maxX, int maxZ) {
        BorderPoints found = new BorderPoints();
        for (int tileX = minX >> 6; tileX <= maxX >> 6; tileX++) {
            for (int tileZ = minZ >> 6; tileZ <= maxZ >> 6; tileZ++) {
                found.add(tiles.get(tileX, tileZ), minX, minZ, maxX, maxZ);
            }
        }
        return found;
    }

    private BorderPoints measure(int tileX, int tileZ) {
        if (distances.isAlone(tileX, tileZ)) {
            return BorderPoints.NONE;
        }
        BorderPoints points = new BorderPoints();
        for (int cell = 0; cell < CELLS * CELLS; cell++) {
            int blockX = tileX * TILE + cell / CELLS * CELL + CELL / 2;
            int blockZ = tileZ * TILE + cell % CELLS * CELL + CELL / 2;
            int land = plan.owner(blockX, blockZ);
            if (land != LandPlan.IRIS && distances.at(blockX, blockZ) <= CELL) {
                measure(points, land, blockX, blockZ);
            }
        }
        return points.size() == 0 ? BorderPoints.NONE : points;
    }

    private void measure(BorderPoints points, int land, int blockX, int blockZ) {
        double ground = ground(land, blockX, blockZ);
        IrisRegionLand setting = grounds.setting(blockX, blockZ);
        for (int side = 0; side < SIDES_X.length && !Double.isNaN(ground); side++) {
            int otherX = blockX + SIDES_X[side];
            int otherZ = blockZ + SIDES_Z[side];
            if (plan.owner(otherX, otherZ) == LandPlan.IRIS) {
                points.add(blockX, blockZ, land, setting.getBorder(),
                        (grounds.irisHeight().applyAsDouble(blockX, blockZ) - ground) * setting.getBend());
            }
        }
    }

    /** Not a number where a column has no ground. */
    private double ground(int land, int blockX, int blockZ) {
        int floor = grounds.heights(land, blockX, blockZ).floor(blockX, blockZ);
        return floor == grounds.bottom(land) ? Double.NaN : Math.min(floor - 1 + grounds.offset(land), grounds.top() - 1);
    }

    private BorderPoints average(int tileX, int tileZ) {
        BorderPoints own = measured.get(tileX, tileZ);
        if (own.size() == 0) {
            return own;
        }
        BorderPoints around = between(measured, tileX * TILE - AVERAGE, tileZ * TILE - AVERAGE,
                tileX * TILE + TILE - 1 + AVERAGE, tileZ * TILE + TILE - 1 + AVERAGE);
        BorderPoints points = new BorderPoints();
        for (int point = 0; point < own.size(); point++) {
            double sum = 0D;
            int count = 0;
            for (int other = 0; other < around.size(); other++) {
                int apartX = around.x(other) - own.x(point);
                int apartZ = around.z(other) - own.z(point);
                if (around.land(other) == own.land(point) && apartX * apartX + apartZ * apartZ <= AVERAGE * AVERAGE) {
                    sum += around.pull(other);
                    count++;
                }
            }
            points.add(own.x(point), own.z(point), own.land(point), own.border(point), sum / count);
        }
        return points;
    }

    @Override
    public void close() {
        measured.close();
        averaged.close();
    }
}
