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
        return grotto(id, roughness, List.of(main, level(0, xs, zs, SEA, 5f, 6f, 4f)), null);
    }

    /** The winding sea cave with a dry way on from its end. */
    static WaterCave leadingOn(long id, float roughness) {
        WaterCave.Arm main = windingArm(0f);
        float x = main.xs()[main.last()];
        float z = main.zs()[main.last()];
        WaterCave.Tunnel tunnel = new WaterCave.Tunnel(new float[]{x, x + 20f, x + 45f}, new float[]{z, z + 4f, z}, new float[]{SEA + 1f, SEA + 1f, SEA - 10f}, 2.4f, 4.4f);
        return grotto(id, roughness, List.of(main), tunnel);
    }

    /** A river that sinks along the x axis in steps of two blocks, then over a fall of {@code fall} blocks into a pool. */
    static WaterCave sinking(long id, float roughness, int fall) {
        return sinking(id, roughness, fall, 0D);
    }

    /** The sinking river turned by {@code angle}, so its steps lie across the block grid. */
    static WaterCave sinking(long id, float roughness, int fall, double angle) {
        int points = 40;
        float[] xs = new float[points];
        float[] zs = new float[points];
        int[] level = new int[points];
        for (int point = 0; point < points; point++) {
            xs[point] = point < 26 ? point * 4f : 101.5f + (point - 26) * 4f;
            zs[point] = (float) (6D * Math.sin(xs[point] / 24D));
            level[point] = SEA - 2 * Math.min(3, point / 7) - (point >= 26 ? fall : 0);
        }
        float[] turnedXs = new float[points];
        float[] turnedZs = new float[points];
        for (int point = 0; point < points; point++) {
            turnedXs[point] = (float) (xs[point] * Math.cos(angle) - zs[point] * Math.sin(angle));
            turnedZs[point] = (float) (xs[point] * Math.sin(angle) + zs[point] * Math.cos(angle));
        }
        WaterCave.Arm arm = arm(0, turnedXs, turnedZs, level, 5f, 7f, 4f);
        for (int point = 26; point < points; point++) {
            arm.roof()[point] = Math.max(7f, 7f + fall - 1.1f * (xs[point] - xs[25]));
        }
        return new WaterCave(id, WaterCave.Kind.SINKING_RIVER, 77L, "water", "", roughness, List.of(arm), List.of(), null, NO_PLUGS);
    }

    /** The sinking river with a roof so low that the chamber below its fall ends under the water above. */
    static WaterCave underLowRoof(long id, int fall) {
        WaterCave cave = sinking(id, 0.6f, fall);
        Arrays.fill(cave.main().roof(), 4f);
        return cave;
    }

    /** A level sea cave of 60 blocks along the x axis. */
    public static WaterCave straight(long id, float fromX, float z, int level) {
        float[] xs = {fromX, fromX + 20f, fromX + 40f, fromX + 60f};
        return grotto(id, 0f, List.of(level(0, xs, new float[]{z, z, z, z}, level, 4f, 5f, 3f)), null);
    }

    static WaterCave with(WaterCave cave, List<WaterCave.Hole> holes) {
        return new WaterCave(cave.id(), cave.kind(), cave.riverId(), cave.fluid(), cave.biome(), cave.roughness(), cave.arms(), holes, cave.tunnel(), cave.plugs());
    }

    private static WaterCave grotto(long id, float roughness, List<WaterCave.Arm> arms, WaterCave.Tunnel tunnel) {
        return new WaterCave(id, WaterCave.Kind.GROTTO, 0L, "water", "", roughness, arms, List.of(), tunnel, NO_PLUGS);
    }

    private static WaterCave.Arm windingArm(float z) {
        int points = 50;
        float[] xs = new float[points];
        float[] zs = new float[points];
        int[] level = new int[points];
        float[] centre = new float[points];
        float[] halfWidth = new float[points];
        float[] roof = new float[points];
        float[] floor = new float[points];
        for (int point = 0; point < points; point++) {
            boolean hall = point > 30 && point < 38;
            xs[point] = point * 4f;
            zs[point] = z + (float) (22D * Math.sin(point / 7D));
            level[point] = SEA;
            centre[point] = SEA;
            halfWidth[point] = hall ? 11f : 6f;
            roof[point] = hall ? 13f : 7f;
            floor[point] = 4f;
        }
        return new WaterCave.Arm(4, xs, zs, level, centre, halfWidth, roof, floor);
    }

    private static WaterCave.Arm level(int mouth, float[] xs, float[] zs, int level, float halfWidth, float roof, float floor) {
        int[] levels = new int[xs.length];
        Arrays.fill(levels, level);
        return arm(mouth, xs, zs, levels, halfWidth, roof, floor);
    }

    private static WaterCave.Arm arm(int mouth, float[] xs, float[] zs, int[] level, float halfWidth, float roof, float floor) {
        int points = xs.length;
        float[] centre = new float[points];
        for (int point = 0; point < points; point++) {
            centre[point] = level[point];
        }
        return new WaterCave.Arm(mouth, xs, zs, level, centre, filled(points, halfWidth), filled(points, roof), filled(points, floor));
    }

    private static float[] filled(int points, float value) {
        float[] values = new float[points];
        Arrays.fill(values, value);
        return values;
    }
}
