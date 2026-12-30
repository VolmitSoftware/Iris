package art.arcane.iris.generation.hydrology.grid;

/** OpenCL 1.2 double-precision counterparts of the single-octave sampler, LatticeCell and TunnelCell. */
final class TunnelKernels {
    private TunnelKernels() {
    }

    static final String GRADIENTS = """
            #pragma OPENCL FP_CONTRACT OFF
            __constant int4 gradients[16] = {
                (int4)(1,1,0,0), (int4)(-1,1,0,0), (int4)(1,-1,0,0), (int4)(-1,-1,0,0),
                (int4)(1,0,1,0), (int4)(-1,0,1,0), (int4)(1,0,-1,0), (int4)(-1,0,-1,0),
                (int4)(0,1,1,0), (int4)(0,-1,1,0), (int4)(0,1,-1,0), (int4)(0,-1,-1,0),
                (int4)(1,1,0,0), (int4)(0,-1,1,0), (int4)(-1,1,0,0), (int4)(0,-1,-1,0)
            };
            """;

    static final String SIMPLEX = GRADIENTS + """
            double sampleCorner(ulong seed, ulong3 h, double3 d) {
                ulong hash = seed ^ h.x ^ h.y ^ h.z;
                hash = hash * hash * hash * 60493UL;
                int4 g = gradients[(hash ^ (hash >> 13)) & 15UL];
                double t = fmax(0.0, 0.6 - d.x*d.x - d.y*d.y - d.z*d.z);
                t *= t;
                return (t*t) * (d.x*g.x + d.y*g.y + d.z*g.z);
            }

            double simplex3(ulong seed, double3 v) {
                const double f = 0x1.5555555555555p-2, g = 0x1.5555555555555p-3;
                double t = (v.x + v.y + v.z) * f;
                long3 ijk = convert_long3(floor(v + t));
                double3 d = v - (convert_double3(ijk) - (ijk.x + ijk.y + ijk.z) * g);
                int xy = d.x < d.y, yz = d.y < d.z, xz = d.x < d.z;
                int a = !(xy || xz), b = xy && !yz;
                int c = !(xy && xz), e = xy || !yz;
                int3 m = (int3)(a, b, !(a || b));
                int3 n = (int3)(c, e, !(c && e));
                const ulong3 primes = (ulong3)(1619UL, 31337UL, 6971UL);
                ulong3 h = convert_ulong3(ijk) * primes;
                double n0 = sampleCorner(seed, h, d);
                double n1 = sampleCorner(seed, h + convert_ulong3(m) * primes, d - convert_double3(m) + g);
                double n2 = sampleCorner(seed, h + convert_ulong3(n) * primes, d - convert_double3(n) + f);
                double n3 = sampleCorner(seed, h + primes, d - 0.5);
                return 32.0 * (n0 + n1 + n2 + n3 + 0.0);
            }

            double leaf(__global const double *params, int index, double3 point) {
                __global const double *s = params + 16 + 8 * index;
                double3 w = point * (double3)(s[1], s[2], s[1]) * s[3];
                double3 v = (w + (double3)(s[4], 0.0, s[5])) * s[6];
                ulong seed = as_ulong(s[7]);
                return simplex3(seed, v);
            }

            """;

    static final String SOURCE = SIMPLEX + """
            // Six planes of shared lattice values, including the positive face of every tile.
            #define HAS(i) (p[16+8*(i)] != 0.0)
            __kernel void tunnelFields(__global const double *p, __global double *out, int4 origin) {
                int i = get_global_id(0);
                int SIDE = origin.w, POINTS = get_global_size(0);
                double3 pos = convert_double3(origin.xyz + (int3)((i/SIDE)%SIDE, i/(SIDE*SIDE), i%SIDE) * 4);
                if (p[14] != 0.0) {
                    double room = leaf(p,0,pos);
                    if (HAS(1)) room = (room + leaf(p,1,pos)*p[1]) / (1.0+p[1]);
                    out[i] = room;
                    return;
                }
                double3 w = pos;
                if (p[0] != 0.0) {
                    w.x += leaf(p,3,pos)*p[0];
                    w.y += leaf(p,4,pos)*p[0]*p[1];
                    w.z += leaf(p,5,pos)*p[0];
                }
                out[i] = leaf(p,0,w);
                out[i+POINTS] = leaf(p,1,w);
                out[i+2*POINTS] = leaf(p,2,w);
                out[i+3*POINTS] = HAS(6) ? leaf(p,6,pos) : 1.0;
                out[i+4*POINTS] = HAS(7) ? leaf(p,7,pos) : -0.5;
                out[i+5*POINTS] = HAS(8) ? p[12] + (p[13]-p[12]) * clamp(0.5+leaf(p,8,pos),0.0,1.0) : 0.0;
            }

            // LatticeCell stores corners in Y, X, Z order. Interpolate Z first, then X, then Y.
            double8 corners(__global const double *ptr, int SIDE) {
                return (double8)(vload2(0,ptr), vload2(0,ptr+SIDE),
                                 vload2(0,ptr+SIDE*SIDE), vload2(0,ptr+SIDE*SIDE+SIDE));
            }
            double atBlock(double8 v, double dx, double dy, double dz) {
                double4 face = v.even + (v.odd - v.even) * dz;
                double2 col = face.even + (face.odd - face.even) * dx;
                return col.x + (col.y - col.x) * dy;
            }
            double3 slope(double8 v) {
                return (double3)((v.s2+v.s3+v.s6+v.s7) - (v.s0+v.s1+v.s4+v.s5),
                                 (v.s4+v.s5+v.s6+v.s7) - (v.s0+v.s1+v.s2+v.s3),
                                 (v.s1+v.s3+v.s5+v.s7) - (v.s0+v.s2+v.s4+v.s6)) * 0.0625;
            }
            double lowest(double8 v) {
                double4 a = fmin(v.even,v.odd);
                double2 b = fmin(a.even,a.odd);
                return fmin(b.x,b.y);
            }
            double2 slopes(double3 a, double3 b) {
                return (double2)(a.x*b.x + a.z*b.z, a.y*b.y);
            }
            double scaled(double2 pair, double r2, double h2) {
                return r2*pair.x + h2*pair.y;
            }
            int line(double a, double b, double aa, double bb, double ab) {
                double product = aa * bb;
                double crossing = product - ab*ab;
                if (crossing < product * 0.03) {
                    ab = copysign(sqrt(product * 0.97), ab);
                    crossing = product * 0.03;
                }
                return bb*a*a - 2.0*ab*a*b + aa*b*b < crossing;
            }
            int nearSheet(double8 v, double limit) {
                double distance = fmax(0.0, fmax(lowest(v), lowest(-v)));
                return distance*distance <= limit;
            }

            __kernel void tunnelBlocks(__global const double *p, __global const double *fields, __global ulong *out) {
                int i = get_global_id(0);
                int cells = get_global_size(0) == 32768 ? 32 : 128;
                int SIDE = cells+1, POINTS = SIDE*SIDE*33;
                int base = (i/(cells*cells))*SIDE*SIDE + ((i/cells)%cells)*SIDE + i%cells;
                __global uchar *possible = (__global uchar *)(out+get_global_size(0));
                possible[i] = 0;
                __global const double *ptr = fields + base;
                if (p[14] != 0.0) {
                    double8 room = corners(ptr,SIDE);
                    ulong mask = 0UL;
                    if (lowest(room) > p[2]) mask = ~0UL;
                    else if (-lowest(-room) > p[2]) {
                        for (int bit=0; bit<64; ++bit) {
                            double value = atBlock(room, ((bit>>2)&3)*0.25, (bit>>4)*0.25, (bit&3)*0.25);
                            if (value > p[2]) mask |= 1UL << bit;
                        }
                    }
                    possible[i] = mask != 0;
                    out[i] = mask;
                    return;
                }
                double8 cover = corners(ptr + 3*POINTS,SIDE);
                out[i] = 0UL;
                if (HAS(6) && -lowest(-cover) <= p[3]) return;
                int deep = !HAS(6) || (lowest(cover)-p[3])/p[4] >= 1.0;
                double8 a = corners(ptr,SIDE), b = corners(ptr + POINTS,SIDE), c = corners(ptr + 2*POINTS,SIDE);
                double3 sa = slope(a), sb = slope(b), sc = slope(c);
                double2 aa = slopes(sa,sa), bb = slopes(sb,sb), cc = slopes(sc,sc);
                double maxR = p[6]*p[6], maxH = p[11] != 0.0 ? p[9]*p[9] : maxR;
                double minimum = maxR*p[2];
                double la = fmax(scaled(aa,maxR,maxH),minimum) * 1.000000001;
                double lb = fmax(scaled(bb,maxR,maxH),minimum) * 1.000000001;
                double lc = fmax(scaled(cc,maxR,maxH),minimum) * 1.000000001;
                int na = nearSheet(a,la), nb = nearSheet(b,lb), nc = nearSheet(c,lc);
                if (na + nb + nc < 2) return;
                possible[i] = 1;
                double2 ab = slopes(sa,sb), ac = slopes(sa,sc), bc = slopes(sb,sc);
                double8 width = corners(ptr + 4*POINTS,SIDE), height = corners(ptr + 5*POINTS,SIDE);
                ulong mask = 0;
                for (int bit = 0; bit < 64; bit++) {
                    double x = ((bit >> 2) & 3)*0.25, y = (bit >> 4)*0.25, z = (bit & 3)*0.25;
                    double u = atBlock(a,x,y,z), v = atBlock(b,x,y,z), w = atBlock(c,x,y,z);
                    if ((na && u*u <= la) + (nb && v*v <= lb) + (nc && w*w <= lc) < 2) continue;
                    double size = deep ? 1.0 : clamp((atBlock(cover,x,y,z)-p[3])/p[4], 0.0, 1.0);
                    double share = clamp(0.5 + atBlock(width,x,y,z), 0.0, 1.0);
                    double r = (p[5] + (p[6]-p[5])*share) * size;
                    if (r < p[7]) continue;
                    double h = r;
                    if (p[11] != 0.0) {
                        h = (HAS(8) ? atBlock(height,x,y,z)*0.5 : p[8] + (p[9]-p[8])*share) * size;
                        if (h < p[10]) continue;
                    }
                    double r2 = r*r, h2 = h*h;
                    double ra = fmax(scaled(aa,r2,h2), r2*p[2]);
                    double rb = fmax(scaled(bb,r2,h2), r2*p[2]);
                    double rc = fmax(scaled(cc,r2,h2), r2*p[2]);
                    if (line(u,v,ra,rb,scaled(ab,r2,h2)) || line(u,w,ra,rc,scaled(ac,r2,h2))
                            || line(v,w,rb,rc,scaled(bc,r2,h2))) mask |= 1UL << bit;
                }
                out[i] = mask;
            }
            """;
}
