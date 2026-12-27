package art.arcane.iris.structure.layout;

import java.util.Arrays;

/** The columns of one level that a corridor may run through. Digging only takes columns away, so one that is taken stays so. */
final class CorridorLevel {
    private static final byte OPEN = 1;
    private static final byte TAKEN = 2;

    private final CorridorRouter router;
    private final DungeonMap map;
    /** What a corridor takes up around column 0, 0. */
    private final LayoutBox around;
    private final int floor;
    private final int minX;
    private final int minZ;
    private final int width;
    private final int depth;
    private final int shift;
    /** Has a border of taken columns, so a step from any other one stays in the array. */
    private final byte[] columns;
    private int spaces;

    CorridorLevel(CorridorRouter router, DungeonMap map, LayoutBox around, int floor) {
        LayoutBounds reach = map.reach();
        this.router = router;
        this.map = map;
        this.around = around;
        this.floor = floor;
        this.minX = reach.minX() - around.columns().minX() - 1;
        this.minZ = reach.minZ() - around.columns().minZ() - 1;
        this.width = Math.max(0, reach.width() - around.columns().width() + 1) + 2;
        this.depth = Math.max(0, reach.depth() - around.columns().depth() + 1) + 2;
        this.shift = Integer.SIZE - Integer.numberOfLeadingZeros(width - 1);
        this.columns = new byte[depth << shift];
        Arrays.fill(columns, TAKEN);
        for (int z = 1; z < depth - 1; z++) {
            Arrays.fill(columns, (z << shift) + 1, (z << shift) + width - 1, (byte) 0);
        }
    }

    /** Takes away the columns too close to what was dug since the last call. */
    void update() {
        while (spaces < map.spaces()) {
            LayoutBox space = map.space(spaces++);
            if (space.minY() - 1 > around.maxY() || space.maxY() + 1 < around.minY()) {
                continue;
            }
            int firstX = Math.max(1, space.columns().minX() - 1 - around.columns().maxX() - minX);
            int lastX = Math.min(width - 2, space.columns().maxX() + 1 - around.columns().minX() - minX);
            int firstZ = Math.max(1, space.columns().minZ() - 1 - around.columns().maxZ() - minZ);
            int lastZ = Math.min(depth - 2, space.columns().maxZ() + 1 - around.columns().minZ() - minZ);
            for (int z = firstZ; z <= lastZ && firstX <= lastX; z++) {
                Arrays.fill(columns, (z << shift) + firstX, (z << shift) + lastX + 1, TAKEN);
            }
        }
    }

    /** Asks the land about a column the first time. */
    boolean isOpen(int index) {
        if (columns[index] == 0) {
            columns[index] = router.isCovered(around, x(index), z(index), floor) ? OPEN : TAKEN;
        }
        return columns[index] == OPEN;
    }

    /** Whether a column is known to be closed. Asks the land nothing. */
    boolean isTaken(int index) {
        return columns[index] == TAKEN;
    }

    int size() {
        return columns.length;
    }

    int floor() {
        return floor;
    }

    int index(int x, int z) {
        return (z - minZ << shift) + x - minX;
    }

    /** How far apart in the array two columns next to each other from north to south lie. */
    int row() {
        return 1 << shift;
    }

    int x(int index) {
        return minX + (index & (1 << shift) - 1);
    }

    int z(int index) {
        return minZ + (index >> shift);
    }

    int distance(int one, int other) {
        int mask = (1 << shift) - 1;
        return Math.abs((one & mask) - (other & mask)) + Math.abs((one >> shift) - (other >> shift));
    }
}
