package art.arcane.iris.generation.hydrology.grid;

/** One work item per vertical column in each populated section. The palette comes from this chunk. */
final class SurfaceKernel {
    private SurfaceKernel() {}

    static final String SOURCE = """
            __kernel void surfaces(__global const ushort *data, __global int *out, int4 layout) {
                int i = get_global_id(0);
                int start = layout.x + ((i >> 8) << 12) + (i & 255);
                int firstY = (i >> 8) << 4;
                // An out-of-range id means the source changed. Ask Java to inspect that column.
                uint result = 0;
                uint above = 0;
                if (firstY + 16 < layout.y) {
                    uint id = data[start + 4096];
                    if (id >= layout.x) result |= 65536u;
                    else above = data[id];
                }
                for (int y = min(15, layout.y - firstY - 1); y >= 0; --y) {
                    uint id = data[start + y * 256];
                    if (id >= layout.x) { result |= 65536u; break; }
                    uint state = data[id];
                    if ((state & 2u) || ((state & 4u) && firstY + y == 0)) result |= 65536u;
                    else if ((state & 5u) == 5u && !(above & 1u))
                        result |= 1u << y;
                    above = state;
                }
                out[i] = result;
            }
            """;
}
