package art.arcane.iris.generation.hydrology.underground;

import java.util.ArrayList;
import java.util.List;

/** Walks the middle of a winding passage step by step and turns aside where its guide refuses the way ahead. */
final class PassageWalker {
    static final float STEP = 4f;
    private static final double MAX_TURN = Math.toRadians(17D);
    private static final double OPTION_TURN = Math.toRadians(26D);
    private static final int OPTION_PAIRS = 4;

    private PassageWalker() {
    }

    interface Guide {
        /** The way the passage leads here, before its bends. */
        double lead(float x, float z, double heading);

        /** Blocks since the passage started to wind. */
        default float winding(float walked) {
            return walked;
        }

        /** Takes the next station of the passage, or refuses it. */
        boolean enter(List<float[]> stations, float x, float z, float walked);
    }

    /** Two sine waves that bend a passage, reaching their full angle after {@code ramp} blocks. */
    record Bends(double angle, double wave, double phase, double secondAngle, double secondWave, double secondPhase, double ramp) {
        double at(float walked) {
            double bend = angle * StrictMath.sin(2D * Math.PI * walked / wave + phase)
                    + secondAngle * StrictMath.sin(2D * Math.PI * walked / secondWave + secondPhase);
            return Math.min(1D, walked / ramp) * bend;
        }
    }

    static List<float[]> walk(float startX, float startZ, double startHeading, float length, Bends bends, Guide guide) {
        List<float[]> stations = new ArrayList<>();
        stations.add(new float[]{startX, startZ});
        float x = startX;
        float z = startZ;
        double heading = startHeading;
        for (float walked = STEP; walked < length + STEP; walked += STEP) {
            double bend = bends.at(guide.winding(walked - STEP));
            double turn = Math.clamp(normal(guide.lead(x, z, heading) + bend - heading), -MAX_TURN, MAX_TURN);
            double side = bend >= 0D ? 1D : -1D;
            boolean moved = false;
            for (int option = 0; option <= 2 * OPTION_PAIRS && !moved; option++) {
                double aside = option == 0 ? 0D : (option % 2 == 1 ? side : -side) * OPTION_TURN * ((option + 1) / 2);
                double next = heading + turn + aside;
                float nextX = x + (float) Math.cos(next) * STEP;
                float nextZ = z + (float) Math.sin(next) * STEP;
                if (guide.enter(stations, nextX, nextZ, walked)) {
                    heading = next;
                    x = nextX;
                    z = nextZ;
                    stations.add(new float[]{x, z});
                    moved = true;
                }
            }
            if (!moved) {
                break;
            }
        }
        return stations;
    }

    /** Whether the point keeps its distance from the stations, apart from the last {@code skip} of them. */
    static boolean apart(List<float[]> stations, int skip, float x, float z, float distance) {
        for (int index = 0; index < stations.size() - skip; index++) {
            float dx = stations.get(index)[0] - x;
            float dz = stations.get(index)[1] - z;
            if (dx * dx + dz * dz < distance * distance) {
                return false;
            }
        }
        return true;
    }

    private static double normal(double angle) {
        return Math.atan2(Math.sin(angle), Math.cos(angle));
    }

    static float[] axis(List<float[]> stations, int axis) {
        float[] values = new float[stations.size()];
        for (int index = 0; index < values.length; index++) {
            values[index] = stations.get(index)[axis];
        }
        return values;
    }

    /** Takes the corners off a line. Its ends stay where they are. */
    static float[] smoothed(float[] values, int passes) {
        float[] smooth = values;
        for (int pass = 0; pass < passes; pass++) {
            float[] out = smooth.clone();
            for (int point = 1; point < out.length - 1; point++) {
                out[point] = 0.25f * smooth[point - 1] + 0.5f * smooth[point] + 0.25f * smooth[point + 1];
            }
            smooth = out;
        }
        return smooth;
    }
}
