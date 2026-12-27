package art.arcane.iris.generation.hydrology.raster;

import java.util.Arrays;

/**
 * The natural ground without its small bumps: a cubic B-spline over every eighth block. Shorelines and bank slopes read this, so they
 * follow the land and not single blocks. The lattice is fixed to the world, so neighbouring chunks agree.
 */
final class SmoothGround {
    private static final int SPACING = 8;
    private static final int SUPPORT = 4;

    private final NaturalHeights natural;
    private final int firstX;
    private final int firstZ;
    private final int width;
    private final double[] nodes;
    private final double[] weightsX = new double[SUPPORT];
    private final double[] weightsZ = new double[SUPPORT];
    /** The column read last: every channel beside it asks for its height again. */
    private int lastX;
    private int lastZ;
    private double lastHeight = Double.NaN;

    SmoothGround(NaturalHeights natural, int minX, int minZ, int size) {
        this.natural = natural;
        this.firstX = Math.floorDiv(minX, SPACING) - 1;
        this.firstZ = Math.floorDiv(minZ, SPACING) - 1;
        this.width = Math.ceilDiv(size, SPACING) + SUPPORT;
        this.nodes = new double[width * width];
        Arrays.fill(nodes, Double.NaN);
    }

    double height(int x, int z) {
        if (x != lastX || z != lastZ || Double.isNaN(lastHeight)) {
            blend(weightsX, x);
            blend(weightsZ, z);
            lastHeight = sum(x, z);
            lastX = x;
            lastZ = z;
        }
        return lastHeight;
    }

    /** Steepness of the smoothed ground, in blocks of rise per block. */
    double slope(int x, int z) {
        rate(weightsX, x);
        blend(weightsZ, z);
        double alongX = sum(x, z);
        blend(weightsX, x);
        rate(weightsZ, z);
        return Math.hypot(alongX, sum(x, z));
    }

    private double sum(int x, int z) {
        int nodeX = Math.floorDiv(x, SPACING) - 1 - firstX;
        int nodeZ = Math.floorDiv(z, SPACING) - 1 - firstZ;
        double total = 0D;
        for (int dz = 0; dz < SUPPORT; dz++) {
            for (int dx = 0; dx < SUPPORT; dx++) {
                total += weightsX[dx] * weightsZ[dz] * node(nodeX + dx, nodeZ + dz);
            }
        }
        return total;
    }

    private double node(int nodeX, int nodeZ) {
        int index = nodeZ * width + nodeX;
        if (Double.isNaN(nodes[index])) {
            nodes[index] = natural.height((firstX + nodeX) * SPACING, (firstZ + nodeZ) * SPACING);
        }
        return nodes[index];
    }

    private static void blend(double[] weights, int block) {
        double u = Math.floorMod(block, SPACING) / (double) SPACING;
        double v = 1D - u;
        weights[0] = v * v * v / 6D;
        weights[1] = (3D * u * u * u - 6D * u * u + 4D) / 6D;
        weights[2] = (3D * v * v * v - 6D * v * v + 4D) / 6D;
        weights[3] = u * u * u / 6D;
    }

    private static void rate(double[] weights, int block) {
        double u = Math.floorMod(block, SPACING) / (double) SPACING;
        double v = 1D - u;
        weights[0] = -v * v / (2D * SPACING);
        weights[1] = (3D * u * u - 4D * u) / (2D * SPACING);
        weights[2] = (4D * v - 3D * v * v) / (2D * SPACING);
        weights[3] = u * u / (2D * SPACING);
    }
}
