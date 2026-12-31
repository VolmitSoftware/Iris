package art.arcane.iris.generation.hydrology.raster;

import art.arcane.iris.generation.hydrology.water.Pond;
import art.arcane.iris.generation.hydrology.water.Reach;

/**
 * The water of a chunk and the blocks around it, settled so that its one block steps run straight along the block grid. A column inside
 * the corner of such a step has the upper water on two sides, and Minecraft would turn it into a source of the upper level. Here it
 * belongs to the upper level from the start, which moves the corner on until the step ends at a bank. Slivers of land are flooded first.
 */
final class WaterLevels {
    static final int DRY = Integer.MIN_VALUE;
    /** Flooding one sliver can leave the column beside it as the next one. */
    static final int FLOODS = 3;
    /** Every chunk settles this often, so neighbours agree. Rows of corners are rarely longer. */
    static final int ROUNDS = 32;
    /** Blocks read around a chunk: one that only gets looked at, and one more for each time water moves on. */
    static final int REACH = 1 + FLOODS + ROUNDS;
    private static final int LEVEL_REACH = 1 + FLOODS;
    private static final int SIDES_OF_A_TIP = 3;
    private static final int UPPER_SIDES_FOR_SOURCE = 2;

    private final int originX;
    private final int originZ;
    private final int grid;
    private final int[] sides;
    private final int[] levels;
    private final WaterRole[] roles;
    private final Reach[] reaches;
    private final Pond[] ponds;
    private final boolean[] rock;
    private final byte[] floodedFrom;

    /** @param steps whether there is more than one level within {@link #REACH} */
    WaterLevels(int chunkX, int chunkZ, boolean steps, Water water) {
        int reach = steps ? REACH : LEVEL_REACH;
        this.originX = (chunkX << 4) - reach;
        this.originZ = (chunkZ << 4) - reach;
        this.grid = 16 + 2 * reach;
        this.sides = new int[]{1, -1, grid, -grid};
        int cells = grid * grid;
        this.levels = new int[cells];
        this.roles = new WaterRole[cells];
        this.reaches = new Reach[cells];
        this.ponds = new Pond[cells];
        this.rock = new boolean[cells];
        this.floodedFrom = new byte[cells];
        Column column = new Column();
        for (int cell = 0; cell < cells; cell++) {
            column.dry(false);
            water.sample(originX + cell % grid, originZ + cell / grid, column);
            levels[cell] = column.level;
            roles[cell] = column.role;
            reaches[cell] = column.reach;
            ponds[cell] = column.pond;
            rock[cell] = column.rock;
        }
        int[] work = new int[cells];
        for (int flood = 0; flood < FLOODS; flood++) {
            if (!floodSlivers(work)) {
                break;
            }
        }
        if (steps) {
            straighten(work);
        }
    }

    int level(int x, int z) {
        return levels[cell(x, z)];
    }

    /** Where the water of a flooded column came from as {@code dx + 3 * dz}, or 0. */
    int floodedFrom(int x, int z) {
        return floodedFrom[cell(x, z)];
    }

    void sample(int x, int z, Column column) {
        int cell = cell(x, z);
        column.level = levels[cell];
        column.role = roles[cell];
        column.reach = reaches[cell];
        column.pond = ponds[cell];
        column.rock = rock[cell];
    }

    private int cell(int x, int z) {
        return (z - originZ) * grid + x - originX;
    }

    private boolean floodSlivers(int[] slivers) {
        int count = 0;
        for (int z = 1; z < grid - 1; z++) {
            for (int x = 1; x < grid - 1; x++) {
                int cell = z * grid + x;
                int side = levels[cell] == DRY ? floodingSide(cell) : 0;
                if (side != 0) {
                    slivers[count++] = cell;
                    floodedFrom[cell] = (byte) (Math.abs(side) == 1 ? side : 3 * Integer.signum(side));
                }
            }
        }
        for (int index = 0; index < count; index++) {
            int sliver = slivers[index];
            int side = floodedFrom[sliver];
            int source = sliver + (Math.abs(side) == 1 ? side : grid * Integer.signum(side));
            levels[sliver] = levels[source];
            roles[sliver] = roles[source];
            reaches[sliver] = reaches[source];
            ponds[sliver] = ponds[source];
        }
        return count != 0;
    }

    /** The lowest water beside a dry column too narrow to stand between it, or 0. Rock of a fall only goes when it stands alone. */
    private int floodingSide(int cell) {
        int wet = 0;
        int lowest = 0;
        for (int side : sides) {
            if (levels[cell + side] != DRY) {
                wet++;
                lowest = lowest == 0 || levels[cell + side] < levels[cell + lowest] ? side : lowest;
            }
        }
        if (rock[cell]) {
            return wet == sides.length ? lowest : 0;
        }
        return wet >= SIDES_OF_A_TIP || wet == 2 && (parts(cell, 1) || parts(cell, grid)) ? lowest : 0;
    }

    /** Whether a column parts two sides of one river with clean shores, or the two levels of a step in it. */
    private boolean parts(int cell, int axis) {
        int ahead = cell + axis;
        int back = cell - axis;
        return levels[ahead] != DRY && levels[back] != DRY && Math.abs(levels[ahead] - levels[back]) <= 1
                && (cleanShores(reaches[ahead]) || cleanShores(reaches[back]));
    }

    private static boolean cleanShores(Reach reach) {
        return reach != null && reach.tier().form().cleanShores();
    }

    private void straighten(int[] corners) {
        int count = 0;
        for (int z = 1; z < grid - 1; z++) {
            for (int x = 1; x < grid - 1; x++) {
                if (corner(z * grid + x)) {
                    corners[count++] = z * grid + x;
                }
            }
        }
        if (count == 0) {
            return;
        }
        int[] next = new int[levels.length];
        int[] seen = new int[levels.length];
        for (int round = 1; round <= ROUNDS && count > 0; round++) {
            for (int index = 0; index < count; index++) {
                levels[corners[index]]++;
            }
            int found = 0;
            for (int index = 0; index < count; index++) {
                found = offer(corners[index], round, seen, next, found);
                for (int side : sides) {
                    found = offer(corners[index] + side, round, seen, next, found);
                }
            }
            int[] settled = corners;
            corners = next;
            next = settled;
            count = found;
        }
    }

    private int offer(int cell, int round, int[] seen, int[] corners, int count) {
        int x = cell % grid;
        int z = cell / grid;
        if (x == 0 || z == 0 || x == grid - 1 || z == grid - 1 || seen[cell] == round) {
            return count;
        }
        seen[cell] = round;
        if (!corner(cell)) {
            return count;
        }
        corners[count] = cell;
        return count + 1;
    }

    private boolean corner(int cell) {
        if (levels[cell] == DRY) {
            return false;
        }
        int upper = 0;
        for (int side : sides) {
            if (levels[cell + side] == levels[cell] + 1) {
                upper++;
            }
        }
        return upper >= UPPER_SIDES_FOR_SOURCE;
    }

    @FunctionalInterface
    interface Water {
        void sample(int x, int z, Column column);
    }

    static final class Column {
        private int level;
        private WaterRole role;
        private Reach reach;
        private Pond pond;
        private boolean rock;

        void dry(boolean rock) {
            this.level = DRY;
            this.role = WaterRole.NONE;
            this.reach = null;
            this.pond = null;
            this.rock = rock;
        }

        void flowing(int level, WaterRole role, Reach reach) {
            this.level = level;
            this.role = role;
            this.reach = reach;
        }

        void standing(int level, Pond pond) {
            this.level = level;
            this.role = WaterRole.POND;
            this.pond = pond;
        }

        boolean rock() {
            return rock;
        }

        int level() {
            return level;
        }

        WaterRole role() {
            return role;
        }

        Reach reach() {
            return reach;
        }

        Pond pond() {
            return pond;
        }

        long feature() {
            return reach != null ? reach.id() : pond != null ? pond.id() : 0L;
        }
    }
}
