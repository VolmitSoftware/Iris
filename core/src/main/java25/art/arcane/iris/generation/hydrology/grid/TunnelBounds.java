package art.arcane.iris.generation.hydrology.grid;

/**
 * Conservative tunnel rejection for devices without double precision. The CPU supplies the
 * unwarped coordinates of three axes, not a volume of noise. Keep 30 fractional bits through
 * skew and floor, since reducing the far noise offsets to float can move an entire cell.
 * Only the small displacements from the simplex corners use float. No positive decision is
 * used as a tunnel mask. Unwarped rooms also have a lower bound. Both bounds must agree
 * for every block of a room cell before its mask can replace the scalar calculation.
 */
final class TunnelBounds {
    private static final int FIELDS = 7;
    private static final int HEADER = 8;
    private static final int FRACTION = 1 << 30;

    private TunnelBounds() {
    }

    static long[] axes(double[] p, int x, int y, int z, int side) {
        int stride = 3 + 3 * side;
        long[] data = new long[HEADER + FIELDS * stride];
        data[0] = bits(p[3]); // coverage threshold, negative infinity for full coverage
        data[1] = bits(p[6]);
        data[2] = bits(p[11] == 0 ? p[6] : p[9]);
        data[3] = bits(p[2]); // minimum squared slope
        data[4] = p[0] == 0 ? 0 : 1;
        if (p[14] != 0) {
            data[5] = p[24] == 0 ? 1 : 2;
            data[6] = bits(p[1]); // Weight of the optional detail field.
        } else if (!(p[6] >= 0 && p[6] <= 1024 && Math.abs(p[9]) <= 1024 && p[2] >= 0 && p[2] <= 1
                && Math.abs(p[0]) <= 256 && Math.abs(p[1]) <= 16)) {
            return null;
        }
        for (int field = 0; field < FIELDS; field++) {
            int at = 16 + field * 8;
            if (p[at] == 0) {
                continue;
            }
            int base = HEADER + field * stride;
            data[base] = Double.doubleToRawLongBits(p[at + 7]);
            double horizontal = p[at + 1] * p[at + 3] * p[at + 6];
            double vertical = p[at + 2] * p[at + 3] * p[at + 6];
            double dx = horizontal * p[0];
            double dy = vertical * p[0] * p[1];
            if (field < 3 && !(Math.abs(dx) <= 0.35 && Math.abs(dy) <= 0.35)) {
                return null;
            }
            data[base + 1] = bits(dx);
            data[base + 2] = bits(dy);
            for (int axis = 0; axis < 3; axis++) {
                int origin = axis == 0 ? x : axis == 1 ? y : z;
                double scale = p[at + (axis == 1 ? 2 : 1)];
                double offset = axis == 0 ? p[at + 4] : axis == 1 ? 0D : p[at + 5];
                for (int i = 0; i < (axis == 1 ? 33 : side); i++) {
                    double w = (origin + 4D * i) * scale * p[at + 3];
                    double value = (w + offset) * p[at + 6];
                    if (!(Math.abs(value) < 0x1p24 && Math.abs(w * p[at + 6]) < 0x1p24)) {
                        return null;
                    }
                    data[base + 3 + axis * side + i] = Math.round(value * FRACTION);
                }
            }
        }
        return data;
    }

    private static long bits(double value) {
        return Float.floatToRawIntBits((float) value);
    }

    static final String SOURCE = TunnelKernels.GRADIENTS + """
            // Only the low 17 bits of the cubic hash contribute to the gradient.
            float boundCorner(uint seed, uint3 h, float3 d) {
                uint hash = seed ^ h.x ^ h.y ^ h.z;
                hash = hash * hash * hash * 60493U;
                int4 g = gradients[(hash ^ (hash >> 13)) & 15U];
                float t = fmax(0.0f, 0.6f - d.x*d.x - d.y*d.y - d.z*d.z);
                t *= t;
                return (t*t) * (d.x*g.x + d.y*g.y + d.z*g.z);
            }

            #define PARAM(i) as_float((uint)p[i])
            // Infinity means the simplex branch could differ. Never reject on that value.
            float boundLeaf(__global const long *p, int field, int3 index, int side, float3 warp) {
                p += 8 + field*(3+3*side);
                long3 v = (long3)(p[3+index.x], p[3+side+index.y], p[3+side*2+index.z]);
                float3 amount = (float3)(PARAM(1),PARAM(2),PARAM(1));
                v += convert_long3_rte(warp * amount * 0x1p30f);
                long3 skew = v*3L + (v.x+v.y+v.z);
                // A positive multiple of three makes truncation here identical to floor.
                int3 cell = (convert_int3(skew >> 30) + 3*67108864)/3 - 67108864;
                float3 r = convert_float3(skew - convert_long3(cell)*3221225472L) * (0x1p-30f/3.0f);
                // A direct leaf is within 0.0001 after conversion, arithmetic and summation.
                // A warp multiplies this error by <= 0.35 per axis. Guard skew floor and
                // coordinate ordering by 0.0005, including ties on the simplex diagonals.
                if (any(r < 0.0005f) || any(r > 0.9995f) || any(fabs(r-r.yzx) < 0.0005f)) return INFINITY;
                float3 d = r - (r.x+r.y+r.z)*(1.0f/6.0f);
                int xy = d.x < d.y, yz = d.y < d.z, xz = d.x < d.z;
                int a = !(xy || xz), b = xy && !yz;
                int c = !(xy && xz), e = xy || !yz;
                int3 m = (int3)(a, b, !(a || b)), n = (int3)(c, e, !(c && e));
                const uint3 prime = (uint3)(1619U,31337U,6971U);
                uint3 h = convert_uint3(cell) * prime;
                uint seed = (uint)p[0];
                float n0 = boundCorner(seed,h,d);
                float n1 = boundCorner(seed,h+convert_uint3(m)*prime,d-convert_float3(m)+(1.0f/6.0f));
                float n2 = boundCorner(seed,h+convert_uint3(n)*prime,d-convert_float3(n)+(1.0f/3.0f));
                float n3 = boundCorner(seed,h+prime,d-0.5f);
                return 32.0f*(n0+n1+n2+n3);
            }

            __kernel void tunnelFields(__global const long *p, __global float4 *out, int4 origin) {
                int i = get_global_id(0), side = origin.w;
                int3 pos = (int3)((i/side)%side,i/(side*side),i%side);
                float3 w = 0.0f;
                if (p[5]) {
                    float room = boundLeaf(p,0,pos,side,w);
                    if (p[5] == 2) {
                        float detail = boundLeaf(p,1,pos,side,w);
                        room = isfinite(detail) ? (room + detail*PARAM(6))/(1.0f+PARAM(6)) : INFINITY;
                    }
                    out[i] = (float4)(room,0.0f,0.0f,0.0f);
                    return;
                }
                if (p[4]) {
                    w = (float3)(boundLeaf(p,3,pos,side,0.0f),boundLeaf(p,4,pos,side,0.0f),boundLeaf(p,5,pos,side,0.0f));
                }
                float4 fields = INFINITY;
                if (all(isfinite(w))) {
                    fields.xyz = (float3)(boundLeaf(p,0,pos,side,w),boundLeaf(p,1,pos,side,w),boundLeaf(p,2,pos,side,w));
                }
                if (isfinite(PARAM(0))) fields.w = boundLeaf(p,6,pos,side,0.0f);
                out[i] = fields;
            }

            __kernel void tunnelBlocks(__global const long *p, __global const float4 *points, __global uchar *out) {
                int i = get_global_id(0);
                int cells = get_global_size(0) == 32768 ? 32 : 128;
                int side = cells+1, layer = side*side;
                int at = (i/(cells*cells))*layer + ((i/cells)%cells)*side + i%cells;
                if (p[5]) {
                    __global ulong *masks = (__global ulong *)out;
                    __global uchar *gate = out + get_global_size(0)*8;
                    masks[i] = 0UL;
                    gate[i] = 3;
                    float v[8], low = INFINITY, high = -INFINITY;
                    for (int k=0; k<8; ++k) {
                        float value = points[at + (k&1) + ((k>>1)&1)*side + (k>>2)*layer].x;
                        if (!isfinite(value)) return;
                        v[k] = value;
                        low = fmin(low,value);
                        high = fmax(high,value);
                    }
                    // Convex blends do not amplify the direct leaf error. Include
                    // rounding in the detail weight, threshold and interpolation.
                    float epsilon = 0.00025f, threshold = PARAM(3);
                    if (high < threshold-epsilon) { gate[i]=0; return; }
                    if (low > threshold+epsilon) { masks[i]=~0UL; gate[i]=1; return; }
                    ulong mask = 0UL;
                    for (int bit=0; bit<64; ++bit) {
                        float z=(bit&3)*0.25f, x=((bit>>2)&3)*0.25f, y=(bit>>4)*0.25f;
                        float a=mix(mix(v[0],v[1],z),mix(v[2],v[3],z),x);
                        float b=mix(mix(v[4],v[5],z),mix(v[6],v[7],z),x);
                        float d=mix(a,b,y)-threshold;
                        if (fabs(d) <= epsilon) return;
                        if (d > 0.0f) mask |= 1UL << bit;
                    }
                    gate[i] = mask != 0;
                    masks[i] = mask;
                    return;
                }
                float3 low = INFINITY, high = -INFINITY, dx = 0.0f, dy = 0.0f, dz = 0.0f;
                float coverage = -INFINITY;
                for (int k=0; k<8; k++) {
                    float4 f = points[at + (k&1) + ((k>>1)&1)*side + (k>>2)*layer];
                    coverage = fmax(coverage,f.w);
                    low = fmin(low,f.xyz);
                    high = fmax(high,f.xyz);
                    dx += (k&2) ? f.xyz : -f.xyz;
                    dy += (k&4) ? f.xyz : -f.xyz;
                    dz += (k&1) ? f.xyz : -f.xyz;
                }
                if (coverage + 0.001f < PARAM(0)) {
                    out[i] = 0;
                    return;
                }
                // With fixed corners each of the four contributions 32*t^4*(g.d)
                // has gradient norm < 9. At 0.00004 input error per axis, allow
                // 0.008 for the warped value, and 8/16 of that for its cell slopes.
                float3 d = fmax(0.0f,fmax(low,-high)-0.008f);
                dx = fabs(dx)*0.0625f + 0.0041f;
                dy = fabs(dy)*0.0625f + 0.0041f;
                dz = fabs(dz)*0.0625f + 0.0041f;
                float r = PARAM(1), h = PARAM(2);
                float3 reach = fmax((dx*dx+dz*dz)*r*r + dy*dy*h*h, PARAM(3)*r*r);
                int3 possible = !isfinite(high) | (d*d <= reach*1.0001f+1e-6f);
                out[i] = (possible.x + possible.y + possible.z <= -2);
            }
            """;
}
