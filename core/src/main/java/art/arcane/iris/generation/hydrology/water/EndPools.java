package art.arcane.iris.generation.hydrology.water;

import art.arcane.iris.generation.hydrology.grid.CellHash;
import art.arcane.iris.generation.hydrology.grid.HeightLattice;
import art.arcane.iris.generation.hydrology.grid.HydrologySampleBuffer;
import art.arcane.iris.generation.hydrology.grid.LatticeGround;
import art.arcane.iris.generation.hydrology.plan.HydrologySettings;
import art.arcane.iris.generation.hydrology.plan.WindowKey;
import art.arcane.iris.generation.hydrology.raster.NaturalHeights;
import art.arcane.iris.generation.hydrology.raster.PondChannelSettlement;
import art.arcane.volmlib.util.noise.NoiseGenerator;
import art.arcane.volmlib.util.noise.NoiseType;

import it.unimi.dsi.fastutil.doubles.DoubleArrayList;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Gives every river that stops on dry land a pool of its own to end in. Rivers stop there in front of ground that blocks them, of a trench cut
 * under the sea through high ground, and in a corner their own trunk closed.
 */
public final class EndPools {
    private static final float LEAST_RADIUS = 4f;
    private static final float MOST_RADIUS = 40f;
    private static final float WIDENING = 1.7f;
    private static final double ROUGHNESS = 0.4D;
    /** A river that ends this close to a pond already meets it. */
    private static final float TOUCHING = 4f;
    private static final double APART = 2D;
    /** The simplex noise has features of 100 blocks, so a cove of the shore spans about one radius. */
    private static final double SHORE_FEATURES = 110D;
    /** Blocks of ground beside a pool that must stand as high as its water. */
    private static final int BANK = 4;
    /** Share of the river's half-width around its end that a pool must hold. */
    private static final float MOUTH = 0.5f;
    private static final long SALT_POOL = 0x454e44504f4f4cL;
    private static final long SALT_SHORE = 0x454e4453484f52L;
    private static final int[][] SIDES = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};

    private final HydrologySettings settings;
    private final HeightLattice fine;
    private final NoiseGenerator shore;

    public EndPools(HydrologySettings settings, HeightLattice fine) {
        this.settings = settings;
        this.fine = fine;
        this.shore = NoiseType.SIMPLEX.create(CellHash.mix(settings.seed(), SALT_SHORE, 0, 0));
    }

    /** @param open natural heights, with closed ground as high */
    public ShapedNetwork fill(WindowKey key, ShapedNetwork network, NaturalHeights open) {
        List<Reach> stopped = new ArrayList<>();
        for (Reach reach : network.reaches()) {
            if (insideView(key, reach) && dry(reach, network, open)) {
                stopped.add(reach);
            }
        }
        if (stopped.isEmpty() || !settings.ponds().natural().enabled()) {
            return network;
        }
        // Lowest first, so a higher river nearby falls into the pool of the lower one.
        stopped.sort(Comparator.comparingInt(EndPools::endLevel).thenComparingLong(Reach::id));
        List<Pond> water = new ArrayList<>(network.ponds());
        List<Pond> pools = new ArrayList<>();
        for (Reach river : stopped) {
            Pond pool = RiverEnds.lakeAtEnd(river, pools) == null ? pool(river, network.reaches(), water) : null;
            if (pool != null) {
                water.add(pool);
                pools.add(pool);
            }
        }
        List<Pond> settled = new ArrayList<>(new PondChannelSettlement(key, settings, fine).settle(new ShapedNetwork(network.reaches(), pools)).ponds());
        for (int index = 0; index < pools.size(); index++) {
            settled.set(index, dug(settled.get(index), pools.get(index)));
        }
        Map<Long, Reach> ended = new HashMap<>();
        for (Reach river : RiverEnds.carryIntoWater(stopped, settled, open, settings.seaLevel())) {
            ended.put(river.id(), river);
        }
        List<Pond> ponds = new ArrayList<>(network.ponds());
        ponds.addAll(settled);
        return new ShapedNetwork(network.reaches().stream().map(reach -> ended.getOrDefault(reach.id(), reach)).toList(), ponds);
    }

    /** Lowers the floor of a pool as far as its water sank. */
    private Pond dug(Pond settled, Pond pool) {
        int floor = Math.max(settings.minY() + 1, pool.floor() + settled.level() - pool.level());
        return new Pond(settled.id(), settled.kind(), settled.level(), floor, settled.spillX(), settled.spillZ(), settled.spillHeight(), settled.mask(),
                settled.outletReachId(), settled.damRaise(), settled.fluid(), settled.floorX(), settled.floorZ());
    }

    /** The rim of the view is a sink of its own, which says nothing about where a river ends. */
    private static boolean insideView(WindowKey key, Reach reach) {
        int last = reach.xs().length - 1;
        float margin = 2f * MOST_RADIUS;
        float x = reach.xs()[last] - (key.wx() - 1) * WindowKey.SIZE;
        float z = reach.zs()[last] - (key.wz() - 1) * WindowKey.SIZE;
        float size = 3 * WindowKey.SIZE;
        return x > margin && z > margin && x < size - margin && z < size - margin;
    }

    private boolean dry(Reach reach, ShapedNetwork network, NaturalHeights open) {
        int last = reach.xs().length - 1;
        ReachStyle style = reach.style()[last];
        if (reach.downstreamId() != 0L || style == ReachStyle.MOUTH || style == ReachStyle.TIDAL || RiverEnds.lakeAtEnd(reach, network.ponds()) != null) {
            return false;
        }
        float x = reach.xs()[last];
        float z = reach.zs()[last];
        if (Math.round(open.height(Math.round(x), Math.round(z))) < settings.seaLevel()) {
            return false;
        }
        for (Pond pond : network.ponds()) {
            if (pond.mask().nearest(x, z, TOUCHING) != null) {
                return false;
            }
        }
        for (Reach other : network.reaches()) {
            if (other != reach && other.downstreamId() != reach.id() && covers(other, x, z)) {
                return false;
            }
        }
        return true;
    }

    /** The pool at the highest level that the land around the end of the river holds, or null where it holds none. */
    private Pond pool(Reach river, List<Reach> reaches, List<Pond> water) {
        int last = river.xs().length - 1;
        int x = Math.round(river.xs()[last]);
        int z = Math.round(river.zs()[last]);
        int step = fine.cell();
        HydrologySampleBuffer end = new HydrologySampleBuffer(1);
        fine.fill(Math.floorDiv(x + (step >> 1), step), Math.floorDiv(z + (step >> 1), step), 1, 1, end);
        if ((end.permission()[0] & HydrologySampleBuffer.ALLOW_PONDS) == 0) {
            return null;
        }
        float half = river.halfWidth()[last];
        float radius = Math.clamp(half * WIDENING + 2f, LEAST_RADIUS, MOST_RADIUS);
        double widest = radius * (1D + ROUGHNESS);
        int reach = (int) Math.ceil(widest) + 1;
        LatticeGround ground = LatticeGround.of(fine, x - reach - BANK, z - reach - BANK, x + reach + BANK, z + reach + BANK);
        List<Pond> near = near(water, x, z, widest);
        String fluid = end.fluidProfile()[0] == null ? river.tier().fluid() : end.fluidProfile()[0];
        int depth = Math.min(settings.ponds().shore().maxDepth(), 1 + (int) Math.ceil(radius / 4f));
        int lowest = Math.max(settings.seaLevel(), endLevel(river) - settings.deformation().maxFill());
        for (int level = endLevel(river); level >= lowest; level--) {
            PondMask mask = mask(new Site(x, z, half, radius, level, higher(river, reaches, level, x, z, widest), near), ground, reach);
            if (mask != null && mask.area() > Math.PI * half * half) {
                return new Pond(CellHash.mix(settings.seed(), SALT_POOL, x, z), PondKind.NATURAL, level, Math.max(settings.minY() + 1, level - depth),
                        x, z, level, mask, 0L, 0, fluid, x, z);
            }
        }
        return null;
    }

    /** The points of higher rivers that a pool of this size could come too near to: x, z and the squared distance to keep. */
    private static double[] higher(Reach river, List<Reach> reaches, int level, int x, int z, double widest) {
        DoubleArrayList points = new DoubleArrayList();
        for (Reach reach : reaches) {
            if (reach == river || reach.downstreamId() == river.id() || endLevel(reach) <= level) {
                continue;
            }
            for (int point = 0; point < reach.xs().length; point++) {
                double keep = reach.halfWidth()[point] + APART;
                double dx = reach.xs()[point] - x;
                double dz = reach.zs()[point] - z;
                if (dx * dx + dz * dz <= (widest + 1D + keep) * (widest + 1D + keep)) {
                    points.add(reach.xs()[point]);
                    points.add(reach.zs()[point]);
                    points.add(keep * keep);
                }
            }
        }
        return points.toDoubleArray();
    }

    private static List<Pond> near(List<Pond> ponds, int x, int z, double widest) {
        List<Pond> near = new ArrayList<>();
        for (Pond pond : ponds) {
            PondMask mask = pond.mask();
            double reach = widest + mask.step();
            if (mask.originX() - reach <= x && mask.originZ() - reach <= z
                    && mask.originX() + mask.width() * mask.step() + reach >= x && mask.originZ() + mask.depth() * mask.step() + reach >= z) {
                near.add(pond);
            }
        }
        return near;
    }

    private PondMask mask(Site site, LatticeGround ground, int reach) {
        int size = 2 * reach + 1;
        BitSet held = held(site, ground, reach);
        int mouth = Math.round(site.half() * MOUTH);
        for (int row = -mouth; row <= mouth; row++) {
            for (int column = -mouth; column <= mouth; column++) {
                if (row * row + column * column <= mouth * mouth && !held.get((reach + row) * size + reach + column)) {
                    return null;
                }
            }
        }
        int middle = reach * size + reach;
        long[] bits = new long[(size * size + 63) >>> 6];
        ArrayDeque<int[]> open = new ArrayDeque<>();
        open.add(new int[]{reach, reach});
        bits[middle >>> 6] |= 1L << middle;
        while (!open.isEmpty()) {
            int[] cell = open.poll();
            for (int[] side : SIDES) {
                int i = cell[0] + side[0];
                int j = cell[1] + side[1];
                int index = j * size + i;
                if (i <= 0 || j <= 0 || i >= size - 1 || j >= size - 1 || !held.get(index)) {
                    continue;
                }
                held.clear(index);
                if (holds(site, site.x() + i - reach, site.z() + j - reach)) {
                    bits[index >>> 6] |= 1L << index;
                    open.add(new int[]{i, j});
                }
            }
        }
        return new PondMask(site.x() - reach, site.z() - reach, 1, size, size, bits);
    }

    /** The columns with a bank of ground around them that stands as high as the water. */
    private static BitSet held(Site site, LatticeGround ground, int reach) {
        int size = 2 * reach + 1;
        BitSet held = new BitSet(size * size);
        held.set(0, size * size);
        for (int j = -BANK; j < size + BANK; j++) {
            for (int i = -BANK; i < size + BANK; i++) {
                if (Math.round(ground.height(site.x() + i - reach, site.z() + j - reach)) >= site.level()) {
                    continue;
                }
                for (int row = Math.max(0, j - BANK); row <= Math.min(size - 1, j + BANK); row++) {
                    int across = (int) Math.sqrt(BANK * BANK - (row - j) * (row - j));
                    int from = Math.max(0, i - across);
                    int to = Math.min(size, i + across + 1);
                    if (from < to) {
                        held.clear(row * size + from, row * size + to);
                    }
                }
            }
        }
        return held;
    }

    private boolean holds(Site site, int x, int z) {
        double scale = SHORE_FEATURES / site.radius();
        double edge = site.radius() * (1D + ROUGHNESS * Math.clamp(shore.noiseSigned(x * scale, z * scale), -1D, 1D));
        if (Math.hypot(x - site.x(), z - site.z()) > edge) {
            return false;
        }
        for (Pond pond : site.water()) {
            if (pond.mask().contains(x, z)) {
                return false;
            }
        }
        double[] higher = site.higher();
        for (int point = 0; point < higher.length; point += 3) {
            double dx = higher[point] - x;
            double dz = higher[point + 1] - z;
            if (dx * dx + dz * dz <= higher[point + 2]) {
                return false;
            }
        }
        return !fine.source().closed().contains(x, z);
    }

    private static boolean covers(Reach reach, float x, float z) {
        for (int point = 0; point < reach.xs().length; point++) {
            double dx = reach.xs()[point] - x;
            double dz = reach.zs()[point] - z;
            double half = reach.halfWidth()[point];
            if (dx * dx + dz * dz <= half * half) {
                return true;
            }
        }
        return false;
    }

    private static int endLevel(Reach reach) {
        return reach.grade()[reach.grade().length - 1];
    }

    private record Site(int x, int z, float half, float radius, int level, double[] higher, List<Pond> water) {
    }
}
