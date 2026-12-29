package art.arcane.iris.generation.hydrology.grid;

/** Nearest wet segment for each reach in the halo used to settle a river's steps. */
final class ChannelKernel {
    private ChannelKernel() {
    }

    static final String SOURCE = """
            // The input starts with the offsets and segment indices of each 4 by 4 cell.
            // Follow the Java projection, including its float subtraction for the wet width.
            // Pack one-based segment indices in encounter order. Uncertain comparisons,
            // or more than three contenders, leave the whole column to Java.
            __kernel void channels(__global const int *data, __global int *out, int4 grid) {
                int pos = get_global_id(0);
                int px = pos % (4 * grid.z), pz = pos / (4 * grid.z);
                int cell = (pz >> 2) * grid.z + (px >> 2);
                double x = (double)grid.x + px, z = (double)grid.y + pz;
                int start = data[cell], end = data[cell+1];
                int result = 0, shift = 0;
                while (start < end) {
                    int group = data[grid.w + 8*data[start] + 6];
                    double nearest = INFINITY;
                    int chosen = -1, segment = -1;
                    do {
                        int index = data[start];
                        __global const int *s = data + grid.w + 8*index;
                        if (s[6] != group) break;
                        start++;
                        double ax = as_float(s[0]), az = as_float(s[1]);
                        double dx = (double)as_float(s[2]) - ax, dz = (double)as_float(s[3]) - az;
                        double length = dx*dx + dz*dz;
                        double t = length == 0.0 ? 0.0 : clamp(((x-ax)*dx + (z-az)*dz)/length, 0.0, 1.0);
                        double ox = x-(ax+t*dx), oz = z-(az+t*dz);
                        double distance = sqrt(ox*ox + oz*oz);
                        double wet = (double)as_float(s[4]) + t*(double)as_float(s[5]);
                        if (fabs(distance-wet) < 1e-7) {
                            out[pos] = -1;
                            return;
                        }
                        if (distance <= wet && (distance < nearest || (distance == nearest && s[7] < segment))) {
                            chosen = index;
                            nearest = distance;
                            segment = s[7];
                        }
                    } while (start < end);
                    if (chosen >= 0) {
                        if (shift == 30) {
                            out[pos] = -1;
                            return;
                        }
                        result |= (chosen+1) << shift;
                        shift += 10;
                    }
                }
                out[pos] = result;
            }
            """;
}
