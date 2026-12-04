package art.arcane.iris.generation.hydrology.raster;

import art.arcane.iris.generation.hydrology.config.IrisBankStyle;
import art.arcane.iris.generation.hydrology.config.IrisHydrology;
import art.arcane.iris.generation.hydrology.config.IrisHydrologyMaterials;
import art.arcane.iris.generation.hydrology.plan.HydrologySettings;
import art.arcane.iris.generation.hydrology.plan.IndexedWindow;
import art.arcane.iris.generation.hydrology.plan.RegionKey;
import art.arcane.iris.generation.hydrology.plan.RegionPlan;
import art.arcane.iris.generation.hydrology.plan.WindowKey;
import art.arcane.iris.generation.hydrology.plan.WindowPlan;
import art.arcane.iris.generation.hydrology.water.HydrologyTier;
import art.arcane.iris.generation.hydrology.water.Pond;
import art.arcane.iris.generation.hydrology.water.PondKind;
import art.arcane.iris.generation.hydrology.water.PondMask;
import art.arcane.iris.generation.hydrology.water.Reach;
import art.arcane.iris.generation.hydrology.water.ReachStyle;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.IntBinaryOperator;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

final class ChunkWaterRasterFixtures {
    static final long SEED = 1337L;
    static final int SEA_LEVEL = 40;
    static final int MIN_Y = -64;
    static final int MAX_Y = 320;
    static final float SPACING = 2f;

    private ChunkWaterRasterFixtures() {
    }

    static Reach straight(long id, HydrologyTier tier, float z, int head, ReachStyle style) {
        int points = 9;
        float[] xs = new float[points];
        float[] zs = new float[points];
        int[] grade = new int[points];
        float[] halfWidth = new float[points];
        float[] depth = new float[points];
        ReachStyle[] styles = new ReachStyle[points];
        for (int point = 0; point < points; point++) {
            xs[point] = -16f + point * 8f;
            zs[point] = z;
            grade[point] = head;
            halfWidth[point] = 3f;
            depth[point] = 2f;
            styles[point] = style;
        }
        return new Reach(id, tier, 0L, xs, zs, grade, halfWidth, depth, styles, 30000f);
    }

    static long column(int x, int z) {
        return ((long) x << 32) | (z & 0xFFFFFFFFL);
    }

    static int assertHeadsFollowThePlan(String label, Reach feeder, Reach downstream, long seed, int minX, int maxX) {
        Scene scene = new Scene(seededSettings(seed), (x, z) -> 130).reach(feeder).reach(downstream);
        BrinkRule plan = new BrinkRule(seed, feeder);
        int reach = (int) feeder.halfWidth()[0];
        int cells = 0;
        for (int z = 200 - reach; z <= 200 + reach; z++) {
            int previous = Integer.MAX_VALUE;
            for (int x = minX; x <= maxX; x++) {
                if (scene.water(x, z)) {
                    assertEquals(label + "head at " + x + "," + z, plan.head(x, z), scene.head(x, z));
                    assertTrue(label + "water rises from " + previous + " to " + scene.head(x, z) + " at " + x + "," + z, scene.head(x, z) <= previous);
                    previous = scene.head(x, z);
                    cells++;
                }
            }
        }
        return cells;
    }

    static final class BrinkRule {
        private final ReachGeometry.Lookup brinks;
        private final ReachSegments segments = new ReachSegments(64);
        private final ReachCursor cursor;
        private final ReachCursor straight = new ReachCursor();

        BrinkRule(long seed, Reach... reaches) {
            brinks = new ReachGeometry.Lookup(seed, SEA_LEVEL);
            cursor = new ReachCursor(brinks);
            for (Reach reach : reaches) {
                segments.addAll(reach);
            }
        }

        ReachStyle style(double x, double z) {
            segments.nearest(x, z, ReachSegments.Scope.CHANNEL, cursor);
            return cursor.channel.reach.style()[brinks.point(cursor.channel)];
        }

        int head(double x, double z) {
            segments.nearest(x, z, ReachSegments.Scope.CHANNEL, cursor);
            return cursor.channel.reach == null ? Integer.MIN_VALUE : brinks.head(cursor.channel);
        }

        int straightHead(double x, double z) {
            segments.nearest(x, z, ReachSegments.Scope.CHANNEL, straight);
            return straight.channel.reach == null ? Integer.MIN_VALUE : WaterHeads.snap(straight.channel.grade(), SEA_LEVEL, straight.channel.reach.tier().stepHeight());
        }
    }

    static HydrologySettings seededSettings(long seed) {
        return HydrologySettings.compile(new IrisHydrology(), seed, SEA_LEVEL, MIN_Y, MAX_Y);
    }

    static Reach mouthed(Reach drawn, float coastX) {
        ReachStyle[] style = drawn.style().clone();
        for (int point = 0; point < style.length; point++) {
            style[point] = drawn.xs()[point] >= coastX ? ReachStyle.MOUTH : ReachStyle.RUN;
        }
        return new Reach(drawn.id(), drawn.tier(), drawn.downstreamId(), drawn.xs(), drawn.zs(), drawn.grade(), drawn.halfWidth(), drawn.depth(),
                style, drawn.catchment());
    }

    static HydrologySettings settings(IrisHydrology config) {
        return HydrologySettings.compile(config, SEED, SEA_LEVEL, MIN_Y, MAX_Y);
    }

    static Reach stepped(long id, HydrologyTier tier) {
        return line(id, tier, 0L, -48f, 8f, 120f, 8f, (x, z) -> x < 40f ? 100 - Math.floorDiv((int) Math.floor(x) + 40, 8) : 83);
    }

    static HydrologyTier tier(String name, float halfWidth, float depthRatio, int bankBand, IrisBankStyle style) {
        return new HydrologyTier(name, 0f, halfWidth, halfWidth, 0f, depthRatio, 1, true, 6, 2, bankBand, style,
                new HydrologyTier.Estuary(48, 2.5f), new HydrologyTier.Delta(0, 35f, 64), new IrisHydrologyMaterials(), "water", List.of());
    }

    static Reach line(long id, HydrologyTier tier, long downstreamId, float startX, float startZ, float endX, float endZ, Grade grade) {
        double length = Math.hypot(endX - startX, endZ - startZ);
        int points = Math.max(2, (int) Math.round(length / SPACING) + 1);
        float[] xs = new float[points];
        float[] zs = new float[points];
        int[] grades = new int[points];
        float[] halfWidth = new float[points];
        float[] depth = new float[points];
        ReachStyle[] style = new ReachStyle[points];
        for (int point = 0; point < points; point++) {
            float t = point / (float) (points - 1);
            xs[point] = point == points - 1 ? endX : startX + (endX - startX) * t;
            zs[point] = point == points - 1 ? endZ : startZ + (endZ - startZ) * t;
            grades[point] = grade.at(xs[point], zs[point]);
            halfWidth[point] = tier.minHalfWidth();
            depth[point] = tier.depth(tier.minHalfWidth());
            int drop = point == 0 ? 0 : grades[point - 1] - grades[point];
            style[point] = drop >= tier.waterfallMinDrop() ? ReachStyle.WATERFALL
                    : drop >= 2 ? ReachStyle.CASCADE : drop == 1 ? ReachStyle.RIFFLE : ReachStyle.RUN;
        }
        return new Reach(id, tier, downstreamId, xs, zs, grades, halfWidth, depth, style, 1000f);
    }

    static void assertWindowOrderFree(Scene scene, int fromChunkX, int toChunkX, int chunkZ) {
        for (int chunkX = fromChunkX; chunkX <= toChunkX; chunkX++) {
            List<IndexedWindow> reversed = new ArrayList<>(scene.windows(chunkX, chunkZ));
            Collections.reverse(reversed);
            ChunkWaterRaster backward = new ChunkRasterizer(scene.settings, ChannelFluids.TIER).rasterize(chunkX, chunkZ,
                    scene.natural::applyAsInt, reversed, scene.regions(chunkX, chunkZ));
            ChunkWaterRaster forward = scene.raster(chunkX, chunkZ);
            for (int lz = 0; lz < 16; lz++) {
                for (int lx = 0; lx < 16; lx++) {
                    assertEquals("head in chunk " + chunkX + "," + chunkZ, forward.waterHead(lx, lz), backward.waterHead(lx, lz));
                    assertEquals("terrain in chunk " + chunkX + "," + chunkZ, forward.terrainHeight(lx, lz), backward.terrainHeight(lx, lz));
                    assertEquals("role in chunk " + chunkX + "," + chunkZ, forward.role(lx, lz), backward.role(lx, lz));
                }
            }
        }
    }

    static Pond pond(long id, PondKind kind, int level, PondMask mask, int floorX, int floorZ, int damRaise) {
        return new Pond(id, kind, level, level - 8, floorX, floorZ, level + 1.5f, mask, 0L, damRaise, "water", floorX, floorZ);
    }

    static PondMask circle(int centreX, int centreZ, int radius, int step) {
        int originX = Math.floorDiv(centreX - radius, step) * step - step;
        int originZ = Math.floorDiv(centreZ - radius, step) * step - step;
        int width = (centreX + radius - originX) / step + 2;
        int depth = (centreZ + radius - originZ) / step + 2;
        long[] bits = new long[(width * depth + 63) >>> 6];
        for (int j = 0; j < depth; j++) {
            for (int i = 0; i < width; i++) {
                if (Math.hypot(originX + i * step - centreX, originZ + j * step - centreZ) <= radius) {
                    int index = j * width + i;
                    bits[index >>> 6] |= 1L << index;
                }
            }
        }
        return new PondMask(originX, originZ, step, width, depth, bits);
    }

    static List<RegionPlan> regions(int chunkX, int chunkZ, List<Pond> lakes) {
        List<RegionPlan> plans = new ArrayList<>();
        for (RegionKey key : ChunkRasterizer.lakeRegions(chunkX, chunkZ)) {
            List<Pond> owned = new ArrayList<>();
            for (Pond lake : lakes) {
                if (key.equals(RegionKey.containing(lake.floorX(), lake.floorZ()))) {
                    owned.add(lake);
                }
            }
            plans.add(new RegionPlan(key, List.of(), owned));
        }
        return plans;
    }

    static double nearest(List<int[]> columns, int x, int z) {
        double best = Double.POSITIVE_INFINITY;
        for (int[] column : columns) {
            best = Math.min(best, Math.hypot(column[0] - x, column[1] - z));
        }
        return best;
    }

    static long pack(int x, int z) {
        return ((long) x << 32) | (z & 0xffffffffL);
    }

    interface Grade {
        int at(float x, float z);
    }

    static final class Scene {
        final HydrologySettings settings;
        final IntBinaryOperator natural;
        private final ChunkRasterizer rasterizer;
        private final List<Reach> reaches = new ArrayList<>();
        private final List<Pond> ponds = new ArrayList<>();
        private final List<Pond> lakes = new ArrayList<>();
        private final Map<WindowKey, IndexedWindow> windows = new HashMap<>();
        private final Map<Long, ChunkWaterRaster> rasters = new HashMap<>();
        private boolean lakesInEveryRegion;

        Scene(HydrologySettings settings, IntBinaryOperator natural) {
            this.settings = settings;
            this.natural = natural;
            this.rasterizer = new ChunkRasterizer(settings, ChannelFluids.TIER);
        }

        Scene reach(Reach reach) {
            reaches.add(reach);
            return this;
        }

        Scene pond(Pond pond) {
            ponds.add(pond);
            return this;
        }

        Scene lake(Pond lake) {
            lakes.add(lake);
            return this;
        }

        Scene lakesInEveryRegion() {
            lakesInEveryRegion = true;
            return this;
        }

        ChunkWaterRaster raster(int chunkX, int chunkZ) {
            return rasters.computeIfAbsent(pack(chunkX, chunkZ),
                    key -> rasterizer.rasterize(chunkX, chunkZ, natural::applyAsInt, windows(chunkX, chunkZ), regions(chunkX, chunkZ)));
        }

        List<IndexedWindow> windows(int chunkX, int chunkZ) {
            WindowKey own = WindowKey.containing(chunkX * 16, chunkZ * 16);
            List<IndexedWindow> around = new ArrayList<>();
            for (int dz = -1; dz <= 1; dz++) {
                for (int dx = -1; dx <= 1; dx++) {
                    around.add(window(new WindowKey(own.wx() + dx, own.wz() + dz)));
                }
            }
            return around;
        }

        IndexedWindow window(WindowKey key) {
            return windows.computeIfAbsent(key, ignored -> {
                List<Reach> owned = new ArrayList<>();
                for (Reach reach : reaches) {
                    int last = reach.xs().length - 1;
                    if (key.equals(WindowKey.containing((int) Math.floor(reach.xs()[last]), (int) Math.floor(reach.zs()[last])))) {
                        owned.add(reach);
                    }
                }
                List<Pond> ownedPonds = new ArrayList<>();
                for (Pond pond : ponds) {
                    if (key.equals(WindowKey.containing(pond.floorX(), pond.floorZ()))) {
                        ownedPonds.add(pond);
                    }
                }
                return new IndexedWindow(new WindowPlan(key, owned, ownedPonds), ReachIndex.build(key, owned, ownedPonds));
            });
        }

        List<RegionPlan> regions(int chunkX, int chunkZ) {
            if (!lakesInEveryRegion) {
                return ChunkWaterRasterFixtures.regions(chunkX, chunkZ, lakes);
            }
            List<RegionPlan> plans = new ArrayList<>();
            for (RegionKey key : ChunkRasterizer.lakeRegions(chunkX, chunkZ)) {
                plans.add(new RegionPlan(key, List.of(), lakes));
            }
            return plans;
        }

        ChunkWaterRaster at(int x, int z) {
            return raster(Math.floorDiv(x, 16), Math.floorDiv(z, 16));
        }

        int terrain(int x, int z) {
            ChunkWaterRaster raster = at(x, z);
            return raster.empty() ? natural.applyAsInt(x, z) : raster.terrainHeight(Math.floorMod(x, 16), Math.floorMod(z, 16));
        }

        int head(int x, int z) {
            return at(x, z).waterHead(Math.floorMod(x, 16), Math.floorMod(z, 16));
        }

        boolean water(int x, int z) {
            return head(x, z) != Integer.MIN_VALUE;
        }

        WaterRole role(int x, int z) {
            return at(x, z).role(Math.floorMod(x, 16), Math.floorMod(z, 16));
        }

        long feature(int x, int z) {
            return at(x, z).featureId(Math.floorMod(x, 16), Math.floorMod(z, 16));
        }

        HydrologyTier tier(int x, int z) {
            return at(x, z).tier(Math.floorMod(x, 16), Math.floorMod(z, 16));
        }

        String fluid(int x, int z) {
            return at(x, z).fluid(Math.floorMod(x, 16), Math.floorMod(z, 16));
        }

        int shore(int x, int z) {
            return at(x, z).shoreDistance(Math.floorMod(x, 16), Math.floorMod(z, 16));
        }

        int cave(int x, int z) {
            return at(x, z).caveCeiling(Math.floorMod(x, 16), Math.floorMod(z, 16));
        }

        int leaks(int minX, int minZ, int maxX, int maxZ) {
            int[] dx = {1, -1, 0, 0};
            int[] dz = {0, 0, 1, -1};
            int leaks = 0;
            for (int x = minX; x <= maxX; x++) {
                for (int z = minZ; z <= maxZ; z++) {
                    if (!water(x, z)) {
                        continue;
                    }
                    int surface = head(x, z);
                    for (int side = 0; side < 4; side++) {
                        int nx = x + dx[side];
                        int nz = z + dz[side];
                        int ground = terrain(nx, nz);
                        if (!water(nx, nz) && ground >= SEA_LEVEL && ground < surface) {
                            leaks++;
                        }
                    }
                }
            }
            return leaks;
        }
    }
}
