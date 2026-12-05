package art.arcane.iris.generation.hydrology.water;

import art.arcane.iris.generation.hydrology.grid.DemGrid;
import art.arcane.iris.generation.hydrology.plan.WindowPlanner;

import java.util.Arrays;

/** Distance from every coarse cell to the nearest ocean cell, by a two-pass chamfer sweep. */
public final class CoastDistance {
    private static final int CELL = WindowPlanner.CELL;
    private static final float DIAGONAL = 1.41421356f;

    private CoastDistance() {
    }

    public static float[] field(DemGrid grid, boolean[] ocean) {
        int width = grid.width();
        int depth = grid.depth();
        float[] distance = new float[width * depth];
        Arrays.fill(distance, Float.POSITIVE_INFINITY);
        for (int cell = 0; cell < distance.length; cell++) {
            if (ocean[cell]) {
                distance[cell] = 0f;
            }
        }
        float straight = CELL;
        float diagonal = CELL * DIAGONAL;
        for (int pass = 0; pass < 2; pass++) {
            int step = pass == 0 ? -1 : 1;
            for (int b = 0; b < depth; b++) {
                int j = pass == 0 ? b : depth - 1 - b;
                for (int a = 0; a < width; a++) {
                    int i = pass == 0 ? a : width - 1 - a;
                    int cell = grid.index(i, j);
                    float best = distance[cell];
                    if (i + step >= 0 && i + step < width) {
                        best = Math.min(best, distance[grid.index(i + step, j)] + straight);
                    }
                    if (j + step >= 0 && j + step < depth) {
                        best = Math.min(best, distance[grid.index(i, j + step)] + straight);
                        if (i + step >= 0 && i + step < width) {
                            best = Math.min(best, distance[grid.index(i + step, j + step)] + diagonal);
                        }
                        if (i - step >= 0 && i - step < width) {
                            best = Math.min(best, distance[grid.index(i - step, j + step)] + diagonal);
                        }
                    }
                    distance[cell] = best;
                }
            }
        }
        return distance;
    }
}
