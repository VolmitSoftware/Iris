package art.arcane.iris.generation.datapack.terrain;

import art.arcane.iris.generation.datapack.material.BlockStates;

/** Carries the land of a chunk to the heights that it has in the world. */
public final class LandMover {
    private static final int WIDTH = 16;
    private static final int[] SIDES_X = {-1, 1, 0, 0};
    private static final int[] SIDES_Z = {0, 0, -1, 1};

    private final LandBlocks land;
    private final BlockStates states;
    private final ColumnMove[] moves = new ColumnMove[WIDTH * WIDTH];

    private LandMover(LandBlocks land, BlockStates states, LandBend bend) {
        this.land = land;
        this.states = states;
        for (int column = 0; column < moves.length; column++) {
            moves[column] = move(land, bend, column / WIDTH, column % WIDTH);
        }
    }

    /**
     * Writes every block at its new height. Fluids on the ground keep their height when the ground moves.
     *
     * @param states the blocks of the land's dimension
     * @param bend   null where only the offset moves the land
     * @param offset how far the whole land moves up
     */
    public static void write(LandBlocks land, BlockStates states, LandBend bend, int offset, Target target) {
        LandMover mover = new LandMover(land, states, bend);
        for (int x = 0; x < WIDTH; x++) {
            for (int z = 0; z < WIDTH; z++) {
                mover.write(x, z, offset, target);
            }
        }
        mover.updates(offset, target);
        if (bend != null) {
            mover.spills(bend, offset, target);
        }
    }

    /**
     * How a column of a finished chunk moves.
     *
     * @param bend null where only the offset moves the land
     */
    public static ColumnMove move(LandBlocks land, LandBend bend, int x, int z) {
        return new ColumnMove(land.minY(), land.floor(x, z), bend == null ? 0 : bend.shift(land.x() * WIDTH + x, land.z() * WIDTH + z));
    }

    /** The first height that is free above the highest block of a column after its move, without the offset. */
    public static int surface(LandBlocks land, BlockStates states, ColumnMove move, int x, int z) {
        int surface = land.surface(x, z);
        if (surface == move.floor() || move.shift() == 0) {
            return surface + move.shift();
        }
        int y = Math.max(surface, surface + move.shift());
        while (y > move.ground() && shown(land, states, move, x, y - 1, z) == BlockStates.AIR) {
            y--;
        }
        return y;
    }

    /**
     * The block that {@link #write} puts at a height.
     *
     * @param y the height after the move, without the offset
     */
    public static int shown(LandBlocks land, BlockStates states, ColumnMove move, int x, int y, int z) {
        if (y < move.ground()) {
            return land.block(x, move.source(y), z);
        }
        // Loose snow and the like lies on the ground without being ground, and goes with it.
        int carried = land.block(x, y - move.shift(), z);
        if (move.shift() == 0 || carried != BlockStates.AIR && !states.isWet(carried)) {
            return carried;
        }
        int fluid = land.block(x, Math.max(y, move.floor()), z);
        return states.isWet(fluid) ? fluid : BlockStates.AIR;
    }

    private int shown(int x, int y, int z) {
        return shown(land, states, moves[x * WIDTH + z], x, y, z);
    }

    private void write(int x, int z, int offset, Target target) {
        ColumnMove move = moves[x * WIDTH + z];
        int surface = surface(land, states, move, x, z);
        for (int y = move.bottom(); y < surface; y++) {
            int block = shown(land, states, move, x, y, z);
            if (block != BlockStates.AIR) {
                target.block(x, y + offset, z, block);
            }
        }
    }

    private void updates(int offset, Target target) {
        land.updates((x, landY, z) -> {
            ColumnMove move = moves[x * WIDTH + z];
            int y = landY >= move.floor() ? landY : move.moved(landY);
            if (states.isWet(shown(x, y, z))) {
                target.update(x, y + offset, z);
            }
        });
    }

    /** Where two columns move differently, a cave lake gets a step and has to run down. */
    private void spills(LandBend bend, int offset, Target target) {
        for (int x = 0; x < WIDTH; x++) {
            for (int z = 0; z < WIDTH; z++) {
                ColumnMove move = moves[x * WIDTH + z];
                boolean bent = move.shift() != 0;
                boolean atOpenEdge = false;
                for (int side = 0; side < SIDES_X.length; side++) {
                    int nextX = x + SIDES_X[side];
                    int nextZ = z + SIDES_Z[side];
                    boolean inside = isInside(nextX, nextZ);
                    boolean nextBent = inside ? moves[nextX * WIDTH + nextZ].shift() != 0
                            : bend.shift(land.x() * WIDTH + nextX, land.z() * WIDTH + nextZ) != 0;
                    // What lies in the next chunk is unknown, so every fluid beside a bend there counts as open.
                    atOpenEdge |= !inside && (move.shift() != 0 || nextBent);
                    bent |= nextBent;
                }
                int surface = bent ? surface(land, states, move, x, z) : move.bottom();
                for (int y = move.bottom(); y < surface; y++) {
                    if (states.isWet(shown(x, y, z)) && (atOpenEdge || isOpen(x, y, z))) {
                        target.update(x, y + offset, z);
                    }
                }
            }
        }
    }

    private boolean isOpen(int x, int y, int z) {
        if (y > land.minY() && states.isAir(shown(x, y - 1, z))) {
            return true;
        }
        for (int side = 0; side < SIDES_X.length; side++) {
            int nextX = x + SIDES_X[side];
            int nextZ = z + SIDES_Z[side];
            if (isInside(nextX, nextZ) && states.isAir(shown(nextX, y, nextZ))) {
                return true;
            }
        }
        return false;
    }

    private static boolean isInside(int x, int z) {
        return x >= 0 && x < WIDTH && z >= 0 && z < WIDTH;
    }

    public interface Target {
        /** Gets every block that is not air, also those outside of the world's range. */
        void block(int x, int worldY, int z, int block);

        /** A fluid that has to begin to flow. The same block can come twice. */
        void update(int x, int worldY, int z);
    }
}
