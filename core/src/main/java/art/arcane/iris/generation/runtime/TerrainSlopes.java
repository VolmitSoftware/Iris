package art.arcane.iris.generation.runtime;

import art.arcane.iris.generation.terrain.Terrain3DColumn;

/** The slope metric terrain decoration reads, over the height map and over 3D terrain surfaces. */
final class TerrainSlopes {
    private static final int SAMPLE_OFFSET_BLOCKS = 3;

    /** Where a 3D surface slope reads its columns and, where a column is unshaped, the height map. */
    interface Surfaces {
        Terrain3DColumn column(int x, int z);

        double height(int x, int z);

        double slope(int x, int z);
    }

    private TerrainSlopes() {
    }

    /** The length of the height change toward the samples three blocks east and south. */
    static double threeBlockSlope(double height, double easternHeight, double southernHeight) {
        double deltaX = easternHeight - height;
        double deltaZ = southernHeight - height;
        return Math.sqrt(deltaX * deltaX + deltaZ * deltaZ);
    }

    /**
     * The slope at a surface inside a 3D terrain column, against the nearest surfaces three blocks east and south.
     * The top surface, cave interiors and unshaped columns keep the height map's slope.
     */
    static double terrain3DSurfaceSlope(Surfaces surfaces, int x, int surfaceY, int z) {
        Terrain3DColumn column = surfaces.column(x, z);
        if (column == null || surfaceY >= column.topY() || column.surfaceY(surfaceY) != surfaceY) {
            return surfaces.slope(x, z);
        }
        return threeBlockSlope(surfaceY,
                nearbySurfaceHeight(surfaces, x + SAMPLE_OFFSET_BLOCKS, surfaceY, z),
                nearbySurfaceHeight(surfaces, x, surfaceY, z + SAMPLE_OFFSET_BLOCKS));
    }

    private static double nearbySurfaceHeight(Surfaces surfaces, int x, int surfaceY, int z) {
        Terrain3DColumn column = surfaces.column(x, z);
        return column == null ? surfaces.height(x, z) : column.nearestSurfaceY(surfaceY);
    }
}
