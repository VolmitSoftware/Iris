// simplex() and simplex3() come from the shoreline and tunnel programs.
// The host validates the axis indices and dependencies before publication.
// Arithmetic order, including each scale and offset, matches JavaScalarBackend.
kernel void irisDensity(global const double *data, global double *out, uint2 config) {
    uint i = get_global_id(0), terms = config.x, count = config.y;
    global const double *xs = data + 8 * terms;
    double3 xyz = (double3)(xs[i], xs[count + i], xs[2 * count + i]);
    double v[24];
    for (uint j = 0; j < terms; j++) {
        global const double *p = data + 8 * j;
        uint code = (uint)as_ulong(p[7]);
        double3 pt = (double3)(xyz[(code >> 2) & 3], xyz[(code >> 4) & 3], xyz[(code >> 6) & 3]);
        int volume = (code & 3) == 3;
        if (code & (31u << 8)) {
            pt.x += v[((code >> 8) & 31) - 1] * p[5];
            pt.y += v[((code >> 13) & 31) - 1] * p[5];
            if (volume) pt.z += v[((code >> 18) & 31) - 1] * p[5];
        }
        pt *= p[1];
        double value = volume
            ? simplex3(as_ulong(p[0]), (pt + (double3)(p[2], 0, p[3])) * p[4])
            : simplex(as_ulong(p[0]), (pt.x + p[2]) * p[4], (pt.y + p[3]) * p[4]);
        v[j] = p[6] == 1.0 ? value : (value + 1.0) * p[6] - 1.0;
    }
    out[i] = v[terms - 1];
}
