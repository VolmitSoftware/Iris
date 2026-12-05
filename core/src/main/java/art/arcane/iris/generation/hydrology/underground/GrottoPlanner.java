package art.arcane.iris.generation.hydrology.underground;

import art.arcane.iris.generation.hydrology.grid.CellHash;
import art.arcane.iris.generation.hydrology.grid.CoastalLand;
import art.arcane.iris.generation.hydrology.grid.DemGrid;
import art.arcane.iris.generation.hydrology.grid.HeightLattice;
import art.arcane.iris.generation.hydrology.grid.HydrologySampleBuffer;
import art.arcane.iris.generation.hydrology.plan.HydrologySettings;
import art.arcane.iris.generation.hydrology.plan.WindowKey;
import art.arcane.iris.generation.hydrology.plan.WindowPlanner;
import art.arcane.iris.generation.hydrology.underground.GrottoSites.Anchor;
import art.arcane.iris.generation.hydrology.underground.GrottoWalker.Walk;
import art.arcane.iris.generation.hydrology.water.CoastDistance;
import art.arcane.iris.generation.hydrology.water.Pond;
import art.arcane.iris.generation.hydrology.water.PondMask;
import art.arcane.iris.generation.hydrology.water.Reach;
import art.arcane.iris.generation.hydrology.water.ShapedNetwork;
import art.arcane.iris.generation.hydrology.water.TidalPlanner;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;

public final class GrottoPlanner {
    private static final int CELL = WindowPlanner.CELL;
    private static final int BUILD_ATTEMPTS = 12;
    static final int RAYS = 8;
    static final float STEP = 4f;
    static final float ROOF_KEEP = 4f;
    private static final float MIN_SIDE_GROUND = 3f;
    private static final float MIN_HALF_WIDTH = 2.8f;
    private static final float MIN_ROOF = 3f;
    static final float CAVERN_WIDTH_MIN = 4f;
    private static final float CAVERN_WIDTH_SPAN = 6f;
    private static final float CAVERN_ROOF_MIN = 5f;
    private static final float CAVERN_ROOF_SPAN = 8f;
    private static final float CAVERN_FLOOR = 3f;
    private static final float CAVERN_REACH_MIN = 11f;
    private static final float CAVERN_REACH_SPAN = 7f;
    private static final float CAVERN_EVERY = 90f;
    private static final float FUNNEL = 26f;
    private static final float FLOOR_MIN = 3f;
    private static final float FLOOR_SPAN = 3f;
    private static final float BEACH = 14f;
    private static final float BEACH_ODDS = 0.75f;
    private static final float SHAPE_REACH = 1.35f;
    private static final float ROOF_REACH = 1.2f;
    private static final float PROFILE_WAVE = 34f;
    private static final int SMOOTH_PASSES = 3;
    static final float CLEAR_BAND = 32f;
    static final float CLEAR_MARGIN = 6f;
    private static final float TERRITORY_MARGIN = 10f;
    private static final float HOLE_ODDS = 0.6f;
    private static final float HOLE_RADIUS_MIN = 1.6f;
    private static final float HOLE_RADIUS_SPAN = 1.6f;
    private static final float HOLE_COVER_MIN = 2f;
    private static final float HOLE_COVER_MAX = 16f;
    private static final float HOLE_FROM = 0.25f;
    private static final float HOLE_TO = 0.9f;
    private static final int HOLE_ABOVE = 4;
    private static final float TALL_WIDTHS = 1.5f;
    private static final float TALL_EXTRA = 1.5f;
    private static final long SALT_PROFILE = 0x4752545046L;
    private static final long SALT_CAVERN = 0x4752544356L;
    private static final long SALT_BEACH = 0x4752544245L;
    private static final long SALT_HOLE = 0x4752544F4CL;

    private final HydrologySettings settings;
    private final HydrologySettings.Grottos config;
    private final HeightLattice fine;
    private final int sea;
    private final GrottoSites sites;
    private final GrottoWalker walker;

    public GrottoPlanner(HydrologySettings settings, HeightLattice fine, TidalPlanner tidal) {
        Objects.requireNonNull(tidal, "tidal");
        this.settings = Objects.requireNonNull(settings, "settings");
        this.config = settings.underground().grottos();
        this.fine = Objects.requireNonNull(fine, "fine");
        this.sea = settings.seaLevel();
        float territory = 2f * ((config.radius().max() + CAVERN_WIDTH_MIN + CAVERN_WIDTH_SPAN) * SHAPE_REACH) + TERRITORY_MARGIN;
        this.sites = new GrottoSites(settings, fine, territory);
        this.walker = new GrottoWalker(settings, fine, tidal, sites);
    }

    public List<Grotto> plan(WindowKey window, DemGrid natural, HydrologySampleBuffer samples, ShapedNetwork network, List<Reach> arms) {
        Objects.requireNonNull(window, "window");
        Objects.requireNonNull(network, "network");
        if (!config.enabled() || settings.density() <= 0f) {
            return List.of();
        }
        List<Anchor> own = sites.own(window);
        if (own.isEmpty()) {
            return List.of();
        }
        GrottoView view = new GrottoView(new CoastalLand(natural, samples), CoastDistance.field(natural, samples.ocean()), blocked(natural, network, arms));
        List<Grotto> planned = new ArrayList<>();
        for (Anchor anchor : own) {
            Grotto grotto = site(window, view, anchor, sites.rivals(anchor));
            if (grotto != null) {
                requireWithinWindow(window, grotto);
                planned.add(grotto);
            }
        }
        planned.sort(Comparator.comparingLong(Grotto::id));
        return List.copyOf(planned);
    }

    private boolean[] blocked(DemGrid grid, ShapedNetwork network, List<Reach> arms) {
        boolean[] blocked = new boolean[grid.values().length];
        for (Reach river : network.reaches()) {
            markReach(grid, blocked, river);
        }
        for (Reach arm : arms) {
            markReach(grid, blocked, arm);
        }
        for (Pond pond : network.ponds()) {
            PondMask mask = pond.mask();
            float radius = 1.5f * mask.step() + Math.min(settings.ponds().shore().taper(), CLEAR_BAND) + CLEAR_MARGIN;
            mask.markOn(grid, blocked, radius);
        }
        return blocked;
    }

    private static void markReach(DemGrid grid, boolean[] blocked, Reach reach) {
        float band = Math.min(reach.tier().bankBand(), CLEAR_BAND) + CLEAR_MARGIN;
        for (int point = 0; point < reach.xs().length; point += 2) {
            grid.markDisc(blocked, reach.xs()[point], reach.zs()[point], reach.halfWidth()[point] + band);
        }
    }

    private Grotto site(WindowKey window, GrottoView view, Anchor anchor, List<Anchor> rivals) {
        DemGrid grid = view.grid();
        float around = config.spacing();
        int firstI = Math.floorDiv((int) Math.floor(anchor.x() - around) - grid.originX(), CELL);
        int firstJ = Math.floorDiv((int) Math.floor(anchor.z() - around) - grid.originZ(), CELL);
        int lastI = Math.floorDiv((int) Math.ceil(anchor.x() + around) - grid.originX(), CELL);
        int lastJ = Math.floorDiv((int) Math.ceil(anchor.z() + around) - grid.originZ(), CELL);
        List<Candidate> candidates = new ArrayList<>();
        int margin = GrottoSites.ROCK_MARGIN;
        for (int j = Math.max(margin, firstJ); j <= Math.min(grid.depth() - 1 - margin, lastJ); j++) {
            for (int i = Math.max(margin, firstI); i <= Math.min(grid.width() - 1 - margin, lastI); i++) {
                int cell = grid.index(i, j);
                if (!sites.coastal(view.land(), cell) || view.blocked()[cell] || !window.equals(WindowKey.containing(grid.blockX(cell), grid.blockZ(cell)))
                        || !sites.inTerritory(anchor, rivals, grid.blockX(cell), grid.blockZ(cell))) {
                    continue;
                }
                float rock = sites.rock(view.land(), cell);
                if (rock >= GrottoSites.MIN_ROCK) {
                    candidates.add(new Candidate(cell, GrottoSites.bucket(rock), Math.hypot(grid.blockX(cell) - anchor.x(), grid.blockZ(cell) - anchor.z())));
                }
            }
        }
        candidates.sort(Comparator.comparingDouble((Candidate candidate) -> -candidate.rock()).thenComparingDouble(Candidate::distance).thenComparingInt(Candidate::cell));
        int attempts = 0;
        for (Candidate candidate : candidates) {
            Walk walk = walker.walk(window, view, anchor, rivals, candidate.cell());
            if (walk == null) {
                continue;
            }
            Grotto grotto = build(view, anchor, rivals, walk);
            if (grotto != null) {
                return grotto;
            }
            if (++attempts >= BUILD_ATTEMPTS) {
                return null;
            }
        }
        return null;
    }

    private Grotto build(GrottoView view, Anchor anchor, List<Anchor> rivals, Walk walk) {
        float[] xs = walk.xs().clone();
        float[] zs = walk.zs().clone();
        for (int pass = 0; pass < SMOOTH_PASSES; pass++) {
            xs = smoothed(xs);
            zs = smoothed(zs);
        }
        long id = walk.id();
        float roughness = config.roughness();
        float[] along = new float[xs.length];
        for (int point = 1; point < xs.length; point++) {
            along[point] = along[point - 1] + (float) Math.hypot(xs[point] - xs[point - 1], zs[point] - zs[point - 1]);
        }
        float total = along[xs.length - 1];
        float coastAt = along[walk.coast()];
        if (total - coastAt < config.length().min()) {
            return null;
        }
        float[][] caverns = caverns(id, coastAt, total);
        int rings = (int) Math.ceil(ringReach() / STEP) + 1;
        float[] room = new float[xs.length];
        float[][] lows = new float[xs.length][rings];
        for (int point = 0; point < xs.length; point++) {
            boolean walled = point >= walk.coveredFrom() && along[point] - coastAt > FUNNEL;
            room[point] = room(view, anchor, rivals, xs[point], zs[point], walled, lows[point]);
        }
        float[] halfWidth = new float[xs.length];
        float[] roof = new float[xs.length];
        float[] floor = new float[xs.length];
        float[] roofCap = new float[xs.length];
        float mouth = config.mouthWidth().min() + (config.mouthWidth().max() - config.mouthWidth().min()) * (float) CellHash.unit(CellHash.mix(id, SALT_PROFILE, 0, 0));
        float reach = (float) (1D + (GrottoShape.radialMax(roughness) - 1D) * 0.5D);
        float warp = (float) GrottoShape.warp(roughness);
        for (int point = 0; point < xs.length; point++) {
            float s = along[point];
            float width = config.radius().min() + (config.radius().max() - config.radius().min()) * slow(id, SALT_PROFILE + 1L, s);
            float high = config.headroom().min() + (config.headroom().max() - config.headroom().min()) * slow(id, SALT_PROFILE + 2L, s);
            float deep = FLOOR_MIN + FLOOR_SPAN * slow(id, SALT_PROFILE + 3L, s);
            for (float[] cavern : caverns) {
                float bump = (s - cavern[0]) / cavern[1];
                float weight = (float) StrictMath.exp(-bump * bump);
                width += cavern[2] * weight;
                high += cavern[3] * weight;
                deep += CAVERN_FLOOR * weight;
            }
            float funnel = s <= coastAt ? 1f : Math.max(0f, 1f - (s - coastAt) / FUNNEL);
            width = Math.max(width, width + (mouth - width) * funnel);
            high = Math.max(high, config.headroom().max() * (0.6f + 0.4f * funnel));
            float capped = (room[point] - warp - 1f) / reach;
            halfWidth[point] = Math.max(MIN_HALF_WIDTH, Math.min(width, capped));
            int ring = Math.min(rings - 1, (int) Math.ceil(halfWidth[point] / STEP));
            float ceiling = point >= walk.coveredFrom() ? Math.max(MIN_ROOF, (lows[point][ring] - sea - ROOF_KEEP) / ROOF_REACH) : Float.POSITIVE_INFINITY;
            roofCap[point] = ceiling;
            roof[point] = Math.min(Math.min(high, ceiling), TALL_WIDTHS * halfWidth[point] + TALL_EXTRA);
            floor[point] = deep;
        }
        halfWidth = eased(halfWidth);
        roof = eased(roof);
        floor = eased(floor);
        float[] lift = new float[xs.length];
        boolean beach = CellHash.unit(CellHash.mix(id, SALT_BEACH, 0, 0)) < BEACH_ODDS;
        for (int point = 0; point < xs.length; point++) {
            roof[point] = Math.min(roof[point], roofCap[point]);
            float out = (total - along[point]) / BEACH;
            if (beach && out < 1f) {
                float rise = 1f - out;
                lift[point] = rise * rise * (3f - 2f * rise) * (floor[point] * 1.25f);
                roof[point] = Math.max(MIN_ROOF, roof[point] - lift[point] * 0.5f);
            }
        }
        Holes holes = holes(id, xs, zs, along, walk, roof, lift, total);
        Grotto grotto = new Grotto(id, sea, roughness, walk.coast(), xs, zs, halfWidth, roof, floor, lift, holes.x(), holes.z(), holes.radius(), holes.top(), new long[0]);
        long[] plugs = GrottoCutOff.plugs(grotto, sea);
        if (plugs == null) {
            return null;
        }
        return new Grotto(id, sea, roughness, walk.coast(), xs, zs, halfWidth, roof, floor, lift, holes.x(), holes.z(), holes.radius(), holes.top(), plugs);
    }

    private float ringReach() {
        return (config.radius().max() + CAVERN_WIDTH_MIN + CAVERN_WIDTH_SPAN) * SHAPE_REACH + 6f;
    }

    private float room(GrottoView view, Anchor anchor, List<Anchor> rivals, float x, float z, boolean roofed, float[] lows) {
        DemGrid grid = view.grid();
        int rings = lows.length;
        int[] columnX = new int[RAYS * rings + 1];
        int[] columnZ = new int[RAYS * rings + 1];
        for (int ray = 0; ray < RAYS; ray++) {
            double angle = 2D * Math.PI * ray / RAYS;
            for (int ring = 0; ring < rings; ring++) {
                float out = (ring + 1) * STEP;
                columnX[ray * rings + ring] = (int) Math.floor(x + out * Math.cos(angle));
                columnZ[ray * rings + ring] = (int) Math.floor(z + out * Math.sin(angle));
            }
        }
        columnX[RAYS * rings] = (int) Math.floor(x);
        columnZ[RAYS * rings] = (int) Math.floor(z);
        HydrologySampleBuffer samples = new HydrologySampleBuffer(columnX.length);
        fine.sampleColumns(columnX, columnZ, samples);
        Arrays.fill(lows, samples.height()[RAYS * rings]);
        float room = rings * STEP;
        for (int ray = 0; ray < RAYS; ray++) {
            boolean stopped = false;
            for (int ring = 0; ring < rings; ring++) {
                int index = ray * rings + ring;
                float out = (ring + 1) * STEP;
                if (ring + 1 < rings) {
                    lows[ring + 1] = Math.min(lows[ring + 1], samples.height()[index]);
                }
                if (stopped) {
                    continue;
                }
                int i = Math.floorDiv(columnX[index] - grid.originX(), CELL);
                int j = Math.floorDiv(columnZ[index] - grid.originZ(), CELL);
                if (i < 0 || j < 0 || i >= grid.width() || j >= grid.depth() || view.blocked()[grid.index(i, j)]
                        || !sites.inTerritory(anchor, rivals, columnX[index], columnZ[index])) {
                    room = Math.min(room, out - STEP);
                    stopped = true;
                } else if (roofed && (samples.ocean()[index] || samples.height()[index] < sea + MIN_SIDE_GROUND)) {
                    room = Math.min(room, out);
                    stopped = true;
                }
            }
        }
        for (int ring = 1; ring < rings; ring++) {
            lows[ring] = Math.min(lows[ring], lows[ring - 1]);
        }
        return room;
    }

    private float[][] caverns(long id, float coastAt, float total) {
        float span = total - coastAt;
        int count = Math.max(1, (int) (span / CAVERN_EVERY));
        float[][] caverns = new float[count][];
        for (int index = 0; index < count; index++) {
            float place = index == count - 1 ? 0.84f : (index + 0.55f + 0.5f * (float) CellHash.unit(CellHash.mix(id, SALT_CAVERN, index, 0))) / count * 0.84f;
            float at = coastAt + span * place;
            float reach = CAVERN_REACH_MIN + CAVERN_REACH_SPAN * (float) CellHash.unit(CellHash.mix(id, SALT_CAVERN, index, 1));
            float width = CAVERN_WIDTH_MIN + CAVERN_WIDTH_SPAN * (float) CellHash.unit(CellHash.mix(id, SALT_CAVERN, index, 2));
            float high = CAVERN_ROOF_MIN + CAVERN_ROOF_SPAN * (float) CellHash.unit(CellHash.mix(id, SALT_CAVERN, index, 3));
            caverns[index] = new float[]{at, reach, width, high};
        }
        return caverns;
    }

    private static float slow(long id, long salt, float s) {
        int low = (int) Math.floor(s / PROFILE_WAVE);
        float t = s / PROFILE_WAVE - low;
        float fade = t * t * (3f - 2f * t);
        float a = (float) CellHash.unit(CellHash.mix(id, salt, low, 0));
        float b = (float) CellHash.unit(CellHash.mix(id, salt, low + 1, 0));
        return a + (b - a) * fade;
    }

    private Holes holes(long id, float[] xs, float[] zs, float[] along, Walk walk, float[] roof, float[] lift, float total) {
        List<float[]> holes = new ArrayList<>();
        if (CellHash.unit(CellHash.mix(id, SALT_HOLE, 0, 0)) < HOLE_ODDS) {
            float wanted = HOLE_FROM + (HOLE_TO - HOLE_FROM) * (float) CellHash.unit(CellHash.mix(id, SALT_HOLE, 1, 0));
            float coastAt = along[walk.coast()];
            int[] columnX = new int[1];
            int[] columnZ = new int[1];
            HydrologySampleBuffer sample = new HydrologySampleBuffer(1);
            for (int offset = 0; offset < xs.length && holes.isEmpty(); offset++) {
                int point = Math.floorMod(Math.round(xs.length * wanted) + offset, xs.length);
                float share = (along[point] - coastAt) / Math.max(1f, total - coastAt);
                if (share < HOLE_FROM || share > HOLE_TO || point < walk.coveredFrom()) {
                    continue;
                }
                columnX[0] = (int) Math.floor(xs[point]);
                columnZ[0] = (int) Math.floor(zs[point]);
                fine.sampleColumns(columnX, columnZ, sample);
                float cover = sample.height()[0] - sea - roof[point] - lift[point];
                if (cover >= HOLE_COVER_MIN && cover <= HOLE_COVER_MAX) {
                    float radius = HOLE_RADIUS_MIN + HOLE_RADIUS_SPAN * (float) CellHash.unit(CellHash.mix(id, SALT_HOLE, 2, 0));
                    holes.add(new float[]{xs[point], zs[point], radius, sample.height()[0] + HOLE_ABOVE});
                }
            }
        }
        float[] x = new float[holes.size()];
        float[] z = new float[holes.size()];
        float[] radius = new float[holes.size()];
        int[] top = new int[holes.size()];
        for (int index = 0; index < x.length; index++) {
            float[] hole = holes.get(index);
            x[index] = hole[0];
            z[index] = hole[1];
            radius[index] = hole[2];
            top[index] = (int) Math.ceil(hole[3]);
        }
        return new Holes(x, z, radius, top);
    }

    private static float[] smoothed(float[] values) {
        float[] out = values.clone();
        for (int point = 1; point < values.length - 1; point++) {
            out[point] = 0.25f * values[point - 1] + 0.5f * values[point] + 0.25f * values[point + 1];
        }
        return out;
    }

    private static float[] eased(float[] values) {
        float[] out = values;
        for (int pass = 0; pass < SMOOTH_PASSES; pass++) {
            out = smoothed(out);
        }
        for (int point = 0; point < out.length; point++) {
            out[point] = Math.min(out[point], values[point] + 1.5f);
        }
        return out;
    }

    private void requireWithinWindow(WindowKey window, Grotto grotto) {
        int[] bounds = grotto.bounds();
        if (bounds[0] < (window.wx() - 1) * WindowKey.SIZE || bounds[2] >= (window.wx() + 2) * WindowKey.SIZE
                || bounds[1] < (window.wz() - 1) * WindowKey.SIZE || bounds[3] >= (window.wz() + 2) * WindowKey.SIZE) {
            throw new IllegalStateException("Grotto " + grotto.id() + " of window " + window + " reaches past the next window");
        }
    }

    private record Candidate(int cell, float rock, double distance) {
    }

    private record Holes(float[] x, float[] z, float[] radius, int[] top) {
    }
}
