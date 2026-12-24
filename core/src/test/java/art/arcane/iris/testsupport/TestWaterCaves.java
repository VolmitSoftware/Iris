package art.arcane.iris.testsupport;

import art.arcane.iris.generation.hydrology.underground.WaterCave;

import java.util.Arrays;
import java.util.List;

/** Water caves with straight passages along X, one station every 4 blocks. */
public final class TestWaterCaves {
    public static final float HALF_WIDTH = 6f;
    public static final float FLOOR = 5f;

    private TestWaterCaves() {
    }

    public static WaterCave cave(long id, float roughness, WaterCave.Arm... arms) {
        return new WaterCave(id, WaterCave.Kind.GROTTO, 0L, "sea", "", roughness, List.of(arms), List.of(), null, new long[0]);
    }

    /** A passage from {@code fromX} on; stations past the last of {@code levels} keep its height. */
    public static WaterCave.Arm straight(int fromX, float z, int stations, int... levels) {
        float[] xs = new float[stations];
        float[] zs = new float[stations];
        int[] level = new int[stations];
        float[] centre = new float[stations];
        for (int station = 0; station < stations; station++) {
            xs[station] = fromX + station * 4f;
            zs[station] = z;
            level[station] = levels[Math.min(station, levels.length - 1)];
            centre[station] = level[station];
        }
        return new WaterCave.Arm(0, xs, zs, level, centre, filled(stations, HALF_WIDTH), filled(stations, 8f), filled(stations, FLOOR));
    }

    private static float[] filled(int stations, float value) {
        float[] values = new float[stations];
        Arrays.fill(values, value);
        return values;
    }
}
