package art.arcane.iris.generation.hydrology.underground;

import java.util.Arrays;
import java.util.Collection;

/** The heights water caves take up in each column of a box, walls included. */
public final class WaterCaveSpace {
    private static final int NONE = Integer.MIN_VALUE;

    private final int originX;
    private final int originZ;
    private final int size;
    private final int[] lows;
    private final int[] highs;

    private WaterCaveSpace(int originX, int originZ, int size, int[] lows, int[] highs) {
        this.originX = originX;
        this.originZ = originZ;
        this.size = size;
        this.lows = lows;
        this.highs = highs;
    }

    public static WaterCaveSpace of(Collection<WaterCave> caves, int originX, int originZ, int size) {
        int[] lows = new int[size * size];
        int[] highs = new int[size * size];
        Arrays.fill(lows, NONE);
        Arrays.fill(highs, NONE);
        for (WaterCave cave : caves) {
            WaterCaveShape shape = new WaterCaveShape(cave).scoped(originX, originZ, originX + size - 1, originZ + size - 1);
            for (int z = 0; z < size; z++) {
                for (int x = 0; x < size; x++) {
                    int column = z * size + x;
                    include(lows, highs, column, shape.range(originX + x, originZ + z));
                    include(lows, highs, column, shape.tunnelRange(originX + x, originZ + z));
                }
            }
        }
        return new WaterCaveSpace(originX, originZ, size, lows, highs);
    }

    private static void include(int[] lows, int[] highs, int column, int[] range) {
        if (range != null) {
            int low = range[0] - WaterCaveRasterizer.SHELL;
            lows[column] = lows[column] == NONE ? low : Math.min(lows[column], low);
            highs[column] = Math.max(highs[column], range[1] + WaterCaveRasterizer.SHELL);
        }
    }

    public boolean contains(int x, int y, int z) {
        int localX = x - originX;
        int localZ = z - originZ;
        if (localX < 0 || localX >= size || localZ < 0 || localZ >= size) {
            return false;
        }
        int column = localZ * size + localX;
        return lows[column] != NONE && y >= lows[column] && y <= highs[column];
    }
}
