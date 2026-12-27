package art.arcane.iris.generation.hydrology.underground;

import java.util.Arrays;
import java.util.List;

/** Water caves for tests. */
public final class TestWaterCaves {
    public static final int SEA = 100;
    static final long[] NO_PLUGS = new long[0];

    private TestWaterCaves() {
    }

    /** A sea cave of one winding passage with a hall. */
    static WaterCave winding(long id, float roughness) {
        return grotto(id, roughness, List.of(windingArm(0f)), null);
    }

    /** The winding sea cave with a side passage. */
    static WaterCave forked(long id, float roughness) {
        WaterCave.Arm main = windingArm(0f);
        int points = 14;
        float[] xs = new float[points];
        float[] zs = new float[points];
        for (int point = 0; point < points; point++) {
            xs[point] = main.xs()[20] + point * 1.5f;
            zs[point] = main.zs()[20] + point * 3.6f;
        }
        return grotto(id, roughness, List.of(main, arm(0, xs, zs, SEA, 5f, 6f, 4f)), null);
    }

    /** The winding sea cave with a dry way on from its end. */
    static WaterCave leadingOn(long id, float roughness) {
        WaterCave.Arm main = windingArm(0f);
        float x = main.xs()[main.last()];
        float z = main.zs()[main.last()];
        WaterCave.Tunnel tunnel = new WaterCave.Tunnel(new float[]{x, x + 20f, x + 45f}, new float[]{z, z + 4f, z}, new float[]{SEA + 1f, SEA + 1f, SEA - 10f}, 2.4f, 4.4f);
        return grotto(id, roughness, List.of(main), tunnel);
    }

    /** A sea cave of 60 blocks along the x axis whose water stands at {@code level}. */
    public static WaterCave straight(long id, float fromX, float z, int level) {
        float[] xs = {fromX, fromX + 20f, fromX + 40f, fromX + 60f};
        return new WaterCave(id, level, "", 0f, List.of(arm(0, xs, new float[]{z, z, z, z}, level, 4f, 5f, 3f)), List.of(), null, NO_PLUGS);
    }

    static WaterCave with(WaterCave cave, List<WaterCave.Hole> holes) {
        return new WaterCave(cave.id(), cave.level(), cave.biome(), cave.roughness(), cave.arms(), holes, cave.tunnel(), cave.plugs());
    }

    private static WaterCave grotto(long id, float roughness, List<WaterCave.Arm> arms, WaterCave.Tunnel tunnel) {
        return new WaterCave(id, SEA, "", roughness, arms, List.of(), tunnel, NO_PLUGS);
    }

    private static WaterCave.Arm windingArm(float z) {
        int points = 50;
        float[] xs = new float[points];
        float[] zs = new float[points];
        float[] halfWidth = new float[points];
        float[] roof = new float[points];
        float[] floor = new float[points];
        for (int point = 0; point < points; point++) {
            boolean hall = point > 30 && point < 38;
            xs[point] = point * 4f;
            zs[point] = z + (float) (22D * Math.sin(point / 7D));
            halfWidth[point] = hall ? 11f : 6f;
            roof[point] = hall ? 13f : 7f;
            floor[point] = 4f;
        }
        return new WaterCave.Arm(4, xs, zs, filled(points, SEA), halfWidth, roof, floor);
    }

    private static WaterCave.Arm arm(int mouth, float[] xs, float[] zs, int level, float halfWidth, float roof, float floor) {
        int points = xs.length;
        return new WaterCave.Arm(mouth, xs, zs, filled(points, level), filled(points, halfWidth), filled(points, roof), filled(points, floor));
    }

    private static float[] filled(int points, float value) {
        float[] values = new float[points];
        Arrays.fill(values, value);
        return values;
    }
}
