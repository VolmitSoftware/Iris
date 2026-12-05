package art.arcane.iris.generation.hydrology.grid;

/** A patch of coarse cells sampled from the fine lattice, its heights copied into a grid for searching the coast. */
public record CoastalLand(DemGrid grid, HydrologySampleBuffer samples) {
    private static final int[] SIDE_I = {1, -1, 0, 0};
    private static final int[] SIDE_J = {0, 0, 1, -1};

    public static CoastalLand sample(HeightLattice fine, int stride, int cell, int originX, int originZ, int width, int depth) {
        HydrologySampleBuffer samples = new HydrologySampleBuffer(width * depth);
        fine.fill(Math.floorDiv(originX, fine.cell()), Math.floorDiv(originZ, fine.cell()), width, depth, stride, samples);
        DemGrid grid = new DemGrid(originX, originZ, cell, width, depth);
        System.arraycopy(samples.height(), 0, grid.values(), 0, width * depth);
        return new CoastalLand(grid, samples);
    }

    /** The first of the four sides, in {@link #stepI}/{@link #stepJ} order, whose neighbour of {@code cell} is ocean, or -1. */
    public int oceanSide(int cell) {
        int i = cell % grid.width();
        int j = cell / grid.width();
        for (int side = 0; side < SIDE_I.length; side++) {
            int ni = i + SIDE_I[side];
            int nj = j + SIDE_J[side];
            if (ni >= 0 && nj >= 0 && ni < grid.width() && nj < grid.depth() && samples.ocean()[grid.index(ni, nj)]) {
                return side;
            }
        }
        return -1;
    }

    /** The ocean cell beside {@code cell} on its {@link #oceanSide}, or -1. */
    public int oceanNeighbour(int cell) {
        int side = oceanSide(cell);
        if (side < 0) {
            return -1;
        }
        return grid.index(cell % grid.width() + SIDE_I[side], cell / grid.width() + SIDE_J[side]);
    }

    public static int stepI(int side) {
        return SIDE_I[side];
    }

    public static int stepJ(int side) {
        return SIDE_J[side];
    }
}
