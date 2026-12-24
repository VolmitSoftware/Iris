package art.arcane.iris.generation.hydrology.underground;

import art.arcane.iris.generation.hydrology.grid.CellHash;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** The rock a {@link WaterCave} opens, block by block, and the height of the water in each column. */
public final class WaterCaveShape {
    public static final int NO_WATER = Integer.MIN_VALUE;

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
    private static final double CORE = 0.5D;
    private static final double HOLE_WOBBLE = 0.45D;
    private static final double HOLE_WAVE = 3.2D;
    private static final long SALT_WARP_X = 0x4752545758L;
    private static final long SALT_WARP_Z = 0x47525457ACL;
    private static final long SALT_WARP_Y = 0x4752545759L;
    private static final long SALT_LOBE = 0x4752544C42L;
    private static final long SALT_HANG = 0x4752544847L;
    private static final long SALT_MOUND = 0x4752544D44L;
    private static final long SALT_HOLE = 0x4752544F4CL;
    /** Blocks by which the lip of a fall strays from a straight line. */
    private static final double LIP = 1.4D;
    private static final double LIP_WAVE = 2.7D;
    /** Blocks on either side of a fall where the rock always opens up to the water above it. */
    private static final float BESIDE_FALL = 3f;
    /** Blocks that stay open over the water at the lip of a fall. */
    static final int OVER_LIP = 3;
    private static final double LIP_OPEN = 0.6D;
    private static final double TUNNEL_WAVE = 4.3D;
    private static final double TUNNEL_ROUGH = 0.22D;
    private static final double TUNNEL_ARCH = 0.45D;
    private static final long SALT_LIP = 0x4752544C50L;
    private static final long SALT_TUNNEL = 0x475254544EL;

    private final WaterCave cave;
    private final List<Passage> passages;
    private final int[] tunnel;
    private final double warp;
    private final double reachFactor;
    private final int minY;
    private final int maxY;

    /** The stations of one passage that a scope can see, and how far its widest hall reaches. */
    private record Passage(WaterCave.Arm arm, float[] along, int[] above, float reach, int[] segments) {
    }

    private record Hit(Passage passage, int segment, double share, double squared) {
        double at(float[] values) {
            return values[segment] + share * (values[segment + 1] - values[segment]);
        }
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
                high = Math.max(high, Math.max(top(passage, segment), top(passage, segment + 1)));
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
            WaterCave.Arm arm = passage.arm();
            int[] segments = Arrays.stream(passage.segments())
                    .filter(segment -> crosses(arm.xs(), arm.zs(), segment, passage.reach(), minX, minZ, maxX, maxZ)).toArray();
            if (segments.length > 0) {
                kept.add(new Passage(arm, passage.along(), passage.above(), passage.reach(), segments));
            }
        }
        WaterCave.Tunnel way = cave.tunnel();
        int[] ways = way == null ? new int[0] : Arrays.stream(tunnel)
                .filter(segment -> crosses(way.xs(), way.zs(), segment, tunnelReach(way), minX, minZ, maxX, maxZ)).toArray();
        return new WaterCaveShape(cave, kept, ways);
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
                    high = Math.max(high, Math.max(top(passage, segment), top(passage, segment + 1)));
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

    /** Height of the water in the column, or {@link #NO_WATER} away from every passage. */
    public int head(int x, int z) {
        Hit nearest = null;
        double best = Double.POSITIVE_INFINITY;
        for (Passage passage : passages) {
            Hit hit = nearest(passage, x, z);
            double beside = Math.sqrt(hit.squared()) / hit.at(passage.arm().halfWidth());
            if (beside < best) {
                best = beside;
                nearest = hit;
            }
        }
        if (nearest == null) {
            return NO_WATER;
        }
        int[] level = nearest.passage().arm().level();
        int segment = nearest.segment();
        int from = Math.max(0, segment - 2);
        int to = Math.min(level.length - 1, segment + 3);
        if (level[from] == level[to]) {
            return level[segment];
        }
        float[] along = nearest.passage().along();
        double s = nearest.at(along) + LIP * noise(SALT_LIP, x / LIP_WAVE, 0D, z / LIP_WAVE);
        int station = from;
        while (station < to && along[station + 1] <= s) {
            station++;
        }
        return level[station];
    }

    /** Whether the block lies in a passage or in a hole of its roof. */
    public boolean inside(int x, int y, int z) {
        if (y < minY || y > maxY || cave.plugged(x, y, z)) {
            return false;
        }
        double noiseX = x / WARP_WAVE;
        double noiseY = y / WARP_WAVE_Y;
        double noiseZ = z / WARP_WAVE;
        double px = x + warp * noise(SALT_WARP_X, noiseX, noiseY, noiseZ);
        double pz = z + warp * noise(SALT_WARP_Z, noiseX + 37.1D, noiseY, noiseZ);
        double py = y + WARP_Y * noise(SALT_WARP_Y, noiseX, noiseY + 11.3D, noiseZ);
        for (Passage passage : passages) {
            if (inPassage(passage, x, y, z, px, py, pz)) {
                return true;
            }
        }
        return inHole(x, y, z, px, pz);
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

    private static Hit nearest(Passage passage, double x, double z) {
        WaterCave.Arm arm = passage.arm();
        int best = -1;
        double bestSquared = Double.POSITIVE_INFINITY;
        for (int segment : passage.segments()) {
            double squared = squared(arm.xs(), arm.zs(), segment, x, z);
            if (squared < bestSquared) {
                bestSquared = squared;
                best = segment;
            }
        }
        return new Hit(passage, best, share(arm.xs(), arm.zs(), best, x, z), bestSquared);
    }

    private boolean inPassage(Passage passage, int x, int y, int z, double px, double py, double pz) {
        Hit hit = nearest(passage, px, pz);
        WaterCave.Arm arm = passage.arm();
        double width = hit.at(arm.halfWidth());
        double limit = width * reachFactor;
        if (hit.squared() > limit * limit) {
            return false;
        }
        int below = arm.level()[hit.segment() + 1];
        int above = Math.max(passage.above()[hit.segment()], passage.above()[hit.segment() + 1]);
        if (above > below && y > below && y <= above + OVER_LIP && hit.squared() <= LIP_OPEN * LIP_OPEN * width * width) {
            return true;
        }
        double dy = py - hit.at(arm.centre());
        double roughness = cave.roughness();
        double height;
        if (dy > 0D) {
            height = hit.at(arm.roof());
            double hang = noise(SALT_HANG, x / HANG_WAVE, 0D, z / HANG_WAVE);
            double broad = noise(SALT_HANG + 1L, x / HANG_BROAD, 0D, z / HANG_BROAD);
            dy += roughness * (HANG * Math.max(0D, hang - HANG_SPARSE) + HANG_LOW * broad) * Math.min(1D, dy / (HANG_BAND * height));
        } else {
            height = hit.at(arm.floor());
            double mound = noise(SALT_MOUND, x / MOUND_WAVE, 0D, z / MOUND_WAVE);
            dy += roughness * MOUND * mound * Math.min(1D, -dy / (HANG_BAND * height));
            dy = Math.min(dy, 0D);
        }
        int segment = hit.segment();
        double dirX = arm.xs()[segment + 1] - arm.xs()[segment];
        double dirZ = arm.zs()[segment + 1] - arm.zs()[segment];
        double side = dirX * (pz - arm.zs()[segment]) - dirZ * (px - arm.xs()[segment]) >= 0D ? 1D : -1D;
        double u = side * Math.sqrt(hit.squared()) / width;
        double v = dy / height;
        double rho = Math.sqrt(u * u + v * v);
        if (rho < CORE) {
            return true;
        }
        double s = hit.at(passage.along());
        double cos = u / rho;
        double sin = v / rho;
        double lobes = LOBE_WIDE * noise(SALT_LOBE, cos * TURN_WIDE, sin * TURN_WIDE, s / ALONG_WIDE)
                + LOBE_MID * noise(SALT_LOBE + 1L, cos * TURN_MID, sin * TURN_MID, s / ALONG_MID)
                + LOBE_FINE * noise(SALT_LOBE + 2L, cos * TURN_FINE, sin * TURN_FINE, s / ALONG_FINE);
        return rho < Math.max(MIN_RADIAL, 1D + 2D * roughness * lobes);
    }

    private boolean inHole(int x, int y, int z, double px, double pz) {
        for (int index = 0; index < cave.holes().size(); index++) {
            WaterCave.Hole hole = cave.holes().get(index);
            double dx = px - hole.x();
            double dz = pz - hole.z();
            double widest = hole.radius() * (1D + HOLE_WOBBLE);
            if (y > hole.top() || dx * dx + dz * dz >= widest * widest || y <= head(x, z)) {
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

    /** The deepest floor that opens nothing further than {@code room} blocks below the middle line. */
    static float floorWithin(float room, double roughness) {
        return (float) ((room - WARP_Y - 1D) / radialMax(roughness));
    }

    private int bottom(WaterCave.Arm arm, int point) {
        return (int) Math.floor(arm.centre()[point] - arm.floor()[point] * reachFactor - WARP_Y - 1D);
    }

    private int top(Passage passage, int point) {
        WaterCave.Arm arm = passage.arm();
        int roof = (int) Math.ceil(arm.centre()[point] + arm.roof()[point] * reachFactor + cave.roughness() * HANG_LOW + WARP_Y + 1D);
        return Math.max(roof, passage.above()[point] + OVER_LIP);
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
        double share = share(xs, zs, segment, x, z);
        double ox = x - xs[segment] - share * (xs[segment + 1] - xs[segment]);
        double oz = z - zs[segment] - share * (zs[segment + 1] - zs[segment]);
        return ox * ox + oz * oz;
    }

    /** For every station the level of the water at the head of a fall close to it, or its own level away from falls. */
    static int[] waterAbove(int[] level, float[] along) {
        int[] above = level.clone();
        for (int point = 0; point < level.length; point++) {
            for (int other = point - 1; other >= 0 && along[point] - along[other] <= BESIDE_FALL; other--) {
                above[point] = Math.max(above[point], level[other]);
            }
        }
        return above;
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
            passages.add(new Passage(arm, along, waterAbove(arm.level(), along), horizontalReach(widest, cave.roughness()), all(arm.xs().length - 1)));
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
