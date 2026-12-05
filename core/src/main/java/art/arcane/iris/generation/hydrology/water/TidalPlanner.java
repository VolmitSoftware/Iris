package art.arcane.iris.generation.hydrology.water;

import art.arcane.iris.generation.hydrology.grid.CellHash;
import art.arcane.iris.generation.hydrology.grid.CoastalLand;
import art.arcane.iris.generation.hydrology.grid.DemGrid;
import art.arcane.iris.generation.hydrology.grid.HeightLattice;
import art.arcane.iris.generation.hydrology.grid.HydrologySampleBuffer;
import art.arcane.iris.generation.hydrology.plan.HydrologySettings;
import art.arcane.iris.generation.hydrology.plan.WindowKey;
import art.arcane.iris.generation.hydrology.plan.WindowPlanner;
import art.arcane.iris.generation.hydrology.water.InletSites.Anchor;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.PriorityQueue;

public final class TidalPlanner {
    private static final int CELL = WindowPlanner.CELL;
    private static final int BUILD_ATTEMPTS = 24;
    private static final int TRIM_PASSES = 8;
    private static final float END_SHARE = 0.4f;
    private static final float DIAGONAL = 1.41421356f;
    private static final float MAX_BANK_SLOPE = 2.5f;
    private static final float SMOOTH_STEEPEST = 1.5f;
    private static final float TERRITORY_MARGIN = 8f;
    private static final float WANDER = 12f;
    private static final float WANDER_CELLS = 5f;
    private static final float WAVES_PER_LENGTH = 0.5f;
    private static final float WAVELENGTH_WIDTHS = 24f;
    private static final double MEANDER_SCALE = 4.5D;
    private static final long SALT_WANDER = 0x5449444c574eL;
    private static final long SALT_ID = 0x5449444c4944L;
    private static final long SALT_SITE = 0x5449444c53L;
    private static final long SALT_LENGTH = 0x5449444c4c4eL;
    private static final long SALT_SHAPE = 0x5449444c5348L;

    private final HydrologySettings settings;
    private final HydrologySettings.SeaInlets config;
    private final HeightLattice fine;
    private final long seed;
    private final InletSites sites;
    private final InletProfile profile;
    private final InletClearance clearance;
    private final InletHeads heads;

    public TidalPlanner(HydrologySettings settings, HeightLattice fine) {
        this.settings = Objects.requireNonNull(settings, "settings");
        this.config = settings.underground().seaInlets();
        this.fine = Objects.requireNonNull(fine, "fine");
        this.seed = settings.seed();
        float gradedHeight = Math.min(config.maximumBankHeight(), MAX_BANK_SLOPE * config.bankBand() / SMOOTH_STEEPEST);
        float territory = config.mouthHalfWidth().max() + config.headHalfWidth().max() + TERRITORY_MARGIN;
        this.sites = new InletSites(settings, fine, gradedHeight, territory);
        this.profile = new InletProfile(config);
        this.clearance = new InletClearance(settings, gradedHeight, profile);
        this.heads = new InletHeads(settings, fine, gradedHeight, sites, profile);
    }

    public List<Reach> plan(WindowKey window, DemGrid natural, HydrologySampleBuffer samples, ShapedNetwork network) {
        Objects.requireNonNull(window, "window");
        Objects.requireNonNull(network, "network");
        if (!config.enabled() || settings.density() <= 0f) {
            return List.of();
        }
        List<Anchor> own = sites.own(window);
        if (own.isEmpty()) {
            return List.of();
        }
        CoastalLand land = new CoastalLand(natural, samples);
        float[] coast = CoastDistance.field(natural, samples.ocean());
        boolean[] wet = clearance.wet(natural, network);
        clearance.banked(natural, samples, wet);
        ReachFitter fitter = new ReachFitter(fine, new PondLookup(network.ponds()));
        List<Reach> planned = new ArrayList<>();
        for (Anchor anchor : own) {
            List<Anchor> rivals = sites.rivals(anchor);
            Reach reach = site(window, land, coast, wet, anchor, rivals, fitter, network);
            if (reach != null) {
                requireWithinReach(window, reach);
                planned.add(reach);
            }
        }
        planned.sort(Comparator.comparingLong(Reach::id));
        return List.copyOf(planned);
    }

    public boolean foreignArmMayReach(WindowKey window, double x, double z, float clearance) {
        return sites.foreignArmMayReach(window, x, z, clearance);
    }

    public float armGroundLimit() {
        return heads.farBankLimit();
    }

    private Reach site(WindowKey window, CoastalLand land, float[] coast, boolean[] wet, Anchor anchor, List<Anchor> rivals, ReachFitter fitter, ShapedNetwork network) {
        DemGrid grid = land.grid();
        int spacing = config.spacing();
        List<Integer> candidates = new ArrayList<>();
        int firstI = Math.ceilDiv(anchor.siteX() * spacing - grid.originX(), CELL);
        int firstJ = Math.ceilDiv(anchor.siteZ() * spacing - grid.originZ(), CELL);
        int lastI = Math.ceilDiv((anchor.siteX() + 1) * spacing - grid.originX(), CELL) - 1;
        int lastJ = Math.ceilDiv((anchor.siteZ() + 1) * spacing - grid.originZ(), CELL) - 1;
        for (int j = Math.max(1, firstJ); j <= Math.min(grid.depth() - 2, lastJ); j++) {
            for (int i = Math.max(1, firstI); i <= Math.min(grid.width() - 2, lastI); i++) {
                int cell = grid.index(i, j);
                int mouth = sites.open(land, cell) && !wet[cell] ? land.oceanNeighbour(cell) : -1;
                if (mouth >= 0 && window.equals(WindowKey.containing(grid.blockX(mouth), grid.blockZ(mouth)))
                        && sites.inTerritory(anchor, rivals, grid.blockX(cell), grid.blockZ(cell))) {
                    candidates.add(cell);
                }
            }
        }
        candidates.sort(Comparator.comparingDouble((Integer cell) -> Math.hypot(grid.blockX(cell) - anchor.targetX(), grid.blockZ(cell) - anchor.targetZ())).thenComparingInt(cell -> cell));
        int attempts = 0;
        for (int cell : candidates) {
            int[] cells = trace(land, coast, wet, anchor, rivals, cell);
            if (cells == null) {
                continue;
            }
            Reach reach = shape(land, cells, anchor, rivals, fitter, network);
            if (reach != null) {
                return reach;
            }
            if (++attempts >= BUILD_ATTEMPTS) {
                return null;
            }
        }
        return null;
    }

    private int[] trace(CoastalLand land, float[] coast, boolean[] wet, Anchor anchor, List<Anchor> rivals, int start) {
        DemGrid grid = land.grid();
        int mouth = land.oceanNeighbour(start);
        double unit = CellHash.unit(CellHash.mix(seed, SALT_LENGTH, grid.blockX(start), grid.blockZ(start)));
        float target = (float) (config.length().min() + (config.length().max() - config.length().min()) * unit);
        TraceInputs inputs = new TraceInputs(land, coast, wet, anchor, rivals, land.samples().height());
        Map<Integer, Step> reached = new HashMap<>();
        reached.put(start, new Step(-1, 0f, CELL));
        PriorityQueue<Integer> frontier = new PriorityQueue<>(Comparator.comparingDouble((Integer cell) -> coast[cell]).thenComparingInt(cell -> cell));
        frontier.add(start);
        int chosen = start;
        float chosenCost = Float.POSITIVE_INFINITY;
        float longest = CELL;
        while (!frontier.isEmpty()) {
            int current = frontier.poll();
            Step step = reached.get(current);
            if (step.length() >= target) {
                float cost = step.cost() / step.length();
                if (longest < target || cost < chosenCost) {
                    chosen = current;
                    chosenCost = cost;
                    longest = step.length();
                }
                continue;
            }
            if (longest < target && step.length() > longest) {
                longest = step.length();
                chosen = current;
            }
            expand(inputs, current, step, reached, frontier);
        }
        float length = reached.get(chosen).length();
        if (length < config.length().min() || coast[chosen] < END_SHARE * length) {
            return null;
        }
        return pathTo(reached, chosen, mouth);
    }

    private void expand(TraceInputs inputs, int current, Step step, Map<Integer, Step> reached, PriorityQueue<Integer> frontier) {
        DemGrid grid = inputs.land().grid();
        int i = current % grid.width();
        int j = current / grid.width();
        for (int dj = -1; dj <= 1; dj++) {
            for (int di = -1; di <= 1; di++) {
                int ni = i + di;
                int nj = j + dj;
                if (skipsNeighbour(grid, di, dj, ni, nj)) {
                    continue;
                }
                int next = grid.index(ni, nj);
                if (blocked(inputs, current, next)) {
                    continue;
                }
                float span = di != 0 && dj != 0 ? CELL * DIAGONAL : CELL;
                float cost = step.cost() + span * (inputs.height()[next] - settings.seaLevel() + wander(grid.blockX(next), grid.blockZ(next)));
                Step known = reached.get(next);
                if (known == null) {
                    frontier.add(next);
                }
                if (known == null || cost < known.cost()) {
                    reached.put(next, new Step(current, cost, step.length() + span));
                }
            }
        }
    }

    private static boolean skipsNeighbour(DemGrid grid, int di, int dj, int ni, int nj) {
        return di == 0 && dj == 0 || ni < 1 || nj < 1 || ni >= grid.width() - 1 || nj >= grid.depth() - 1;
    }

    private boolean blocked(TraceInputs inputs, int current, int next) {
        DemGrid grid = inputs.land().grid();
        float[] coast = inputs.coast();
        return coast[next] <= coast[current] || inputs.wet()[next] || !sites.open(inputs.land(), next)
                || !sites.inTerritory(inputs.anchor(), inputs.rivals(), grid.blockX(next), grid.blockZ(next));
    }

    private static int[] pathTo(Map<Integer, Step> reached, int chosen, int mouth) {
        List<Integer> path = new ArrayList<>();
        for (int cell = chosen; cell >= 0; cell = reached.get(cell).from()) {
            path.add(cell);
        }
        int[] cells = new int[path.size() + 1];
        for (int index = 0; index < path.size(); index++) {
            cells[index] = path.get(index);
        }
        cells[path.size()] = mouth;
        return cells;
    }

    private record TraceInputs(CoastalLand land, float[] coast, boolean[] wet, Anchor anchor, List<Anchor> rivals,
                               float[] height) {
    }

    private float wander(int x, int z) {
        float size = WANDER_CELLS * CELL;
        int ix = (int) Math.floor(x / size);
        int iz = (int) Math.floor(z / size);
        float u = x / size - ix;
        float v = z / size - iz;
        float a = (float) CellHash.unit(CellHash.mix(seed, SALT_WANDER, ix, iz));
        float b = (float) CellHash.unit(CellHash.mix(seed, SALT_WANDER, ix + 1, iz));
        float c = (float) CellHash.unit(CellHash.mix(seed, SALT_WANDER, ix, iz + 1));
        float d = (float) CellHash.unit(CellHash.mix(seed, SALT_WANDER, ix + 1, iz + 1));
        return WANDER * ((a + (b - a) * u) * (1f - v) + (c + (d - c) * u) * v);
    }

    private Reach shape(CoastalLand land, int[] cells, Anchor anchor, List<Anchor> rivals, ReachFitter fitter, ShapedNetwork network) {
        DemGrid grid = land.grid();
        int last = cells.length - 1;
        int mouthX = grid.blockX(cells[last]);
        int mouthZ = grid.blockZ(cells[last]);
        int startX = grid.blockX(cells[last - 1]);
        int startZ = grid.blockZ(cells[last - 1]);
        long id = CellHash.mix(CellHash.mix(seed, SALT_ID, mouthX, mouthZ), SALT_SITE, startX, startZ);
        long shape = CellHash.mix(id, SALT_SHAPE, 0, 0);
        HydrologyTier tier = settings.tidalTier();
        float walked = 0f;
        for (int index = 1; index < cells.length; index++) {
            walked += (float) Math.hypot(grid.blockX(cells[index]) - grid.blockX(cells[index - 1]), grid.blockZ(cells[index]) - grid.blockZ(cells[index - 1]));
        }
        float meanderWidth = Math.clamp(walked * WAVES_PER_LENGTH / WAVELENGTH_WIDTHS - 1f, 1f, config.meanderWidth());
        ReachFitter.Fitted fitted = fitter.fit(grid, cells, new float[cells.length], tier, shape, true, meanderWidth, MEANDER_SCALE, false);
        ReachDraft draft = new ReachDraft(new ReachTracer.Chain(cells, ReachTracer.End.OCEAN, -1), id, tier, 0f, Integer.MIN_VALUE, fitted);
        draft.grade = new int[draft.xs.length];
        Arrays.fill(draft.grade, settings.seaLevel());
        draft.outletZone = new boolean[draft.xs.length];
        ReachShaper.smooth(draft);
        float[] xs = draft.xs;
        float[] zs = draft.zs;
        for (int pass = 0; pass < TRIM_PASSES; pass++) {
            int grounded = heads.groundedHead(xs, zs, id, shape);
            if (grounded < 0) {
                return null;
            }
            int head = Math.max(grounded, Math.max(heads.territoryHead(xs, zs, shape, anchor, rivals), clearance.clearHead(xs, zs, shape, network)));
            float[] distance = ReachShaper.distances(xs, zs);
            if (distance[distance.length - 1] - distance[head] < config.length().min()) {
                return null;
            }
            if (head == 0) {
                Reach reach = reach(id, shape, xs, zs);
                if (heads.besideSea(reach)) {
                    return null;
                }
                return reach;
            }
            xs = Arrays.copyOfRange(xs, head, xs.length);
            zs = Arrays.copyOfRange(zs, head, zs.length);
        }
        return null;
    }

    private Reach reach(long id, long shape, float[] xs, float[] zs) {
        float[] distance = ReachShaper.distances(xs, zs);
        float[] halfWidth = profile.widths(shape, distance);
        float[] depth = profile.depths(shape, distance);
        int[] grade = new int[xs.length];
        Arrays.fill(grade, settings.seaLevel());
        ReachStyle[] style = new ReachStyle[xs.length];
        Arrays.fill(style, ReachStyle.TIDAL);
        return new Reach(id, settings.tidalTier(), 0L, xs, zs, grade, halfWidth, depth, style, 0f);
    }

    private void requireWithinReach(WindowKey window, Reach reach) {
        int band = config.bankBand();
        for (int point = 0; point < reach.xs().length; point++) {
            float out = reach.halfWidth()[point] + band;
            if (reach.xs()[point] - out < (window.wx() - 1) * WindowKey.SIZE || reach.xs()[point] + out >= (window.wx() + 2) * WindowKey.SIZE
                    || reach.zs()[point] - out < (window.wz() - 1) * WindowKey.SIZE || reach.zs()[point] + out >= (window.wz() + 2) * WindowKey.SIZE) {
                throw new IllegalStateException("Sea inlet " + reach.id() + " of window " + window + " reaches past the next window at point " + point);
            }
        }
    }

    private record Step(int from, float cost, float length) {
    }

}
