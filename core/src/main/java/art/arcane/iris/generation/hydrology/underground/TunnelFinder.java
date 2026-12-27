package art.arcane.iris.generation.hydrology.underground;

import art.arcane.iris.generation.hydrology.grid.CavePassages;
import art.arcane.iris.generation.hydrology.grid.CellHash;

import java.util.ArrayDeque;
import java.util.ArrayList;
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

    private final PassageBlocks passages;
    private final RockCover cover;
    private final int worldHeight;

    TunnelFinder(CavePassages passages, RockCover cover, int worldHeight) {
        this.passages = new PassageBlocks(passages, cover, worldHeight);
        this.cover = cover;
        this.worldHeight = worldHeight;
    }

    private record Spot(int x, int y, int z, float away) {
    }

    @FunctionalInterface
    private interface Blocks {
        boolean open(int x, int y, int z);
    }

    /** The passages around a landing between two heights, without what other caves leave closed around the water. */
    private static final class Openings {
        private final int low;
        private final int layers;
        private final Blocks source;
        private final List<WaterCave> caves;
        private final double least;
        private final Map<Long, WaterCaveCorridor> corridors = new HashMap<>();
        private final Set<Long> pockets = new HashSet<>();
        private final Set<Long> passages = new HashSet<>();

        /** @param least how freely caves have to open a block near {@code caves} for it to count, see {@link WaterCaveCorridor#openness} */
        private Openings(int low, int layers, Blocks source, List<WaterCave> caves, double least) {
            this.low = low;
            this.layers = layers;
            this.source = source;
            this.caves = caves;
            this.least = least;
        }

        private boolean open(int x, int y, int z) {
            return y >= low && y < low + layers && source.open(x, y, z)
                    && corridors.computeIfAbsent((long) (x >> 4) << 32 | (z >> 4) & 0xFFFFFFFFL, key -> WaterCaveCorridor.of(caves, x >> 4, z >> 4))
                    .openness(x & 15, y, z & 15) >= least;
        }

        /** What stays open once a cave has its dry tunnel, which keeps the rock it runs on. */
        private Openings besideTunnelOf(WaterCave cave) {
            return new Openings(low, layers, this::open, List.of(cave), NARROWED);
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

    /** @param caves every water cave the tunnel has to stay clear of, the one it starts in included */
    WaterCave.Tunnel find(WaterCave cave, List<WaterCave> caves) {
        WaterCave.Arm arm = cave.main();
        int last = arm.last();
        float startX = arm.xs()[last];
        float startZ = arm.zs()[last];
        int floor = Math.max(cave.level() + 1, (int) Math.ceil(arm.centre()[last] - arm.floor()[last]) + 1);
        float flat = arm.halfWidth()[last] * 1.2f + 2f;
        WaterCaveShape shape = new WaterCaveShape(cave);
        int span = (int) Math.ceil(SLOPE * MAX_WAY);
        int low = Math.max(0, floor - span - 1);
        int layers = Math.min(worldHeight - 1, floor + span + HEADROOM) - low + 1;
        if (layers <= HEADROOM) {
            return null;
        }
        Openings openings = new Openings(low, layers, passages::open, caves, 1D);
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

    private List<Spot> spots(Openings openings, float startX, float startZ, int floor, float flat, List<WaterCave> caves) {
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

    private void collect(Openings openings, int chunkX, int chunkZ, float startX, float startZ, int floor, float flat, List<WaterCave> caves,
                         List<Spot> found) {
        int originX = chunkX << 4;
        int originZ = chunkZ << 4;
        int highest = openings.low + openings.layers - HEADROOM - 1;
        float climbs = -1f;
        float[] climb = new float[CHUNK * CHUNK];
        for (int lz = 1; lz < CHUNK - 1; lz += 2) {
            for (int lx = 1; lx < CHUNK - 1; lx += 2) {
                float away = away(originX + lx, originZ + lz, startX, startZ);
                boolean within = away >= MIN_WAY && away <= MAX_WAY;
                climb[lz * CHUNK + lx] = within ? SLOPE * Math.max(0f, away - flat - PAST) : -1f;
                climbs = Math.max(climbs, climb[lz * CHUNK + lx]);
            }
        }
        if (climbs < 0f || !passages.any(chunkX, chunkZ, Math.max(openings.low, floor - (int) climbs - 1),
                Math.min(highest, floor + (int) climbs) + HEADROOM - 1)) {
            return;
        }
        for (int lz = 1; lz < CHUNK - 1; lz += 2) {
            for (int lx = 1; lx < CHUNK - 1; lx += 2) {
                int reach = (int) climb[lz * CHUNK + lx];
                if (climb[lz * CHUNK + lx] < 0f) {
                    continue;
                }
                int x = originX + lx;
                int z = originZ + lz;
                boolean dry = false;
                for (int y = Math.max(openings.low + 1, floor - reach); y <= Math.min(highest, floor + reach); y++) {
                    if (stands(openings, x, y, z)) {
                        if (!dry && besideWater(caves, x, z, CLOSED)) {
                            break;
                        }
                        dry = true;
                        if (openings.leadsOn(x, y, z)) {
                            found.add(new Spot(x, y, z, away(x, z, startX, startZ) + 0.5f * Math.abs(y - floor)));
                        }
                    }
                }
            }
        }
    }

    private static float away(int x, int z, float startX, float startZ) {
        return (float) Math.hypot(x + 0.5f - startX, z + 0.5f - startZ);
    }

    private static boolean stands(Openings openings, int x, int y, int z) {
        if (!openings.open(x, y, z) || openings.open(x, y - 1, z)) {
            return false;
        }
        for (int up = 0; up < HEADROOM; up++) {
            if (!openings.open(x, y + up, z) || !openings.open(x + 1, y + up, z) || !openings.open(x - 1, y + up, z)
                    || !openings.open(x, y + up, z + 1) || !openings.open(x, y + up, z - 1)) {
                return false;
            }
        }
        return true;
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
        int level = cave.cave().level();
        for (int point = 1; point < way.xs().length; point++) {
            int x = (int) Math.floor(way.xs()[point]);
            int z = (int) Math.floor(way.zs()[point]);
            if (level < way.floor()[point] && cave.inside(x, level, z)) {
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
                        boolean dry = arm.centre()[station] - arm.floor()[station] >= cave.level();
                        boolean harmless = cave == own && (dry || low >= cave.level());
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
