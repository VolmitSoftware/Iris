// The palette and sections are from the live chunk. Bit 16 requests full column
// cleanup for spikes and bottom decorations that can change another block.
kernel void irisSurfaces(device const ushort *data [[buffer(0)]],
                         device uint *out [[buffer(1)]],
                         constant uint2 &config [[buffer(2)]],
                         uint i [[thread_position_in_grid]]) {
    uint first = (i >> 8) * 16;
    uint start = config.x + first * 256 + (i & 255);
    uint result = 0, above = 0;
    if (first + 16 < config.y) {
        uint id = data[start + 4096];
        if (id >= config.x) result |= 65536u;
        else above = data[id];
    }
    for (int y = min(15, int(config.y - first) - 1); y >= 0; --y) {
        uint id = data[start + y * 256];
        if (id >= config.x) { result |= 65536u; break; }
        uint state = data[id];
        if ((state & 2u) || ((state & 4u) && first + y == 0)) result |= 65536u;
        else if ((state & 5u) == 5u && !(above & 1u)) result |= 1u << y;
        above = state;
    }
    out[i] = result;
}

inline float3 tripleAt(device const float *a, int pos) {
    return float3(a[pos], a[pos+1], a[pos+2]);
}
inline float3 interpolate3(float3 a, float3 b, float t) {
    return a + (b - a) * t;
}
inline float3 volumePlane(device const float *data, int4 p, float dx, float dz) {
    float3 n = interpolate3(tripleAt(data,p.x), tripleAt(data,p.y), dx);
    float3 s = interpolate3(tripleAt(data,p.z), tripleAt(data,p.w), dx);
    return interpolate3(n, s, dz);
}

// Same header and mask layout as volume.cl. One thread produces 32 vertical bits.
kernel void irisVolume(device const float *data [[buffer(0)]],
                       device uint *out [[buffer(1)]],
                       constant uint2 &config [[buffer(2)]],
                       uint i [[thread_position_in_grid]],
                       uint count [[threads_per_grid]]) {
    device const float *h = data + (i / config.x) * 10;
    int lo = int(h[0]), hi = int(h[1]);
    int word = int(i % config.x);
    int first = (lo & ~3) + word * 32;
    uint bits = 0, uncertain = 0;
    if (first <= hi) {
        int4 p = int4(h[6],h[7],h[8],h[9]) + word * 24;
        int bands = min(8, (hi-first)/4 + 1);
        if (any(p < 0) || any(p > int(config.y) - 3*(bands+1))) {
            out[i] = 0;
            out[i+count] = 1;
            return;
        }
        float3 a = volumePlane(data,p,h[4],h[5]);
        for (int band=0; band<bands; ++band) {
            p += 3;
            float3 b = volumePlane(data,p,h[4],h[5]);
            for (int q=0; q<4; ++q) {
                int y = first + 4*band + q;
                if (y < lo || y > hi) continue;
                float3 s = interpolate3(a,b,float(q)*0.25f);
                float ridge = h[3]>0 ? max(0.0f,1.0f-abs(s.y)/h[3]) : 0.0f;
                float v = h[2]+0.5f-float(y) + s.x - s.z*ridge*ridge;
                // At most three lerps of values in [-2048,2048]. Allow 0.005
                // blocks of distance error scaled by the steepest fissure slope.
                float margin = 0.005f;
                if (h[3]>0 && abs(s.y)<h[3]+0.005f) margin += 0.01f*abs(s.z)/h[3];
                if (!isfinite(v) || abs(v) <= margin) uncertain = 1;
                if (v>=0) bits |= 1u << (4*band+q);
            }
            a = b;
        }
    }
    out[i] = bits;
    out[i+count] = uncertain;
}
