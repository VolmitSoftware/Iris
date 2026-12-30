// Same-profile interior, 256 base height, fluid at 0. The caller checks every cell's four anchors.
// Each invocation packs 32 blocks into a word. The high bit requests the Java reference near a tie.
#pragma OPENCL FP_CONTRACT OFF
#pragma OPENCL EXTENSION cl_khr_fp64 : enable
double2 vertex(double d,int y) {
    if (y == 0) return (double2)(0,0);
    double land = y < 104 ? 0.0 : 0.5 + clamp((d+y-256.0)/128.0,-1.0,1.0)/2.0;
    double rift = y > 152 ? 1.0 : 1.0-0.5*sqrt(clamp((128.0-d-y)/128.0,0.0,1.0));
    return (double2)(128.0*(land*2.0-1.0),32.0*(rift*2.0-1.0));
}
double2 blend2(double2 a,double2 b,double t) {
    return a + (b-a)*t;
}
double2 plane(__global const double *p, int y, int stride, double x, double z) {
    double2 n = blend2(vertex(p[0],y), vertex(p[97],y), x);
    double2 s = blend2(vertex(p[stride],y), vertex(p[stride+97],y), x);
    return blend2(n,s,z);
}
__kernel void occupancy(__global const double *src, __global ulong *out, int4 grid) {
    int i = get_global_id(0);
    int side = grid.z;
    int x = (i/13)%side, z = (i/13)/side, first = (i%13)*32;
    int stride = ((side/4)+1)*97;
    int start = (z/4)*stride + (x/4)*97 + first/4;
    double dx = (x&3)*0.25, dz = (z&3)*0.25;
    double2 lower = plane(src+start, first, stride, dx, dz);
    ulong bits = 0;
    for (int band=0; band<8; band++) {
        int origin = first + band * 4;
        double2 upper = origin==384 ? lower : plane(src+start+band+1,origin+4,stride,dx,dz);
        for(int dy=0;dy<4;dy++) {
            int y = origin + dy;
            if (y>384) break;
            double2 sample = blend2(lower,upper,dy*0.25);
            double ridge = fmax(0.0,1.0-fabs(sample.y)/32.0);
            double depth = y < 4 ? y*32.0 : 128.0;
            double value = 256.5 - y + sample.x - depth*ridge*ridge;
            if (!isfinite(value) || fabs(value)<0.000001) bits |= (1UL<<63);
            if (value>=0.0) bits |= 1UL << (band*4+dy);
        }
        lower = upper;
        if (origin==384) break;
    }
    out[i]=bits;
}
