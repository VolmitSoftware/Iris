package art.arcane.iris.generation.hydrology.grid;

/** Conservative bounds on pond-to-river distance. Works on single-precision GPUs too. */
final class BankKernel {
    private BankKernel() {
    }

    static final String SOURCE = """
            // Every segment lies inside its box and contains both endpoints. The distance
            // to the box is therefore a lower bound, and the nearer endpoint gives an upper
            // bound. Expand both by 1/16 block. With coordinates bounded by 4096, differences
            // are at most 8192 and the two-dimensional norm is below 11600. The margin
            // covers input conversion, subtraction, two products, addition and square root.
            float boxMin(float2 a, float2 b) {
                float2 d = fmax(0.0f, fmax(fmin(a,b), -fmax(a,b)));
                return sqrt(d.x*d.x + d.y*d.y) - 0.0625f;
            }
            __kernel void riverBanks(__global const float *data, __global int *out, int4 grid) {
                int samples = grid.x, runs = grid.y, shore = grid.z;
                int tid = get_global_id(0);
                int sample = tid % samples, run = tid / samples;
                float2 point = vload2(sample, data);
                __global const float *box = data + 2*samples + 8*run;
                float2 gap = fmax(vload2(2,box)-point, point-vload2(3,box));
                float outer = box[2] + fmax(box[3], (float)shore) + 0.0625f;
                if (fmax(gap.x,gap.y) > outer) {
                    out[sample*runs+run] = 0;
                    return;
                }
                int2 range = convert_int2(vload2(0,box));
                __global const float *segments = data + 2*samples + 8*runs;
                // A candidate can only lose to a segment of this same reach and stretch.
                // Track separate upper bounds for water, dry bank, contour and nearest edge.
                float wet = INFINITY, dry = INFINITY, bank = INFINITY, edge = INFINITY;
                int mask = 0;
                for (int i = range.x; i < range.y; i++) {
                    __global const float *s = segments + i*9;
                    float2 a = vload2(0,s) - point, b = vload2(1,s) - point;
                    float lo = boxMin(a,b);
                    if (lo > s[5] + fmax(s[8],(float)shore)) continue;
                    mask |= 1 << (i-range.x);
                    float hi = sqrt(fmin(a.x*a.x+a.y*a.y,b.x*b.x+b.y*b.y)) + 0.0625f;
                    if (hi < s[4]) wet = fmin(wet, hi);
                    if (hi < fmin(s[6],s[4]) + s[8]) {
                        bank = fmin(bank, hi);
                        if (lo > s[5]) dry = fmin(dry, hi);
                    }
                    if (hi < s[4] + s[8]) edge = fmin(edge, hi-s[6]);
                }
                if (mask && isfinite(edge)) {
                    for (int i = range.x; i < range.y; i++) {
                        int bit = 1 << (i-range.x);
                        if (!(mask & bit)) continue;
                        __global const float *s = segments + i*9;
                        float2 a = vload2(0,s) - point, b = vload2(1,s) - point;
                        float lo = boxMin(a,b);
                        if (lo <= fmin(wet,s[5]) || lo <= fmin(bank,s[7]+s[8]) || lo-s[7] <= edge) continue;
                        if (lo <= fmin(dry,s[7]+s[8])) {
                            float hi = sqrt(fmin(a.x*a.x+a.y*a.y,b.x*b.x+b.y*b.y)) + 0.0625f;
                            if (hi >= s[4]) continue;
                        }
                        mask &= ~bit;
                    }
                }
                out[sample*runs+run] = mask;
            }
            """;
}
