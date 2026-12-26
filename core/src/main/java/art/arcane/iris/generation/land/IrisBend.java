package art.arcane.iris.generation.land;

import art.arcane.iris.generation.datapack.terrain.ColumnMove;
import art.arcane.iris.generation.memory.MemoryBudget;
import art.arcane.iris.world.history.GenerationBlend;

/** Leads the ground of Iris to the final ground of the land that it touches. */
final class IrisBend implements AutoCloseable {
    private static final int TILE = LandRegions.TILE;
    private static final int WIDTH = 16;
    private static final int COLUMNS = WIDTH * WIDTH;
    private static final int NEAR = 8;
    /** The columns of Iris this close to a lake hold its water. */
    private static final int RIM = 3;
    /** The highest step that Iris makes to dry land beside it. */
    private static final int STEP = 2;
    private static final int[] SIDES_X = {-1, 1, 0, 0};
    private static final int[] SIDES_Z = {0, 0, -1, 1};
    private static final Bend NONE = new Bend(null, null, null);

    private final LandPlan plan;
    private final LandDistances distances;
    private final LandShifts shifts;
    private final LandGrounds grounds;
    private final LandCache<BorderPoints> edges;
    private final LandCache<BorderPoints> lakes;
    private final LandCache<Bend> bends;

    IrisBend(LandPlan plan, LandDistances distances, LandShifts shifts, LandGrounds grounds, MemoryBudget budget) {
        this.plan = plan;
        this.distances = distances;
        this.shifts = shifts;
        this.grounds = grounds;
        edges = new LandCache<>("Land edges", budget, BorderPoints::bytes, (tileX, tileZ) -> points(tileX, tileZ, 1, this::edge));
        lakes = new LandCache<>("Land lakes", budget, BorderPoints::bytes, (tileX, tileZ) -> points(tileX, tileZ, RIM, this::lake));
        bends = new LandCache<>("Land slopes", budget, Bend::bytes, this::bend);
    }

    /** The bent ground of a column of Iris in world Y. */
    double height(int blockX, int blockZ, double natural) {
        Bend bend = bends.get(blockX >> 4, blockZ >> 4);
        if (bend.moves == null) {
            return natural;
        }
        int column = (blockX & WIDTH - 1) * WIDTH + (blockZ & WIDTH - 1);
        double height = Math.max(Math.min(natural + bend.moves[column], bend.caps[column]), bend.rims[column]);
        return height == natural ? natural : Math.min(height, grounds.top() - 1D);
    }

    boolean isMade(int chunkX, int chunkZ) {
        return bends.has(chunkX, chunkZ);
    }

    private BorderPoints points(int tileX, int tileZ, int reach, Found found) {
        if (distances.isAlone(tileX, tileZ)) {
            return BorderPoints.NONE;
        }
        BorderPoints points = new BorderPoints();
        for (int blockX = tileX * TILE; blockX < tileX * TILE + TILE; blockX++) {
            for (int blockZ = tileZ * TILE; blockZ < tileZ * TILE + TILE; blockZ++) {
                int land = distances.squareAt(blockX, blockZ) <= reach * reach ? plan.owner(blockX, blockZ) : LandPlan.IRIS;
                if (land != LandPlan.IRIS) {
                    found.at(points, land, blockX, blockZ);
                }
            }
        }
        return points.size() == 0 ? BorderPoints.NONE : points;
    }

    private void edge(BorderPoints points, int land, int blockX, int blockZ) {
        LandHeights heights = grounds.heights(land, blockX, blockZ);
        if (heights.floor(blockX, blockZ) == grounds.bottom(land) || !touchesIris(blockX, blockZ)) {
            return;
        }
        int ground = ground(land, blockX, blockZ);
        int fluid = heights.surface(blockX, blockZ) - 1 + grounds.offset(land);
        // The shore of a lake above the sea lies at its water and not at its bed.
        int shore = heights.isWet(blockX, blockZ) && fluid > grounds.sea() ? Math.max(ground, fluid) : ground;
        points.add(blockX, blockZ, land, grounds.setting(blockX, blockZ).getBorder(), shore - grounds.irisHeight().applyAsDouble(blockX, blockZ));
    }

    /** The final ground of a land column. */
    private int ground(int land, int blockX, int blockZ) {
        int floor = grounds.heights(land, blockX, blockZ).floor(blockX, blockZ);
        int ground = new ColumnMove(grounds.bottom(land), floor, shifts.at(blockX, blockZ)).ground() - 1 + grounds.offset(land);
        return Math.min(ground, grounds.top() - 1);
    }

    private boolean touchesIris(int blockX, int blockZ) {
        boolean touches = false;
        for (int side = 0; side < SIDES_X.length; side++) {
            touches |= plan.owner(blockX + SIDES_X[side], blockZ + SIDES_Z[side]) == LandPlan.IRIS;
        }
        return touches;
    }

    private void lake(BorderPoints points, int land, int blockX, int blockZ) {
        LandHeights heights = grounds.heights(land, blockX, blockZ);
        int fluid = heights.surface(blockX, blockZ) - 1 + grounds.offset(land);
        if (heights.isWet(blockX, blockZ) && fluid > grounds.sea()) {
            points.add(blockX, blockZ, land, RIM, fluid);
        }
    }

    private Bend bend(int chunkX, int chunkZ) {
        LandPlan.Reach reach = plan.reach(chunkX, chunkZ);
        if (reach == LandPlan.Reach.IRIS || reach == LandPlan.Reach.LAND) {
            return NONE;
        }
        int minX = chunkX * WIDTH;
        int minZ = chunkZ * WIDTH;
        double[] apart = new double[COLUMNS];
        double furthest = 0D;
        for (int column = 0; column < COLUMNS; column++) {
            int blockX = minX + column / WIDTH;
            int blockZ = minZ + column % WIDTH;
            int square = distances.squareAt(blockX, blockZ);
            if (square != Integer.MAX_VALUE && plan.owner(blockX, blockZ) == LandPlan.IRIS) {
                apart[column] = Math.sqrt(square);
                furthest = Math.max(furthest, apart[column]);
            }
        }
        BorderPoints edges = around(this.edges, minX, minZ, (int) Math.ceil(furthest) + NEAR);
        BorderPoints lakes = around(this.lakes, minX, minZ, RIM);
        if (edges.size() == 0 && lakes.size() == 0) {
            return NONE;
        }
        Bend bend = new Bend(new float[COLUMNS], new short[COLUMNS], new short[COLUMNS]);
        for (int column = 0; column < COLUMNS; column++) {
            int blockX = minX + column / WIDTH;
            int blockZ = minZ + column % WIDTH;
            int rim = Short.MIN_VALUE;
            int cap = Short.MAX_VALUE;
            if (apart[column] > 0D) {
                bend.moves[column] = (float) move(edges, blockX, blockZ, apart[column]);
            }
            if (apart[column] == 1D) {
                for (int side = 0; side < SIDES_X.length; side++) {
                    int otherX = blockX + SIDES_X[side];
                    int otherZ = blockZ + SIDES_Z[side];
                    int land = plan.owner(otherX, otherZ);
                    if (land != LandPlan.IRIS && isDry(land, otherX, otherZ)) {
                        int ground = ground(land, otherX, otherZ);
                        rim = Math.max(rim, ground - STEP);
                        cap = Math.min(cap, ground + STEP);
                    }
                }
            }
            // Beside a cliff of the land no height is close to both of its columns, so it ends between them.
            bend.caps[column] = (short) Math.max(rim, cap);
            bend.rims[column] = (short) Math.max(Math.min(rim, cap), apart[column] > 0D ? water(lakes, blockX, blockZ) : Short.MIN_VALUE);
        }
        return bend;
    }

    private boolean isDry(int land, int blockX, int blockZ) {
        LandHeights heights = grounds.heights(land, blockX, blockZ);
        return heights.floor(blockX, blockZ) != grounds.bottom(land) && !heights.isWet(blockX, blockZ);
    }

    /** The highest water of the lakes close to a column. */
    private static int water(BorderPoints lakes, int blockX, int blockZ) {
        int highest = Short.MIN_VALUE;
        for (int lake = 0; lake < lakes.size(); lake++) {
            int apartX = lakes.x(lake) - blockX;
            int apartZ = lakes.z(lake) - blockZ;
            if (apartX * apartX + apartZ * apartZ <= RIM * RIM) {
                highest = Math.max(highest, (int) lakes.pull(lake));
            }
        }
        return highest;
    }

    private static BorderPoints around(LandCache<BorderPoints> tiles, int minX, int minZ, int radius) {
        return LandDifferences.between(tiles, minX - radius, minZ - radius, minX + WIDTH - 1 + radius, minZ + WIDTH - 1 + radius);
    }

    /** Weighs the points as {@code TransitionDisplacementField} does beside old chunks. */
    private static double move(BorderPoints edges, int blockX, int blockZ, double distance) {
        double moves = 0D;
        double weights = 0D;
        int border = 0;
        double left = 0D;
        for (int edge = 0; edge < edges.size(); edge++) {
            double apartX = edges.x(edge) - blockX;
            double apartZ = edges.z(edge) - blockZ;
            double square = apartX * apartX + apartZ * apartZ;
            double support = Math.min(edges.border(edge), distance + NEAR);
            if (square >= support * support) {
                continue;
            }
            if (edges.border(edge) != border) {
                border = edges.border(edge);
                left = 1D - GenerationBlend.newEpochWeight(distance - 1D, border - 1);
            }
            double part = Math.sqrt(square) / support;
            double near = (1D - part) * (1D - part);
            double weight = near * near * (1D + 4D * part) / Math.max(1D, square * square);
            weights += weight;
            moves += weight * edges.pull(edge) * left;
        }
        return weights == 0D ? 0D : moves / weights;
    }

    @Override
    public void close() {
        edges.close();
        lakes.close();
        bends.close();
    }

    /**
     * @param moves how far each column of Iris moves up by X, then Z, or null where none does
     * @param rims  the lowest ground that each column may have
     * @param caps  the highest ground that each column may have
     */
    private record Bend(float[] moves, short[] rims, short[] caps) {
        private int bytes() {
            return moves == null ? 0 : 8 * COLUMNS;
        }
    }

    @FunctionalInterface
    private interface Found {
        void at(BorderPoints points, int land, int blockX, int blockZ);
    }
}
