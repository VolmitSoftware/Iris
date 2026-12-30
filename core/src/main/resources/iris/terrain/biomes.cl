// One workgroup per mixed quart cell. The 64 blocks share eight displaced corners.
// Arithmetic wraps modulo 2^64, including the signed-to-unsigned coordinate conversion.
#ifdef __METAL_VERSION__
#include <metal_stdlib>
using namespace metal;
#define IRIS_LOCAL threadgroup
#define IRIS_SYNC threadgroup_barrier(mem_flags::mem_threadgroup)
#else
#define IRIS_LOCAL __local
#define IRIS_SYNC barrier(CLK_LOCAL_MEM_FENCE)
#endif

inline ulong irisZoomNext(ulong s, ulong add) {
    return s * (s * 6364136223846793005UL + 1442695040888963407UL) + add;
}

inline int irisShift(ulong s) {
    return ((int)((s >> 24) & 1023UL) - 512) * 9;
}

#ifdef __METAL_VERSION__
kernel void irisBiomes(device const int *cells [[buffer(0)]], device uchar *choices [[buffer(1)]],
                       constant uint2 &seed [[buffer(2)]], uint cell [[threadgroup_position_in_grid]],
                       uint lane [[thread_index_in_threadgroup]]) {
#else
__kernel void irisBiomes(__global const int *cells, __global uchar *choices, uint2 seed) {
    uint cell = get_group_id(0), lane = get_local_id(0);
#endif
    IRIS_LOCAL int shifts[24];
    if (lane < 8) {
        ulong zoom = (ulong)seed.x | ((ulong)seed.y << 32);
        ulong x = (ulong)cells[3 * cell] + (lane >> 2);
        ulong y = (ulong)cells[3 * cell + 1] + ((lane >> 1) & 1);
        ulong z = (ulong)cells[3 * cell + 2] + (lane & 1);
        ulong s = irisZoomNext(irisZoomNext(irisZoomNext(zoom, x), y), z);
        s = irisZoomNext(irisZoomNext(irisZoomNext(s, x), y), z);
        shifts[lane] = irisShift(s) - (int)(lane >> 2) * 10240;
        s = irisZoomNext(s, zoom);
        shifts[lane+8] = irisShift(s) - (int)((lane >> 1) & 1) * 10240;
        shifts[lane+16] = irisShift(irisZoomNext(s, zoom)) - (int)(lane & 1) * 10240;
    }
    IRIS_SYNC;
    // 1/4 and 0.9/1024 are integral at scale 10240. Even the sum of three
    // maximum squares fits a signed int. Different sums are at least 1/10240^2
    // apart, well above double rounding. Leave exact ties to the host.
    int x = (int)(lane >> 4) * 2560;
    int y = (int)(lane & 3) * 2560;
    int z = (int)((lane >> 2) & 3) * 2560;
    int best = 2147483647;
    uchar choice = 8;
    for (int c = 0; c < 8; c++) {
        int dx = x + shifts[c], dy = y + shifts[c + 8], dz = z + shifts[c + 16];
        int d = dx*dx + dy*dy + dz*dz;
        if (d < best) {best = d; choice = (uchar)c;}
        else if (d == best) choice = 8;
    }
    choices[cell * 64 + lane] = choice;
}
