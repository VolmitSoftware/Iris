#include <metal_stdlib>
using namespace metal;

// Each axis comes from the same ordered FP64 transforms as the Java generator.
// Keep large world coordinates in integers. Only the sub-cell distances use FP32.
struct Axis { int whole; float fraction; };
constant int3 gradient[16] = {
    int3(1,1,0), int3(-1,1,0), int3(1,-1,0), int3(-1,-1,0),
    int3(1,0,1), int3(-1,0,1), int3(1,0,-1), int3(-1,0,-1),
    int3(0,1,1), int3(0,-1,1), int3(0,1,-1), int3(0,-1,-1),
    int3(1,1,0), int3(0,-1,1), int3(-1,1,0), int3(0,-1,-1)
};

inline float corner(uint seed, int3 lattice, float3 d) {
    // FastNoiseDouble only observes the low 17 product bits for this gradient.
    uint3 h = uint3(lattice) * uint3(1619u,31337u,6971u);
    uint v = seed ^ h.x ^ h.y ^ h.z;
    v = v * v * v * 60493u;
    float3 g = float3(gradient[(v ^ (v >> 13)) & 15u]);
    float t = max(0.0f,0.6f - d.x*d.x - d.y*d.y - d.z*d.z);
    t *= t;
    return (t*t)*(d.x*g.x + d.y*g.y + d.z*g.z);
}

kernel void irisNoise(device const Axis *axes [[buffer(0)]],
                      device float *result [[buffer(1)]],
                      constant uint2 &config [[buffer(2)]],
                      uint i [[thread_position_in_grid]]) {
    uint width = config.x;
    uint seed = config.y;
    uint point = i/97u;
    uint channel = point/(width*width);
    device const Axis *a = axes + channel*(2*width+97);
    Axis x = a[point%width], y = a[width+i%97], z = a[width+97+(point/width)%width];
    int3 whole = int3(x.whole,y.whole,z.whole);
    float3 f = float3(x.fraction,y.fraction,z.fraction);
    int sum = whole.x + whole.y + whole.z;
    int shift = sum/3;
    float3 skew = f + (float(sum - shift*3) + f.x + f.y + f.z)/3.0f;
    int3 cell = whole + shift + int3(floor(skew));
    int unskew = cell.x + cell.y + cell.z;
    float3 d = f + float3((whole-cell)*6 + unskew) / 6.0f;

    // A rounded lattice choice or a near-tie can change the hashed corner.
    // Mark that point for the original double sampler before using the graph.
    if (any(abs(skew-round(skew)) < 0.000004f) ||
        any(abs(d.xyz-d.yzx) < 0.000004f)) {
        result[i] = as_type<float>(0x7fc00000u);
        return;
    }
    bool xy = d.x < d.y, yz = d.y < d.z, xz = d.x < d.z;
    int first = !(xy || xz), second = xy && !yz;
    int third = !(xy && xz), fourth = xy || !yz;
    int3 m = int3(first,second,!(first || second));
    int3 n = int3(third,fourth,!(third && fourth));
    float v0 = corner(seed,cell,d);
    float v1 = corner(seed,cell+m,d-float3(m)+1.0f/6.0f);
    float v2 = corner(seed,cell+n,d-float3(n)+1.0f/3.0f);
    float v3 = corner(seed,cell+1,d-0.5f);
    result[i] = 0.5f + 16.0f*(v0+v1+v2+v3);
}

inline float2 anchorValue(float d, int y) {
    if (y==0) return float2(0);
    float land = y<104 ? 0.0f : 0.5f + clamp((d+float(y)-256.0f)/128.0f,-1.0f,1.0f)*0.5f;
    float crack = y>152 ? 1.0f : 1.0f - 0.5f*sqrt(clamp((128.0f-d-float(y))/128.0f,0.0f,1.0f));
    return float2(128.0f*(land*2-1),32.0f*(crack*2-1));
}

inline float2 blend(float2 a,float2 b,float t) { return a + (b-a)*t; }

inline float2 plane(device const float *d, int y, int stride, float dx, float dz) {
    float2 north = blend(anchorValue(d[0],y),anchorValue(d[97],y),dx);
    float2 south = blend(anchorValue(d[stride],y),anchorValue(d[stride+97],y),dx);
    return blend(north,south,dz);
}

// 13 words per column cover Y 0 through 384 inclusive. The high bit defers
// the entire column to Iris. This matches MaskTile's little-endian long layout.
kernel void irisMasks(device const float *distances [[buffer(0)]],
                      device uint2 *out [[buffer(1)]],
                      constant uint2 &config [[buffer(2)]],
                      uint i [[thread_position_in_grid]]) {
    int side = int(config.x);
    int x = (i/13)%side, z = (i/13)/side, startY = (i%13)*32;
    int stride = (side/4+1)*97;
    int base = (z/4)*stride + (x/4)*97 + startY/4;
    float dx = float(x&3)*0.25f, dz = float(z&3)*0.25f;
    float2 lower = plane(distances+base,startY,stride,dx,dz);
    uint bits=0, flag=0;
    for (int step=0; step<8; step++) {
        int y0=startY+step*4;
        float2 upper=y0==384 ? lower : plane(distances+base+step+1,y0+4,stride,dx,dz);
        for (int dy=0;dy<4;dy++) {
            int y=y0+dy;
            if (y>384) break;
            float2 v=blend(lower,upper,float(dy)*0.25f);
            float ridge=max(0.0f,1.0f-abs(v.y)/32.0f);
            float depth=y<4 ? float(y)*32.0f : 128.0f;
            float value=256.5f-float(y)+v.x-depth*ridge*ridge;
            if (!isfinite(value) || abs(value)<0.025f) flag=0x80000000u;
            if (value>=0.0f) bits |= 1u << uint(step*4+dy);
        }
        lower=upper;
        if (y0==384) break;
    }
    out[i]=uint2(bits,flag);
}
