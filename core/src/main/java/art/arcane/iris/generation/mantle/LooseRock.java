package art.arcane.iris.generation.mantle;

import art.arcane.volmlib.util.matter.MatterCavern;

import java.util.Arrays;

/**
 * Opens the rock that caves left hanging in the air: pieces up to {@link #WIDTH} blocks across with cave on every side. Any chunk a piece
 * lies in sees all of it and reaches the same answer, whether or not its neighbours have opened their part already. Rock in a pool stays
 * as an island, since the water around it could not be continued through it.
 */
final class LooseRock {
    static final int WIDTH = 16;
    private static final int SPAN = 3 * WIDTH;
    private static final int[] STEP_X = {1, -1, 0, 0};
    private static final int[] STEP_Z = {0, 0, 1, -1};
    private static final int RUN_BITS = 12;
    private static final byte UNSEEN = 0;
    private static final byte HELD = 1;
    private static final byte LOOSE = 2;

    interface Terrain {
        /** The highest rock of a column. Rock that reaches it, or lies beside open sky above it, is never opened. */
        int top(int x, int z);

        /** What was carved out of a block, or null where it is rock. */
        MatterCavern cavern(int x, int y, int z);

        /** The lowest carved block of a column at {@code y} or above it, or at least the height where there is none. */
        int carvedFrom(int x, int y, int z);

        /** The lowest rock of a column at {@code y} or above it, or at least the height where there is none. */
        int rockFrom(int x, int y, int z);

        /** Whether an authored room placed this rock. */
        boolean owned(int x, int y, int z);
    }

    @FunctionalInterface
    interface Opened {
        void open(int x, int y, int z, MatterCavern cavern);
    }

    /** The stretches of rock in one column, from the ground up. */
    private static final class Column {
        private final int top;
        private final int[] low;
        private final int[] high;
        private final byte[] states;

        private Column(int top, int[] low, int[] high) {
            this.top = top;
            this.low = low;
            this.high = high;
            this.states = new byte[low.length];
        }
    }

    private final int height;
    private final int originX;
    private final int originZ;
    private final Terrain terrain;
    private final Column[] columns = new Column[SPAN * SPAN];
    /** The stretches of the column being read. */
    private int[] low = new int[8];
    private int[] high = new int[8];
    private int[] piece = new int[64];
    private int pieceSize;

    /** @param minX the lowest block of the chunk to sweep, as is {@code minZ} */
    LooseRock(int height, int minX, int minZ, Terrain terrain) {
        this.height = height;
        this.originX = minX - WIDTH;
        this.originZ = minZ - WIDTH;
        this.terrain = terrain;
    }

    void sweep(Opened opened) {
        for (int x = WIDTH; x < 2 * WIDTH; x++) {
            for (int z = WIDTH; z < 2 * WIDTH; z++) {
                Column column = column(x, z);
                for (int run = 1; run < column.low.length; run++) {
                    if (column.states[run] == UNSEEN && gather(x, z, run)) {
                        open(opened);
                    }
                }
            }
        }
    }

    /** Collects the piece a stretch of rock belongs to, and marks it. True if nothing holds it. */
    private boolean gather(int x, int z, int run) {
        pieceSize = 0;
        add(x, z, run);
        int minX = x;
        int maxX = x;
        int minZ = z;
        int maxZ = z;
        for (int next = 0; next < pieceSize; next++) {
            int cx = pieceX(next);
            int cz = pieceZ(next);
            minX = Math.min(minX, cx);
            maxX = Math.max(maxX, cx);
            minZ = Math.min(minZ, cz);
            maxZ = Math.max(maxZ, cz);
            if (maxX - minX >= WIDTH || maxZ - minZ >= WIDTH || isHeld(cx, cz, pieceRun(next))) {
                mark(HELD);
                return false;
            }
        }
        boolean loose = !isPlacedOrWet();
        mark(loose ? LOOSE : HELD);
        return loose;
    }

    private boolean isHeld(int x, int z, int run) {
        Column column = column(x, z);
        int low = column.low[run];
        int high = column.high[run];
        if (run == 0 || high >= column.top) {
            return true;
        }
        for (int side = 0; side < STEP_X.length; side++) {
            int nx = x + STEP_X[side];
            int nz = z + STEP_Z[side];
            Column beside = column(nx, nz);
            if (high > beside.top) {
                return true;
            }
            for (int touching = 0; touching < beside.low.length && beside.low[touching] <= high; touching++) {
                if (beside.high[touching] < low) {
                    continue;
                }
                if (beside.states[touching] == HELD) {
                    return true;
                }
                if (beside.states[touching] == UNSEEN) {
                    add(nx, nz, touching);
                }
            }
        }
        return false;
    }

    private boolean isPlacedOrWet() {
        for (int part = 0; part < pieceSize; part++) {
            int x = originX + pieceX(part);
            int z = originZ + pieceZ(part);
            Column column = column(pieceX(part), pieceZ(part));
            int low = column.low[pieceRun(part)];
            int high = column.high[pieceRun(part)];
            if (isFluid(x, low - 1, z) || isFluid(x, high + 1, z)) {
                return true;
            }
            for (int y = low; y <= high; y++) {
                if (terrain.owned(x, y, z)) {
                    return true;
                }
                for (int side = 0; side < STEP_X.length; side++) {
                    if (isFluid(x + STEP_X[side], y, z + STEP_Z[side])) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    private boolean isFluid(int x, int y, int z) {
        MatterCavern cavern = terrain.cavern(x, y, z);
        return cavern != null && NamedCaveFluid.holdsFluid(cavern);
    }

    /** A stretch of rock becomes more of the cave right under it. */
    private void open(Opened opened) {
        for (int part = 0; part < pieceSize; part++) {
            int x = pieceX(part);
            int z = pieceZ(part);
            if (x < WIDTH || x >= 2 * WIDTH || z < WIDTH || z >= 2 * WIDTH) {
                continue;
            }
            Column column = column(x, z);
            int low = column.low[pieceRun(part)];
            MatterCavern cave = terrain.cavern(originX + x, low - 1, originZ + z);
            for (int y = low; y <= column.high[pieceRun(part)]; y++) {
                opened.open(originX + x, y, originZ + z, cave);
            }
        }
    }

    private void add(int x, int z, int run) {
        column(x, z).states[run] = LOOSE;
        if (pieceSize == piece.length) {
            piece = Arrays.copyOf(piece, piece.length * 2);
        }
        piece[pieceSize++] = (x * SPAN + z) << RUN_BITS | run;
    }

    private void mark(byte state) {
        for (int part = 0; part < pieceSize; part++) {
            column(pieceX(part), pieceZ(part)).states[pieceRun(part)] = state;
        }
    }

    private int pieceX(int part) {
        return (piece[part] >> RUN_BITS) / SPAN;
    }

    private int pieceZ(int part) {
        return (piece[part] >> RUN_BITS) % SPAN;
    }

    private int pieceRun(int part) {
        return piece[part] & (1 << RUN_BITS) - 1;
    }

    private Column column(int x, int z) {
        int index = x * SPAN + z;
        Column column = columns[index];
        if (column == null) {
            column = read(originX + x, originZ + z);
            columns[index] = column;
        }
        return column;
    }

    private Column read(int x, int z) {
        int top = Math.min(height - 1, terrain.top(x, z));
        if (top < 1) {
            return new Column(top, new int[1], new int[1]);
        }
        high[0] = Math.min(top, terrain.carvedFrom(x, 1, z) - 1);
        int runs = 1;
        for (int y = terrain.rockFrom(x, high[0] + 1, z); y <= top; y = terrain.rockFrom(x, high[runs - 1] + 1, z)) {
            if (runs == low.length) {
                low = Arrays.copyOf(low, runs * 2);
                high = Arrays.copyOf(high, runs * 2);
            }
            low[runs] = y;
            high[runs] = Math.min(top, terrain.carvedFrom(x, y, z) - 1);
            runs++;
        }
        return new Column(top, Arrays.copyOf(low, runs), Arrays.copyOf(high, runs));
    }
}
