package art.arcane.iris.generation.terrain;

import art.arcane.iris.generation.cave.field.TunnelProgram;

/** Fixed size header followed by the nine simplex leaves used by TunnelProgram. */
final class MetalTunnels {
    private static final int HEADER = 16;
    private static final int FIELDS = 9;

    private MetalTunnels() {}

    static int[] inputs(TunnelProgram program, int x, int y, int z, int cells) {
        double[] p = program.parameters();
        int width = cells + 1;
        int stride = 4 + 2 * (2 * width + TunnelProgram.CELLS + 1);
        int[] data = new int[HEADER + FIELDS * stride];
        for (int i = 0; i < 14; i++) {
            if (i != 3 && !(Math.abs(p[i]) <= 1024)) return null;
            data[i] = bits(p[i]);
        }
        if (!program.room() && (!(p[2] > 0 && p[2] <= 1 && p[4] >= 0.005 && p[5] > 0 && p[6] >= p[5])
                || p[11] != 0 && !(p[8] > 0 && p[9] >= p[8])
                || p[64] != 0 && !(Math.abs(p[3]) <= 2))) return null;
        double maxWarp = 0;
        for (int field = 0; field < FIELDS; field++) {
            int at = 16 + 8 * field;
            if (p[at] == 0) continue;
            int base = HEADER + field * stride;
            data[base] = (int) Double.doubleToRawLongBits(p[at + 7]);
            data[base + 1] = 1;
            if (field < 3) {
                double dx = p[at + 1] * p[at + 3] * p[at + 6] * p[0];
                double dy = p[at + 2] * p[at + 3] * p[at + 6] * p[0] * p[1];
                maxWarp = Math.max(maxWarp, Math.max(Math.abs(dx), Math.abs(dy)));
                if (!(maxWarp <= 0.35)) return null;
                data[base + 2] = bits(dx);
                data[base + 3] = bits(dy);
            }
            // Preserve the transform order from CNG and split before conversion to float.
            int cursor = base + 4;
            for (int axis = 0; axis < 3; axis++) {
                int origin = axis == 0 ? x : axis == 1 ? y : z;
                double scale = p[at + (axis == 1 ? 2 : 1)];
                double offset = axis == 0 ? p[at + 4] : axis == 1 ? 0D : p[at + 5];
                int count = axis == 1 ? TunnelProgram.CELLS + 1 : width;
                for (int i = 0; i < count; i++) {
                    double w = (origin + 4D * i) * scale * p[at + 3];
                    double value = (w + offset) * p[at + 6];
                    if (!(Math.abs(value) < 0x1p24 && Math.abs(w * p[at + 6]) < 0x1p24)) return null;
                    cursor = AppleMetal.split(data, cursor, value);
                }
            }
        }
        // Negative stride selects the room passes without changing the JNI buffer layout.
        data[14] = program.room() ? -stride : stride;
        data[15] = bits(maxWarp);
        return data;
    }

    private static int bits(double value) {
        return Float.floatToRawIntBits((float) value);
    }
}
