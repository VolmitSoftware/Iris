// Each 10-double header describes one column. Its four offsets point to the first
// required lattice plane for each corner. Corners may come from different biomes.
#pragma OPENCL FP_CONTRACT OFF
#pragma OPENCL EXTENSION cl_khr_fp64 : enable
double3 between(double3 a, double3 b, double t) {
    return a + (b - a) * t;
}
double3 plane(__global const double *data, int4 p, double dx, double dz) {
    double3 north = between(vload3(0, data+p.x), vload3(0, data+p.y), dx);
    double3 south = between(vload3(0, data+p.z), vload3(0, data+p.w), dx);
    return between(north, south, dz);
}
__kernel void volume(__global const double *data, __global uint *out, int4 limits) {
    int i = get_global_id(0);
    int column = i / limits.x;
    __global const double *h = data + column * 10;
    int lo = (int)h[0], hi = (int)h[1];
    int y0 = (lo & ~3) + (i % limits.x) * 32;
    out[limits.z + i] = 0;
    if (y0 > hi) { out[i] = 0; return; }
    int4 p = convert_int4(vload4(0,h+6)) + (i % limits.x) * 24;
    int bands = min(8, (hi-y0)/4+1);
    if (any(p < 0) || any(p > limits.y - 3*(bands+1))) {
        out[i] = 0;
        out[limits.z + i] = 1;
        return;
    }
    double3 a = plane(data,p,h[4],h[5]);
    uint bits = 0;
    for (int band = 0; band < bands; ++band) {
        p += 3;
        double3 b = plane(data,p,h[4],h[5]);
        for (int q = 0; q < 4; ++q) {
            int y = y0 + 4*band + q;
            if (y < lo || y > hi) continue;
            double3 s = between(a,b,q*0.25);
            double ridge = h[3] > 0.0 ? fmax(0.0, 1.0 - fabs(s.y)/h[3]) : 0.0;
            double v = h[2]+0.5-y + s.x - s.z*ridge*ridge;
            if (!isfinite(v) || fabs(v) < 1e-8) out[limits.z + i] = 1;
            if (v >= 0.0) bits |= 1u << (4*band+q);
        }
        a = b;
    }
    out[i] = bits;
}
