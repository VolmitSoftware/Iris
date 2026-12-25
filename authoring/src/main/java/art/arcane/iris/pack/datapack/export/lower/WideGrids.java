package art.arcane.iris.pack.datapack.export.lower;

import art.arcane.iris.pack.datapack.export.ir.Axis;
import art.arcane.iris.pack.datapack.export.ir.Field;

/** Minecraft 26.4 refuses grid cells over 64 blocks, so wider ones are built from allowed cells. */
public final class WideGrids {
    public static final int MAX_CELL = 64;

    private WideGrids() {
    }

    /** The nearest cell size that divides into the fewest allowed cells. */
    public static int snap(int cell) {
        int parts = Math.ceilDiv(cell, MAX_CELL);
        return Math.round(cell / (float) parts) * parts;
    }

    public static Field.Grid split(Field.Grid grid) {
        int cell = grid.cellXZ();
        if (grid.cellY() > MAX_CELL) {
            throw new IllegalArgumentException("Grid cells may be at most " + MAX_CELL + " blocks high, got " + grid.cellY());
        }
        if (cell <= MAX_CELL) {
            return grid;
        }
        int parts = Math.ceilDiv(cell, MAX_CELL);
        while (cell % parts != 0) {
            parts++;
        }
        Field near = new Field.Lerp(ramp(Axis.X, cell, 0.0, 1.0), corner(grid.expr(), cell, 0, 0), corner(grid.expr(), cell, 1, 0));
        Field far = new Field.Lerp(ramp(Axis.X, cell, 0.0, 1.0), corner(grid.expr(), cell, 0, 1), corner(grid.expr(), cell, 1, 1));
        return new Field.Grid(new Field.Lerp(ramp(Axis.Z, cell, 0.0, 1.0), near, far), cell / parts, grid.cellY());
    }

    private static Field corner(Field field, int cell, int x, int z) {
        return switch (field) {
            case Field.Const constant -> constant;
            case Field.Partition partition when partition.leaves().stream().allMatch(Field.Const.class::isInstance) ->
                    new Field.Partition(corner(partition.input(), cell, x, z), partition.thresholds(), partition.leaves());
            // A grid of the same cell has its input's own value at every corner.
            case Field.Shared shared when shared.expr() instanceof Field.Grid(Field expr, int cellXZ, int cellY) && cellXZ == cell && cellY == 1 ->
                    new Field.Shared(shared.name() + "/" + x + z, warp(expr, cell, x, z));
            default -> warp(field, cell, x, z);
        };
    }

    private static Field warp(Field field, int cell, int x, int z) {
        return new Field.Warp(field, offset(Axis.X, cell, x), offset(Axis.Z, cell, z));
    }

    private static Field offset(Axis axis, int cell, int next) {
        double reach = next * (double) cell;
        return ramp(axis, cell, reach, reach - cell);
    }

    private static Field ramp(Axis axis, int cell, double from, double to) {
        return new Field.Coord(axis, Field.Tiling.REPEAT, 0.0, cell, from, to);
    }
}
