package art.arcane.iris.generation.hydrology.underground;

import art.arcane.iris.generation.hydrology.grid.CellHash;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** The rock a {@link WaterCave} opens, block by block. */
public final class WaterCaveShape {
    private static final double WARP = 3.6D;
    private static final double WARP_WAVE = 21D;
    private static final double WARP_WAVE_Y = 11D;
    private static final double WARP_Y = 1.1D;
    private static final double LOBE_WIDE = 0.34D;
    private static final double LOBE_MID = 0.26D;
    private static final double LOBE_FINE = 0.12D;
    private static final double TURN_WIDE = 1.5D;
    private static final double TURN_MID = 3.1D;
    private static final double TURN_FINE = 6.5D;
    private static final double ALONG_WIDE = 19D;
    private static final double ALONG_MID = 8.5D;
    private static final double ALONG_FINE = 3.7D;
    private static final double HANG = 6D;
    private static final double HANG_WAVE = 3.1D;
    private static final double HANG_SPARSE = 0.42D;
    private static final double HANG_BROAD = 9D;
    private static final double HANG_LOW = 1.6D;
    private static final double MOUND = 2.2D;
    private static final double MOUND_WAVE = 6.1D;
    private static final double HANG_BAND = 0.45D;
    private static final double MIN_RADIAL = 0.62D;
    private static final double ROUNDING = 1.0E-9D;
    private static final double HOLE_WOBBLE = 0.45D;
    private static final double HOLE_WAVE = 3.2D;
    private static final long SALT_WARP_X = 0x4752545758L;
    private static final long SALT_WARP_Z = 0x47525457ACL;
    private static final long SALT_WARP_Y = 0x4752545759L;
    private static final long SALT_LOBE = 0x4752544C42L;
    private static final long SALT_HANG = 0x4752544847L;
    private static final long SALT_MOUND = 0x4752544D44L;
    private static final long SALT_HOLE = 0x4752544F4CL;
    private static final double TUNNEL_WAVE = 4.3D;
    private static final double TUNNEL_ROUGH = 0.22D;
    private static final double TUNNEL_ARCH = 0.45D;
    private static final long SALT_TUNNEL = 0x475254544EL;

    private final WaterCave cave;
    private final List<Passage> passages;
    private final int[] tunnel;
    private final double warp;
    private final double reachFactor;
    private final int minY;
    private final int maxY;

    /** The stations of one passage that a scope can see, and how far its widest hall reaches. */
    private record Passage(WaterCave.Arm arm, float[] along, float reach, int[] segments) {
    }

    public WaterCaveShape(WaterCave cave) {
        this(cave, passages(cave), cave.tunnel() == null ? new int[0] : all(cave.tunnel().xs().length - 1));
    }

    private WaterCaveShape(WaterCave cave, List<Passage> passages, int[] tunnel) {
        this.cave = cave;
        this.passages = passages;
        this.tunnel = tunnel;
        this.warp = warp(cave.roughness());
        this.reachFactor = radialMax(cave.roughness());
        int low = Integer.MAX_VALUE;
        int high = Integer.MIN_VALUE;
        for (Passage passage : passages) {
            for (int segment : passage.segments()) {
                low = Math.min(low, Math.min(bottom(passage.arm(), segment), bottom(passage.arm(), segment + 1)));
                high = Math.max(high, Math.max(top(passage.arm(), segment), top(passage.arm(), segment + 1)));
            }
        }
        for (WaterCave.Hole hole : cave.holes()) {
            high = Math.max(high, hole.top());
        }
        for (int segment : tunnel) {
            float[] floor = cave.tunnel().floor();
            low = Math.min(low, (int) Math.floor(Math.min(floor[segment], floor[segment + 1])));
            high = Math.max(high, tunnelTop(cave.tunnel(), segment));
        }
        this.minY = low;
        this.maxY = high;
    }

    /**
     * The same shape for the columns of a box only, which is quicker to ask. Every segment within reach of the widest hall is kept, so a
     * block belongs to the same segment in every box.
     */
    public WaterCaveShape scoped(int minX, int minZ, int maxX, int maxZ) {
        List<Passage> kept = new ArrayList<>(passages.size());
        for (Passage passage : passages) {
            int[] segments = within(passage, minX, minZ, maxX, maxZ);
            if (segments.length > 0) {
                kept.add(new Passage(passage.arm(), passage.along(), passage.reach(), segments));
            }
        }
        WaterCave.Tunnel way = cave.tunnel();
        int[] ways = way == null ? new int[0] : Arrays.stream(tunnel)
                .filter(segment -> crosses(way.xs(), way.zs(), segment, tunnelReach(way), minX, minZ, maxX, maxZ)).toArray();
        return new WaterCaveShape(cave, kept, ways);
    }

    private static int[] within(Passage passage, int minX, int minZ, int maxX, int maxZ) {
        WaterCave.Arm arm = passage.arm();
        int[] kept = new int[passage.segments().length];
        int count = 0;
        for (int segment : passage.segments()) {
            if (crosses(arm.xs(), arm.zs(), segment, passage.reach(), minX, minZ, maxX, maxZ)) {
                kept[count++] = segment;
            }
        }
        return count == kept.length ? passage.segments() : Arrays.copyOf(kept, count);
    }

    private static boolean crosses(float[] xs, float[] zs, int segment, float out, int minX, int minZ, int maxX, int maxZ) {
        return Math.min(xs[segment], xs[segment + 1]) - out <= maxX && Math.max(xs[segment], xs[segment + 1]) + out >= minX
                && Math.min(zs[segment], zs[segment + 1]) - out <= maxZ && Math.max(zs[segment], zs[segment + 1]) + out >= minZ;
    }

    public boolean empty() {
        return passages.isEmpty() && tunnel.length == 0;
    }

    public int minY() {
        return minY;
    }

    public int maxY() {
        return maxY;
    }

    public WaterCave cave() {
        return cave;
    }

    /** Whether a passage or a hole in its roof may touch the column. */
    public boolean near(int x, int z) {
        for (Passage passage : passages) {
            WaterCave.Arm arm = passage.arm();
            for (int segment : passage.segments()) {
                float out = segmentReach(arm, segment);
                if (squared(arm.xs(), arm.zs(), segment, x, z) <= out * out) {
                    return true;
                }
            }
        }
        for (WaterCave.Hole hole : cave.holes()) {
            double out = hole.radius() * (1D + HOLE_WOBBLE) + warp + 1D;
            double dx = x - hole.x();
            double dz = z - hole.z();
            if (dx * dx + dz * dz <= out * out) {
                return true;
            }
        }
        return false;
    }

    /** The lowest and highest height a passage may open in the column, or null where none does. */
    public int[] range(int x, int z) {
        int low = Integer.MAX_VALUE;
        int high = Integer.MIN_VALUE;
        for (Passage passage : passages) {
            WaterCave.Arm arm = passage.arm();
            for (int segment : passage.segments()) {
                float out = segmentReach(arm, segment);
                if (squared(arm.xs(), arm.zs(), segment, x, z) <= out * out) {
                    low = Math.min(low, Math.min(bottom(arm, segment), bottom(arm, segment + 1)));
                    high = Math.max(high, Math.max(top(arm, segment), top(arm, segment + 1)));
                }
            }
        }
        for (WaterCave.Hole hole : cave.holes()) {
            double out = hole.radius() * (1D + HOLE_WOBBLE) + warp + 1D;
            if (Math.hypot(x - hole.x(), z - hole.z()) <= out) {
                high = Math.max(high, hole.top());
                low = Math.min(low, hole.top());
            }
        }
        return low == Integer.MAX_VALUE ? null : new int[]{low, high};
    }

    /** The lowest and highest height the dry way on may open in the column, or null where it does not. */
    public int[] tunnelRange(int x, int z) {
        WaterCave.Tunnel way = cave.tunnel();
        int low = Integer.MAX_VALUE;
        int high = Integer.MIN_VALUE;
        for (int segment : tunnel) {
            float out = tunnelReach(way);
            if (squared(way.xs(), way.zs(), segment, x, z) <= out * out) {
                low = Math.min(low, (int) Math.floor(Math.min(way.floor()[segment], way.floor()[segment + 1])));
                high = Math.max(high, tunnelTop(way, segment));
            }
        }
        return low == Integer.MAX_VALUE ? null : new int[]{low, high};
    }

    /** A column moves by at most warp on each horizontal axis. A farther segment can
     * overtake the nearest only if that gap closes by at most twice the movement. */
    private int[] contenders(Passage passage, int x, int z) {
        int[] nearby = within(passage, x, z, x, z);
        if (nearby.length < 6) {
            return nearby;
        }
        float[] xs = passage.arm().xs();
        float[] zs = passage.arm().zs();
        double nearest = Double.POSITIVE_INFINITY;
        for (int segment : nearby) {
            nearest = Math.min(nearest, squared(xs, zs, segment, x, z));
        }
        double limit = Math.sqrt(nearest) + 2D * Math.sqrt(2D) * warp + 1E-6D;
        int count = 0;
        int[] kept = nearby == passage.segments() ? new int[nearby.length] : nearby;
        for (int segment : nearby) {
            if (squared(xs, zs, segment, x, z) <= limit * limit) {
                kept[count++] = segment;
            }
        }
        return count == nearby.length ? nearby : Arrays.copyOf(kept, count);
    }

    /** Whether the block lies in a passage or in a hole of its roof. */
    public boolean inside(int x, int y, int z) {
        return column(x, z).inside(y);
    }

    /** One column of the shape, for asking about several of its blocks. Not for use by several threads. */
    public Column column(int x, int z) {
        return new Column(x, z);
    }

    public final class Column {
        private final int x;
        private final int z;
        /** For each passage the segments close enough to open the column. */
        private final int[][] close = new int[passages.size()][];
        private final NoiseColumn warpX;
        private final NoiseColumn warpZ;
        private final NoiseColumn warpY;
        private double hang = Double.NaN;
        private double broad;
        private double mound = Double.NaN;

        private Column(int x, int z) {
            this.x = x;
            this.z = z;
            for (int index = 0; index < close.length; index++) {
                close[index] = contenders(passages.get(index), x, z);
            }
            double noiseX = x / WARP_WAVE;
            double noiseZ = z / WARP_WAVE;
            this.warpX = new NoiseColumn(SALT_WARP_X, noiseX, noiseZ);
            this.warpZ = new NoiseColumn(SALT_WARP_Z, noiseX + 37.1D, noiseZ);
            this.warpY = new NoiseColumn(SALT_WARP_Y, noiseX, noiseZ);
        }

        /** Whether the block at a height lies in a passage or in a hole of its roof. */
        public boolean inside(int y) {
            if (y < minY || y > maxY || cave.plugged(x, y, z)) {
                return false;
            }
            double noiseY = y / WARP_WAVE_Y;
            double px = x + warp * warpX.at(noiseY);
            double pz = z + warp * warpZ.at(noiseY);
            double py = y + WARP_Y * warpY.at(noiseY + 11.3D);
            for (int index = 0; index < close.length; index++) {
                if (close[index].length > 0 && inPassage(passages.get(index), close[index], y, px, py, pz)) {
                    return true;
                }
            }
            return inHole(y, px, pz);
        }

        private boolean inPassage(Passage passage, int[] segments, int y, double px, double py, double pz) {
            WaterCave.Arm arm = passage.arm();
            int segment = -1;
            double squared = Double.POSITIVE_INFINITY;
            double share = 0D;
            for (int candidate : segments) {
                double t = share(arm.xs(), arm.zs(), candidate, px, pz);
                double distance = squared(arm.xs(), arm.zs(), candidate, px, pz, t);
                if (distance < squared) {
                    squared = distance;
                    segment = candidate;
                    share = t;
                }
            }
            double width = between(arm.halfWidth(), segment, share);
            double limit = width * reachFactor;
            if (squared > limit * limit) {
                return false;
            }
            double dy = py - between(arm.centre(), segment, share);
            double roughness = cave.roughness();
            double height;
            if (dy > 0D) {
                height = between(arm.roof(), segment, share);
                if (Double.isNaN(hang)) {
                    hang = noise(SALT_HANG, x / HANG_WAVE, 0D, z / HANG_WAVE);
                    broad = noise(SALT_HANG + 1L, x / HANG_BROAD, 0D, z / HANG_BROAD);
                }
                dy += roughness * (HANG * Math.max(0D, hang - HANG_SPARSE) + HANG_LOW * broad) * Math.min(1D, dy / (HANG_BAND * height));
            } else {
                height = between(arm.floor(), segment, share);
                if (Double.isNaN(mound)) {
                    mound = noise(SALT_MOUND, x / MOUND_WAVE, 0D, z / MOUND_WAVE);
                }
                dy += roughness * MOUND * mound * Math.min(1D, -dy / (HANG_BAND * height));
                dy = Math.min(dy, 0D);
            }
            double dirX = arm.xs()[segment + 1] - arm.xs()[segment];
            double dirZ = arm.zs()[segment + 1] - arm.zs()[segment];
            double side = dirX * (pz - arm.zs()[segment]) - dirZ * (px - arm.xs()[segment]) >= 0D ? 1D : -1D;
            double u = side * Math.sqrt(squared) / width;
            double v = dy / height;
            double rho = Math.sqrt(u * u + v * v);
            if (rho < MIN_RADIAL) {
                return true;
            }
            if (rho >= reachFactor + ROUNDING) {
                return false;
            }
            double s = between(passage.along(), segment, share);
            double cos = u / rho;
            double sin = v / rho;
            double lobes = LOBE_WIDE * noise(SALT_LOBE, cos * TURN_WIDE, sin * TURN_WIDE, s / ALONG_WIDE)
                    + LOBE_MID * noise(SALT_LOBE + 1L, cos * TURN_MID, sin * TURN_MID, s / ALONG_MID)
                    + LOBE_FINE * noise(SALT_LOBE + 2L, cos * TURN_FINE, sin * TURN_FINE, s / ALONG_FINE);
            return rho < 1D + 2D * roughness * lobes;
        }
    }

    /** The noise along one column, which reads its lattice only when the height moves on to the next cell. */
    private final class NoiseColumn {
        private final long salt;
        private final int ix;
        private final int iz;
        private final double fx;
        private final double fz;
        private int iy;
        private boolean read;
        private double near;
        private double nearRise;
        private double far;
        private double farRise;

        private NoiseColumn(long salt, double x, double z) {
            this.salt = salt;
            this.ix = (int) Math.floor(x);
            this.iz = (int) Math.floor(z);
            this.fx = fade(x - ix);
            this.fz = fade(z - iz);
        }

        private double at(double y) {
            int cell = (int) Math.floor(y);
            if (!read || cell != iy) {
                iy = cell;
                read = true;
                read(cell);
            }
            double fy = fade(y - cell);
            double atNear = near + fy * nearRise;
            return atNear + fz * (far + fy * farRise - atNear);
        }

        private void read(int y) {
            long id = cave.id();
            double c000 = lattice(id, salt + y, ix, iz);
            double c100 = lattice(id, salt + y, ix + 1, iz);
            double c010 = lattice(id, salt + y + 1L, ix, iz);
            double c110 = lattice(id, salt + y + 1L, ix + 1, iz);
            double c001 = lattice(id, salt + y, ix, iz + 1);
            double c101 = lattice(id, salt + y, ix + 1, iz + 1);
            double c011 = lattice(id, salt + y + 1L, ix, iz + 1);
            double c111 = lattice(id, salt + y + 1L, ix + 1, iz + 1);
            near = c000 + fx * (c100 - c000);
            nearRise = c010 + fx * (c110 - c010) - c000 - fx * (c100 - c000);
            far = c001 + fx * (c101 - c001);
            farRise = c011 + fx * (c111 - c011) - c001 - fx * (c101 - c001);
        }
    }

    /** Whether the block lies in the dry way on. */
    public boolean inTunnel(int x, int y, int z) {
        if (tunnel.length == 0) {
            return false;
        }
        WaterCave.Tunnel way = cave.tunnel();
        int best = -1;
        double bestSquared = Double.POSITIVE_INFINITY;
        for (int segment : tunnel) {
            double squared = squared(way.xs(), way.zs(), segment, x, z);
            if (squared < bestSquared) {
                bestSquared = squared;
                best = segment;
            }
        }
        double width = way.halfWidth() * (1D + TUNNEL_ROUGH * noise(SALT_TUNNEL, x / TUNNEL_WAVE, y / TUNNEL_WAVE, z / TUNNEL_WAVE));
        if (bestSquared > width * width) {
            return false;
        }
        double share = share(way.xs(), way.zs(), best, x, z);
        double floor = Math.round(way.floor()[best] + share * (way.floor()[best + 1] - way.floor()[best]));
        double height = way.height() * (1D - TUNNEL_ARCH * bestSquared / (width * width))
                * (1D + TUNNEL_ROUGH * noise(SALT_TUNNEL + 1L, x / TUNNEL_WAVE, 0D, z / TUNNEL_WAVE));
        return y >= floor && y < floor + height;
    }

    private static double between(float[] values, int segment, double share) {
        return values[segment] + share * (values[segment + 1] - values[segment]);
    }

    private boolean inHole(int y, double px, double pz) {
        if (y <= cave.level()) {
            return false;
        }
        for (int index = 0; index < cave.holes().size(); index++) {
            WaterCave.Hole hole = cave.holes().get(index);
            double dx = px - hole.x();
            double dz = pz - hole.z();
            double widest = hole.radius() * (1D + HOLE_WOBBLE);
            if (y > hole.top() || dx * dx + dz * dz >= widest * widest) {
                continue;
            }
            double radius = hole.radius() * (1D + HOLE_WOBBLE * noise(SALT_HOLE + index, dx / HOLE_WAVE, y / HOLE_WAVE, dz / HOLE_WAVE));
            if (dx * dx + dz * dz < radius * radius) {
                return true;
            }
        }
        return false;
    }

    /** Blocks from the middle of a passage within which its walls stay. */
    static float horizontalReach(float halfWidth, double roughness) {
        return (float) (halfWidth * radialMax(roughness) + warp(roughness) + 1D);
    }

    static float tunnelReach(WaterCave.Tunnel tunnel) {
        return (float) (tunnel.halfWidth() * (1D + TUNNEL_ROUGH) + 1D);
    }

    private static int tunnelTop(WaterCave.Tunnel tunnel, int segment) {
        double floor = Math.max(tunnel.floor()[segment], tunnel.floor()[segment + 1]);
        return (int) Math.ceil(floor + tunnel.height() * (1D + TUNNEL_ROUGH)) + 1;
    }

    public static double radialMax(double roughness) {
        return 1D + 2D * roughness * (LOBE_WIDE + LOBE_MID + LOBE_FINE);
    }

    public static double warp(double roughness) {
        return WARP * (0.4D + 0.6D * roughness);
    }

    private int bottom(WaterCave.Arm arm, int point) {
        return (int) Math.floor(arm.centre()[point] - arm.floor()[point] * reachFactor - WARP_Y - 1D);
    }

    private int top(WaterCave.Arm arm, int point) {
        return (int) Math.ceil(arm.centre()[point] + arm.roof()[point] * reachFactor + cave.roughness() * HANG_LOW + WARP_Y + 1D);
    }

    private float segmentReach(WaterCave.Arm arm, int segment) {
        return horizontalReach(Math.max(arm.halfWidth()[segment], arm.halfWidth()[segment + 1]), cave.roughness());
    }

    private static double share(float[] xs, float[] zs, int segment, double x, double z) {
        double dx = xs[segment + 1] - xs[segment];
        double dz = zs[segment + 1] - zs[segment];
        double length = dx * dx + dz * dz;
        return length <= 0D ? 0D : Math.clamp(((x - xs[segment]) * dx + (z - zs[segment]) * dz) / length, 0D, 1D);
    }

    private static double squared(float[] xs, float[] zs, int segment, double x, double z) {
        return squared(xs, zs, segment, x, z, share(xs, zs, segment, x, z));
    }

    private static double squared(float[] xs, float[] zs, int segment, double x, double z, double share) {
        double ox = x - xs[segment] - share * (xs[segment + 1] - xs[segment]);
        double oz = z - zs[segment] - share * (zs[segment + 1] - zs[segment]);
        return ox * ox + oz * oz;
    }

    static float[] distances(float[] xs, float[] zs) {
        float[] along = new float[xs.length];
        for (int point = 1; point < xs.length; point++) {
            along[point] = along[point - 1] + (float) Math.hypot(xs[point] - xs[point - 1], zs[point] - zs[point - 1]);
        }
        return along;
    }

    private static List<Passage> passages(WaterCave cave) {
        List<Passage> passages = new ArrayList<>(cave.arms().size());
        for (WaterCave.Arm arm : cave.arms()) {
            float widest = 0f;
            for (float halfWidth : arm.halfWidth()) {
                widest = Math.max(widest, halfWidth);
            }
            float[] along = distances(arm.xs(), arm.zs());
            passages.add(new Passage(arm, along, horizontalReach(widest, cave.roughness()), all(arm.xs().length - 1)));
        }
        return passages;
    }

    private static int[] all(int count) {
        int[] all = new int[count];
        for (int index = 0; index < count; index++) {
            all[index] = index;
        }
        return all;
    }

    private double noise(long salt, double x, double y, double z) {
        int ix = (int) Math.floor(x);
        int iy = (int) Math.floor(y);
        int iz = (int) Math.floor(z);
        double fx = fade(x - ix);
        double fy = fade(y - iy);
        double fz = fade(z - iz);
        long id = cave.id();
        double c000 = lattice(id, salt + iy, ix, iz);
        double c100 = lattice(id, salt + iy, ix + 1, iz);
        double c010 = lattice(id, salt + iy + 1L, ix, iz);
        double c110 = lattice(id, salt + iy + 1L, ix + 1, iz);
        double c001 = lattice(id, salt + iy, ix, iz + 1);
        double c101 = lattice(id, salt + iy, ix + 1, iz + 1);
        double c011 = lattice(id, salt + iy + 1L, ix, iz + 1);
        double c111 = lattice(id, salt + iy + 1L, ix + 1, iz + 1);
        double near = c000 + fx * (c100 - c000) + fy * (c010 + fx * (c110 - c010) - c000 - fx * (c100 - c000));
        double far = c001 + fx * (c101 - c001) + fy * (c011 + fx * (c111 - c011) - c001 - fx * (c101 - c001));
        return near + fz * (far - near);
    }

    private static double lattice(long id, long salt, int x, int z) {
        return 2D * CellHash.unit(CellHash.mix(id, salt, x, z)) - 1D;
    }

    private static double fade(double t) {
        return t * t * (3D - 2D * t);
    }
}
