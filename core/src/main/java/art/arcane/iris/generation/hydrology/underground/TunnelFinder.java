package art.arcane.iris.generation.hydrology.underground;

import art.arcane.iris.generation.hydrology.grid.CavePassages;
import art.arcane.iris.generation.hydrology.grid.CellHash;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.BitSet;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Finds a dry way from the landing at the end of a water cave into the cave passages of the pack. */
final class TunnelFinder {
    private static final int CHUNK = 16;
    private static final int RINGS = 4;
    private static final int HEADROOM = 3;
    private static final int TARGETS = 10;
    private static final int TARGET_SPACING = 8;
    private static final int PAST = 3;
    /** Blocks a passage has to run on from the end of the tunnel, so that no tunnel ends in a pocket. */
    private static final int LEADS_ON = 24;
    /** The rock a tunnel keeps is thin, so caves still open most blocks that it only narrows. */
    private static final double NARROWED = 0.2D;
    private static final int[][] AROUND = {{1, 0, 0}, {-1, 0, 0}, {0, 0, 1}, {0, 0, -1}, {0, 1, 0}, {0, -1, 0}};
    private static final float STEP = 3f;
    private static final float SLOPE = 0.6f;
    private static final float MIN_WAY = 14f;
    private static final float MAX_WAY = RINGS * CHUNK;
    private static final float ROCK_OVER = 3f;
    private static final float WALL = 3f;
    /** Other caves close this far from the walls of a water cave. */
    private static final float CLOSED = 12f;
    private static final float HALF_WIDTH_MIN = 1.7f;
    private static final float HALF_WIDTH_SPAN = 0.7f;
    private static final float HEIGHT_MIN = 3.3f;
    private static final float HEIGHT_SPAN = 1f;
    private static final float[] SWAYS = {0.14f, -0.14f, 0f, 0.28f, -0.28f};
    private static final long SALT_SIZE = 0x54554e53495a45L;

    private final CavePassages passages;
    private final RockCover cover;
    private final int worldHeight;

    TunnelFinder(CavePassages passages, RockCover cover, int worldHeight) {
        this.passages = passages;
        this.cover = cover;
        this.worldHeight = worldHeight;
    }

    private record Spot(int x, int y, int z, float away) {
    }

    /** The passages around a landing between two heights, without what other caves leave closed around the water. */
    private final class Openings {
        private final int low;
        private final int layers;
        private final CavePassages source;
        private final List<WaterCave> caves;
        private final double least;
        private final Map<Long, BitSet> chunks = new HashMap<>();
        private final Set<Long> pockets = new HashSet<>();
        private final Set<Long> passages = new HashSet<>();

        /** @param least how freely caves have to open a block near {@code caves} for it to count, see {@link WaterCaveCorridor#openness} */
        private Openings(int low, int layers, CavePassages source, List<WaterCave> caves, double least) {
            this.low = low;
            this.layers = layers;
            this.source = source;
            this.caves = caves;
            this.least = least;
        }

        private BitSet chunk(int chunkX, int chunkZ) {
            return chunks.computeIfAbsent((long) chunkX << 32 | chunkZ & 0xFFFFFFFFL, key -> carved(chunkX, chunkZ));
        }

        private BitSet carved(int chunkX, int chunkZ) {
            BitSet open = new BitSet(CHUNK * CHUNK * layers);
            float ground = cover.ground((chunkX << 4) + 8, (chunkZ << 4) + 8, 8f);
            if (ground != Float.NEGATIVE_INFINITY) {
                int[] surface = new int[CHUNK * CHUNK];
                Arrays.fill(surface, (int) Math.floor(ground));
                WaterCaveCorridor corridor = WaterCaveCorridor.of(caves, chunkX, chunkZ);
                source.open(chunkX, chunkZ, surface, (localX, y, localZ) -> {
                    if (y >= low && y < low + layers && corridor.openness(localX, y, localZ) >= least) {
                        open.set(cell(localX, y - low, localZ));
                    }
                });
            }
            return open;
        }

        private boolean open(int x, int y, int z) {
            return y >= low && y < low + layers && chunk(x >> 4, z >> 4).get(cell(x & 15, y - low, z & 15));
        }

        /** What stays open once a cave has its dry tunnel, which keeps the rock it runs on. */
        private Openings besideTunnelOf(WaterCave cave) {
            return new Openings(low, layers, (chunkX, chunkZ, surface, opened) -> chunk(chunkX, chunkZ).stream()
                    .forEach(cell -> opened.open(cell % CHUNK, low + cell / (CHUNK * CHUNK), cell / CHUNK % CHUNK)), List.of(cave), NARROWED);
        }

        /** Whether an open block belongs to a passage that runs on, and not to a pocket. */
        private boolean leadsOn(int fromX, int fromY, int fromZ) {
            ArrayDeque<Long> ahead = new ArrayDeque<>();
            Set<Long> seen = new HashSet<>();
            ahead.add(CavePos.pack(fromX, fromY, fromZ));
            seen.add(ahead.peek());
            while (!ahead.isEmpty()) {
                long at = ahead.poll();
                int x = CavePos.x(at);
                int y = CavePos.y(at);
                int z = CavePos.z(at);
                if (pockets.contains(at)) {
                    return false;
                }
                if (passages.contains(at) || Math.max(Math.abs(x - fromX), Math.abs(z - fromZ)) >= LEADS_ON) {
                    passages.addAll(seen);
                    return true;
                }
                for (int[] side : AROUND) {
                    if (open(x + side[0], y + side[1], z + side[2])) {
                        long next = CavePos.pack(x + side[0], y + side[1], z + side[2]);
                        if (seen.add(next)) {
                            ahead.add(next);
                        }
                    }
                }
            }
            pockets.addAll(seen);
            return false;
        }
    }

    /**
     * @param caves  every water cave the tunnel has to stay clear of, the one it starts in included
     * @param lowest the lowest block the tunnel may open
     */
    WaterCave.Tunnel find(WaterCave cave, List<WaterCave> caves, int lowest) {
        WaterCave.Arm arm = cave.main();
        int last = arm.last();
        float startX = arm.xs()[last];
        float startZ = arm.zs()[last];
        int floor = Math.max(arm.level()[last] + 1, (int) Math.ceil(arm.centre()[last] - arm.floor()[last]) + 1);
        float flat = arm.halfWidth()[last] * 1.2f + 2f;
        WaterCaveShape shape = new WaterCaveShape(cave);
        int span = (int) Math.ceil(SLOPE * MAX_WAY);
        int low = Math.max(Math.max(1, lowest) - 1, floor - span - 1);
        int layers = Math.min(worldHeight - 1, floor + span + HEADROOM) - low + 1;
        if (layers <= HEADROOM) {
            return null;
        }
        Openings openings = new Openings(low, layers, passages, caves, 1D);
        for (Spot spot : spots(openings, startX, startZ, floor, flat, caves)) {
            for (int sway = 0; sway < SWAYS.length; sway++) {
                float side = (cave.id() & 1L) == 0L ? SWAYS[sway] : -SWAYS[sway];
                WaterCave.Tunnel way = way(cave, startX, startZ, floor, flat, spot, side);
                if (clear(way, cave, caves) && !crossesWater(way, shape)
                        && openings.besideTunnelOf(cave.leadingOn(way)).leadsOn(spot.x(), spot.y(), spot.z())) {
                    return way;
                }
            }
        }
        return null;
    }

    private static List<Spot> spots(Openings openings, float startX, float startZ, int floor, float flat, List<WaterCave> caves) {
        List<Spot> found = new ArrayList<>();
        int chunkX = Math.floorDiv((int) Math.floor(startX), CHUNK);
        int chunkZ = Math.floorDiv((int) Math.floor(startZ), CHUNK);
        for (int ring = 0; ring <= RINGS; ring++) {
            for (int dz = -ring; dz <= ring; dz++) {
                for (int dx = -ring; dx <= ring; dx++) {
                    if (Math.max(Math.abs(dx), Math.abs(dz)) == ring) {
                        collect(openings, chunkX + dx, chunkZ + dz, startX, startZ, floor, flat, caves, found);
                    }
                }
            }
            if (found.size() >= TARGETS && ring > 0) {
                break;
            }
        }
        found.sort(Comparator.comparingDouble(Spot::away).thenComparingInt(Spot::x).thenComparingInt(Spot::z).thenComparingInt(Spot::y));
        List<Spot> kept = new ArrayList<>();
        for (Spot spot : found) {
            boolean spread = true;
            for (Spot other : kept) {
                spread &= Math.hypot(other.x() - spot.x(), other.z() - spot.z()) >= TARGET_SPACING;
            }
            if (spread) {
                kept.add(spot);
                if (kept.size() == TARGETS) {
                    break;
                }
            }
        }
        return kept;
    }

    private static void collect(Openings openings, int chunkX, int chunkZ, float startX, float startZ, int floor, float flat, List<WaterCave> caves,
                                List<Spot> found) {
        int originX = chunkX << 4;
        int originZ = chunkZ << 4;
        BitSet open = openings.chunk(chunkX, chunkZ);
        if (open.isEmpty()) {
            return;
        }
        for (int lz = 1; lz < CHUNK - 1; lz += 2) {
            for (int lx = 1; lx < CHUNK - 1; lx += 2) {
                int x = originX + lx;
                int z = originZ + lz;
                float away = (float) Math.hypot(x + 0.5f - startX, z + 0.5f - startZ);
                if (away < MIN_WAY || away > MAX_WAY || besideWater(caves, x, z, CLOSED)) {
                    continue;
                }
                float climb = SLOPE * Math.max(0f, away - flat - PAST);
                for (int layer = 1; layer < openings.layers - HEADROOM; layer++) {
                    int y = openings.low + layer;
                    if (Math.abs(y - floor) <= climb && stands(open, lx, layer, lz) && openings.leadsOn(x, y, z)) {
                        found.add(new Spot(x, y, z, away + 0.5f * Math.abs(y - floor)));
                    }
                }
            }
        }
    }

    private static boolean stands(BitSet open, int lx, int layer, int lz) {
        if (open.get(cell(lx, layer - 1, lz))) {
            return false;
        }
        for (int up = 0; up < HEADROOM; up++) {
            if (!open.get(cell(lx, layer + up, lz)) || !open.get(cell(lx + 1, layer + up, lz)) || !open.get(cell(lx - 1, layer + up, lz))
                    || !open.get(cell(lx, layer + up, lz + 1)) || !open.get(cell(lx, layer + up, lz - 1))) {
                return false;
            }
        }
        return true;
    }

    private static int cell(int localX, int layer, int localZ) {
        return (layer * CHUNK + localZ) * CHUNK + localX;
    }

    private static boolean besideWater(List<WaterCave> caves, float x, float z, float distance) {
        for (WaterCave cave : caves) {
            for (WaterCave.Arm arm : cave.arms()) {
                for (int point = 0; point < arm.xs().length; point++) {
                    if (Math.hypot(arm.xs()[point] - x, arm.zs()[point] - z) < WaterCaveCorridor.wall(cave, arm, point) + distance) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    private static WaterCave.Tunnel way(WaterCave cave, float startX, float startZ, int floor, float flat, Spot spot, float sway) {
        float dx = spot.x() + 0.5f - startX;
        float dz = spot.z() + 0.5f - startZ;
        float away = (float) Math.hypot(dx, dz);
        int points = Math.max(3, Math.round(away / STEP) + 1);
        float[] xs = new float[points + 1];
        float[] zs = new float[points + 1];
        float[] floors = new float[points + 1];
        for (int point = 0; point < points; point++) {
            float share = point / (points - 1f);
            float aside = sway * away * (float) StrictMath.sin(Math.PI * share);
            xs[point] = startX + share * dx - aside * dz / away;
            zs[point] = startZ + share * dz + aside * dx / away;
            float down = Math.clamp((share * away - flat) / Math.max(1f, away - flat), 0f, 1f);
            floors[point] = floor + down * (spot.y() - floor);
        }
        xs[points] = xs[points - 1] + PAST * dx / away;
        zs[points] = zs[points - 1] + PAST * dz / away;
        floors[points] = spot.y();
        float size = (float) CellHash.unit(CellHash.mix(cave.id(), SALT_SIZE, spot.x(), spot.z()));
        return new WaterCave.Tunnel(xs, zs, floors, HALF_WIDTH_MIN + size * HALF_WIDTH_SPAN, HEIGHT_MIN + size * HEIGHT_SPAN);
    }

    /** Whether the way starts out over the water of its own cave, which nobody could walk. */
    private static boolean crossesWater(WaterCave.Tunnel way, WaterCaveShape cave) {
        for (int point = 1; point < way.xs().length; point++) {
            int x = (int) Math.floor(way.xs()[point]);
            int z = (int) Math.floor(way.zs()[point]);
            int head = cave.head(x, z);
            if (head < way.floor()[point] && cave.inside(x, head, z)) {
                return true;
            }
        }
        return false;
    }

    /** Whether the way has rock around it. It may run into its own cave above the water. */
    private boolean clear(WaterCave.Tunnel way, WaterCave own, List<WaterCave> caves) {
        for (int point = 0; point < way.xs().length; point++) {
            float x = way.xs()[point];
            float z = way.zs()[point];
            float low = way.floor()[point] - 1f;
            float top = way.floor()[point] + way.height();
            float over = Math.min(cover.ground(x, z, way.halfWidth() + 2f), cover.bed(x, z, way.halfWidth() + 2f));
            if (top + ROCK_OVER > over) {
                return false;
            }
            for (WaterCave cave : caves) {
                for (WaterCave.Arm arm : cave.arms()) {
                    for (int station = 0; station < arm.xs().length; station++) {
                        boolean dry = arm.centre()[station] - arm.floor()[station] >= arm.level()[station];
                        boolean harmless = cave == own && (dry || low >= arm.level()[station]);
                        boolean level = low <= arm.centre()[station] + arm.roof()[station] + WALL
                                && top >= arm.centre()[station] - arm.floor()[station] - WALL;
                        if (level && !harmless && Math.hypot(arm.xs()[station] - x, arm.zs()[station] - z)
                                < WaterCaveCorridor.wall(cave, arm, station) + way.halfWidth() + WALL) {
                            return false;
                        }
                    }
                }
            }
        }
        return true;
    }
}
