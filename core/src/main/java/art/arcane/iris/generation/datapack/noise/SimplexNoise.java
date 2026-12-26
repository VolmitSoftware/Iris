package art.arcane.iris.generation.datapack.noise;

import art.arcane.iris.generation.datapack.random.GameRandom;

/** Simplex noise in two dimensions, for the islands of the End and for the temperatures of biomes. */
public final class SimplexNoise {
    private static final double F2 = 0.5D * (Math.sqrt(3D) - 1D);
    private static final double G2 = (3D - Math.sqrt(3D)) / 6D;
    private static final int[] GRADIENT_X = {1, -1, 1, -1, 1, -1, 1, -1, 0, 0, 0, 0};
    private static final int[] GRADIENT_Y = {1, 1, -1, -1, 0, 0, 0, 0, 1, -1, 1, -1};

    private final int[] order;

    public SimplexNoise(GameRandom random) {
        for (int i = 0; i < 3; i++) {
            random.nextDouble();
        }
        order = PerlinNoise.shuffled(random);
    }

    public float get(double x, double y) {
        double skew = (x + y) * F2;
        int cellX = (int) Math.floor(x + skew);
        int cellY = (int) Math.floor(y + skew);
        double unskew = (cellX + cellY) * G2;
        double x0 = x - (cellX - unskew);
        double y0 = y - (cellY - unskew);
        int stepX = x0 > y0 ? 1 : 0;
        int stepY = 1 - stepX;
        double x1 = x0 - stepX + G2;
        double y1 = y0 - stepY + G2;
        double x2 = x0 - 1D + 2D * G2;
        double y2 = y0 - 1D + 2D * G2;
        int hashX = cellX & 255;
        int hashY = cellY & 255;
        int first = hash(hashX + hash(hashY)) % 12;
        int second = hash(hashX + stepX + hash(hashY + stepY)) % 12;
        int third = hash(hashX + 1 + hash(hashY + 1)) % 12;
        return (float) (70D * (corner(first, x0, y0) + corner(second, x1, y1) + corner(third, x2, y2)));
    }

    private int hash(int value) {
        return order[value & 255];
    }

    private static double corner(int gradient, double x, double y) {
        double weight = 0.5D - x * x - y * y;
        if (weight < 0D) {
            return 0D;
        }
        weight *= weight;
        return weight * weight * (GRADIENT_X[gradient] * x + GRADIENT_Y[gradient] * y);
    }
}
