// The shared Axis and corner definitions are in end.metal. TunnelProgram supplies
// nine independently seeded simplex leaves. The axes have already passed through
// the pack's scale, offset and frequency transforms in Java double precision.
struct TunnelPoint {
    float4 sheets;  // three signed sheets and the presence field
    float4 detail;  // signed width, independent height, unused, unused
};

inline float tunnelNoise(device const int *leaf, uint3 pos, uint width, float3 warp) {
    device const Axis *a = reinterpret_cast<device const Axis *>(leaf+4);
    Axis x=a[pos.x], y=a[width+pos.y], z=a[width+33+pos.z];
    int3 whole(x.whole,y.whole,z.whole);
    float3 amount=as_type<float3>(int3(leaf[2],leaf[3],leaf[2]));
    float3 f=float3(x.fraction,y.fraction,z.fraction) + warp*amount;
    int sum=whole.x+whole.y+whole.z, shift=sum/3;
    float3 skew=f+(float(sum-shift*3)+f.x+f.y+f.z)/3.0f;
    int3 cell=whole+shift+int3(floor(skew));
    float3 d=f+float3((whole-cell)*6+cell.x+cell.y+cell.z)/6.0f;
    // A different simplex or corner permutation would invalidate the error bound.
    if (any(abs(skew-round(skew))<0.00003f) || any(abs(d-d.yzx)<0.00003f))
        return as_type<float>(0x7fc00000u);
    bool xy=d.x<d.y, yz=d.y<d.z, xz=d.x<d.z;
    int first=!(xy||xz), second=xy&&!yz, third=!(xy&&xz), fourth=xy||!yz;
    int3 m(first,second,!(first||second)), n(third,fourth,!(third&&fourth));
    uint seed=uint(leaf[0]);
    float v0=corner(seed,cell,d);
    float v1=corner(seed,cell+m,d-float3(m)+1.0f/6.0f);
    float v2=corner(seed,cell+n,d-float3(n)+1.0f/3.0f);
    float v3=corner(seed,cell+1,d-0.5f);
    return 32.0f*(v0+v1+v2+v3);
}

kernel void irisTunnelFields(device const int *data [[buffer(0)]],
                             device TunnelPoint *points [[buffer(1)]],
                             constant uint &cells [[buffer(3)]],
                             uint i [[thread_position_in_grid]]) {
    uint width=cells+1, stride=uint(abs(data[14]));
    uint3 pos((i/width)%width,i/(width*width),i%width);
    device const float *p=reinterpret_cast<device const float *>(data);
    device const int *leaf=data+16;
    if (data[14] < 0) {
        float room=tunnelNoise(leaf,pos,width,0);
        if (leaf[stride+1]) {
            float detail=tunnelNoise(leaf+stride,pos,width,0);
            room=(room+detail*p[1])/(1.0f+p[1]);
        }
        points[i].sheets=float4(room,0,0,0);
        return;
    }
    float3 warp=0;
    if (p[0]!=0) {
        warp.x=tunnelNoise(leaf+3*stride,pos,width,0);
        warp.y=tunnelNoise(leaf+4*stride,pos,width,0);
        warp.z=tunnelNoise(leaf+5*stride,pos,width,0);
    }
    float4 values=as_type<float>(0x7fc00000u);
    if (all(isfinite(warp))) {
        values.x=tunnelNoise(leaf,pos,width,warp);
        values.y=tunnelNoise(leaf+stride,pos,width,warp);
        values.z=tunnelNoise(leaf+2*stride,pos,width,warp);
    }
    values.w=leaf[6*stride+1] ? tunnelNoise(leaf+6*stride,pos,width,0) : 1.0f;
    float w=leaf[7*stride+1] ? tunnelNoise(leaf+7*stride,pos,width,0) : -0.5f;
    float h=0;
    if (leaf[8*stride+1]) {
        float t=tunnelNoise(leaf+8*stride,pos,width,0);
        h=isfinite(t) ? p[12]+(p[13]-p[12])*saturate(0.5f+t) : t;
    }
    points[i].sheets=values;
    points[i].detail=float4(w,h,0,0);
}

inline float4 tunnelAt(thread const float4 *v, float3 d) {
    float4 a=mix(v[0],v[1],d.z), b=mix(v[2],v[3],d.z);
    float4 c=mix(v[4],v[5],d.z), e=mix(v[6],v[7],d.z);
    return mix(mix(a,b,d.x),mix(c,e,d.x),d.y);
}

// Normalize TunnelCell.isNearLine by the product of the two squared reaches.
// For q=a/sqrt(aa), t=b/sqrt(bb), c=ab/sqrt(aa*bb), carve when
// q*q + t*t - 2*c*q*t + c*c < 1. The three lanes test XY, YZ and ZX together.
// Return -1 if the uncertainty interval straddles the boundary.
inline int tunnelDecision(float3 v, float3 dx, float3 dy, float3 dz, float least,
                          float r, float h, float dr, float dh, float error) {
    float3 x=dx*r, y=dy*h, z=dz*r;
    float3 reach=sqrt(max(x*x+y*y+z*z,r*r*least));
    float3 ex=abs(dx)*dr+(r+dr)*error*0.51f;
    float3 ey=abs(dy)*dh+(h+dh)*error*0.51f;
    float3 ez=abs(dz)*dr+(r+dr)*error*0.51f;
    float3 delta=max(sqrt(ex*ex+ey*ey+ez*ez),dr*sqrt(least))+reach*0.000002f;
    if (any(reach<=delta)) return -1;
    float3 q=v/reach;
    float3 dq=(error+abs(q)*delta)/(reach-delta)+0.000002f;
    bool3 near=abs(q)<=1.0f+dq;
    if (!any(near & near.yzx)) return 0;
    float3 c=(x*x.yzx+y*y.yzx+z*z.yzx)/(reach*reach.yzx);
    c=clamp(c,-sqrt(0.97f),sqrt(0.97f));
    // The normalized slope vectors have length <= 1. Bounding the changes in
    // their lengths and directions also covers the minimum-slope clamp.
    float3 du=2.0f*delta/reach;
    float3 dc=du+du.yzx+0.000003f;
    float3 t=q.yzx, dt=dq.yzx;
    float3 distance=q*q+t*t-2.0f*c*q*t+c*c-1.0f;
    float3 uncertainty=2.0f*(abs(q-c*t)*dq+abs(t-c*q)*dt+abs(c-q*t)*dc)
        +(dq+dt)*(dq+dt)+dc*dc+2.0f*dc*(abs(q)*dt+abs(t)*dq+dq*dt)
        +0.00001f*(1.0f+q*q+t*t);
    if (any(distance < -uncertainty)) return 1;
    return any((near & near.yzx) & (distance<=uncertainty)) ? -1 : 0;
}

inline void tunnelCell(device const int *data, device const TunnelPoint *points,
                       uint cells, uint i, thread uint2 &carved, thread uchar &gate) {
    uint width=cells+1, layer=width*width;
    uint first=(i/(cells*cells))*layer+((i/cells)%cells)*width+i%cells;
    device const float *p=reinterpret_cast<device const float *>(data);
    carved=uint2(0);
    gate=3; // defer the entire cell if any decision is uncertain
    float4 v[8], details[8];
    float4 lo=INFINITY, hi=-INFINITY;
    for (uint j=0;j<8;++j) {
        uint idx=first+(j&1)+((j>>1)&1)*width+(j>>2)*layer;
        v[j]=points[idx].sheets;
        if (!all(isfinite(v[j]))) return;
        lo=min(lo,v[j]);
        hi=max(hi,v[j]);
    }
    if (data[14] < 0) {
        // Unwarped simplex, a convex blend of up to two fields, then trilinear
        // interpolation. Leave the whole cell to Java near the room threshold.
        const float tolerance=0.00005f;
        if (hi.x < p[2]-tolerance) { gate=0; return; }
        if (lo.x > p[2]+tolerance) {
            gate=1;
            carved=uint2(0xffffffffu);
            return;
        }
        uint2 room=0;
        for (uint bit=0;bit<64;++bit) {
            float3 pos=float3((bit>>2)&3,bit>>4,bit&3)*0.25f;
            float level=tunnelAt(v,pos).x-p[2];
            if (abs(level)<=tolerance) return;
            if (level>0) room[bit>>5] |= 1u<<(bit&31);
        }
        gate=1;
        carved=room;
        return;
    }
    const float direct=0.000015f;
    if (hi.w+direct<p[3]) { gate=0; return; }
    float3 dx=((v[2]+v[3]+v[6]+v[7])-(v[0]+v[1]+v[4]+v[5])).xyz*0.0625f;
    float3 dy=((v[4]+v[5]+v[6]+v[7])-(v[0]+v[1]+v[2]+v[3])).xyz*0.0625f;
    float3 dz=((v[1]+v[3]+v[5]+v[7])-(v[0]+v[2]+v[4]+v[6])).xyz*0.0625f;
    // Each 32*t^4*(g.d) contribution has gradient norm below 9. Account
    // for all four corners, a warped input on each axis and the final lerps.
    float error=0.00002f+0.001f*p[15];
    float3 sx=abs(dx)+0.51f*error, sy=abs(dy)+0.51f*error, sz=abs(dz)+0.51f*error;
    float rmax=p[6], hmax=p[11]!=0 ? p[9] : rmax;
    float3 limit=sqrt(max((sx*sx+sz*sz)*rmax*rmax+sy*sy*hmax*hmax,p[2]*rmax*rmax))*1.00001f+error;
    bool3 near=max(lo.xyz,-hi.xyz)<=limit;
    if (!any(near & near.yzx)) { gate=0; return; }
    for (uint j=0;j<8;++j) {
        details[j]=points[first+(j&1)+((j>>1)&1)*width+(j>>2)*layer].detail;
        if (!all(isfinite(details[j]))) return;
    }
    bool ownHeight=data[16+8*data[14]+1]!=0;
    uint2 mask=0;
    for (uint bit=0;bit<64;++bit) {
        float3 pos=float3((bit>>2)&3,bit>>4,bit&3)*0.25f;
        float4 value=tunnelAt(v,pos);
        bool3 close=abs(value.xyz)<=limit;
        if (!any(close & close.yzx)) continue;
        float size=saturate((value.w-p[3])/p[4]);
        float ds=value.w-direct>=p[3]+p[4] ? 0.0f : direct/p[4];
        float2 detail=tunnelAt(details,pos).xy;
        float share=saturate(0.5f+detail.x);
        float r=mix(p[5],p[6],share)*size;
        float dr=(p[6]-p[5])*direct+ds*rmax+0.000002f*rmax;
        if (r+dr<p[7]) continue;
        if (r-dr<p[7] && !(ds==0 && size==1 && p[5]>=p[7])) return;
        float h=r, dh=dr;
        if (p[11]!=0) {
            h=(ownHeight ? 0.5f*detail.y : mix(p[8],p[9],share))*size;
            dh=(p[9]-p[8])*direct+ds*hmax+0.000002f*hmax;
            if (h+dh<p[10]) continue;
            if (h-dh<p[10] && !(ds==0 && size==1 && p[8]>=p[10])) return;
        }
        int decision=tunnelDecision(value.xyz,dx,dy,dz,p[2],r,h,dr,dh,error);
        if (decision<0) return;
        if (decision>0) mask[bit>>5] |= 1u<<(bit&31);
    }
    gate=1;
    carved=mask;
}

kernel void irisTunnelCells(device const int *data [[buffer(0)]],
                            device const TunnelPoint *points [[buffer(1)]],
                            device uint2 *out [[buffer(2)]],
                            constant uint &cells [[buffer(3)]],
                            uint i [[thread_position_in_grid]]) {
    uint2 carved;
    uchar gate;
    tunnelCell(data,points,cells,i,carved,gate);
    out[i]=carved;
    reinterpret_cast<device uchar *>(out+cells*cells*32)[i]=gate;
}

// Two 32-lane SIMD groups make one 64-cell index entry. Every lane must
// reach both barriers, including rejected cells and those deferred to Java.
kernel void irisTunnelPacket(device const int *data [[buffer(0)]],
                             device const TunnelPoint *points [[buffer(1)]],
                             device uint *packet [[buffer(2)]],
                             constant uint &cells [[buffer(3)]],
                             uint i [[thread_position_in_grid]],
                             uint lane [[thread_index_in_threadgroup]]) {
    uint2 carved;
    uchar gate;
    tunnelCell(data,points,cells,i,carved,gate);
    uint group=i>>6, groups=cells*cells/2, halfIndex=lane>>5;
    uint bit=1u<<(lane&31);
    bool nonempty=any(carved!=0);
    uint gates=simd_or((gate&1) ? bit : 0u);
    uint occupied=simd_or(nonempty ? bit : 0u);
    uint deferred=simd_or((gate&2) ? bit : 0u);

    // A counter and padding, then one offset and three 64-bit sets per group.
    // Store offsets relative to the gate bitset so Java can use them directly.
    device uint *offsets=packet+2;
    device uint *retry=offsets+groups;
    device uint *words=retry+2*groups;
    uint part=group*2+halfIndex;
    threadgroup uint counts[2];
    threadgroup uint start;
    if ((lane&31)==0) {
        retry[part]=deferred;
        words[part]=gates;
        words[part+2*groups]=occupied;
        counts[halfIndex]=popcount(occupied);
    }
    threadgroup_barrier(mem_flags::mem_threadgroup);
    if (lane==0) {
        uint n=counts[0]+counts[1];
        device atomic_uint *cursor=reinterpret_cast<device atomic_uint *>(packet);
        start=2*groups+(n ? atomic_fetch_add_explicit(cursor,n,memory_order_relaxed) : 0u);
        offsets[group]=start;
    }
    threadgroup_barrier(mem_flags::mem_threadgroup);
    if (nonempty) {
        uint prior=halfIndex*counts[0]+popcount(occupied&(bit-1u));
        reinterpret_cast<device uint2 *>(words)[start+prior]=carved;
    }
}
