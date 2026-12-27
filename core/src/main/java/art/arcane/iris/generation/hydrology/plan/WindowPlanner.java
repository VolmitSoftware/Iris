package art.arcane.iris.generation.hydrology.plan;

import art.arcane.iris.generation.hydrology.grid.Basin;
import art.arcane.iris.generation.hydrology.grid.BasinExtractor;
import art.arcane.iris.generation.hydrology.grid.Breacher;
import art.arcane.iris.generation.hydrology.grid.CellHash;
import art.arcane.iris.generation.hydrology.grid.ChannelHeads;
import art.arcane.iris.generation.hydrology.grid.ClosedGround;
import art.arcane.iris.generation.hydrology.grid.D8Router;
import art.arcane.iris.generation.hydrology.grid.DemGrid;
import art.arcane.iris.generation.hydrology.grid.FlowAccumulator;
import art.arcane.iris.generation.hydrology.grid.HeightLattice;
import art.arcane.iris.generation.hydrology.grid.HydrologySampleBuffer;
import art.arcane.iris.generation.hydrology.grid.PriorityFlood;
import art.arcane.iris.generation.hydrology.raster.PondChannelSettlement;
import art.arcane.iris.generation.hydrology.raster.NaturalHeights;
import art.arcane.iris.generation.hydrology.raster.TongueGuard;
import art.arcane.iris.generation.hydrology.underground.WaterCavePlanner;
import art.arcane.iris.generation.hydrology.water.CupSet;
import art.arcane.iris.generation.hydrology.water.EndPools;
import art.arcane.iris.generation.hydrology.water.Pond;
import art.arcane.iris.generation.hydrology.water.PondKind;
import art.arcane.iris.generation.hydrology.water.PondPlanner;
import art.arcane.iris.generation.hydrology.water.Reach;
import art.arcane.iris.generation.hydrology.water.ReachShaper;
import art.arcane.iris.generation.hydrology.water.RiverEnds;
import art.arcane.iris.generation.hydrology.water.SeaApproach;
import art.arcane.iris.generation.hydrology.water.ReachStyle;
import art.arcane.iris.generation.hydrology.water.ShapedNetwork;
import art.arcane.iris.generation.hydrology.water.TidalPlanner;

import java.util.ArrayList;
import java.util.BitSet;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;

public final class WindowPlanner {
    public static final int CELL = 8;
    public static final int FINE_CELL = 4;
    private static final int WINDOW_CELLS = WindowKey.SIZE / CELL;
    private static final int FINE_STRIDE = CELL / FINE_CELL;
    private static final int SPAN = 3 * WINDOW_CELLS;
    private static final int REACH_OVERHANG = 256;
    private static final float BASIN_DEPTH = 0.5f;
    private static final int BREACH_PASSES = 8;
    private static final long SALT_HEAD = 0x5354524541484dL;

    private final HydrologySettings settings;
    private final HeightLattice fine;
    private final PondPlanner ponds;
    private final ReachShaper shaper;
    private final EndPools pools;
    private final TidalPlanner tidal;
    private final WaterCavePlanner caves;

    public WindowPlanner(HydrologySettings settings, HeightLattice fine, PondPlanner ponds, ReachShaper shaper) {
        this.settings = Objects.requireNonNull(settings, "settings");
        this.fine = Objects.requireNonNull(fine, "fine");
        this.ponds = Objects.requireNonNull(ponds, "ponds");
        this.shaper = Objects.requireNonNull(shaper, "shaper");
        this.pools = new EndPools(settings, fine);
        this.tidal = new TidalPlanner(settings, fine);
        this.caves = new WaterCavePlanner(settings, fine, tidal);
        if (fine.cell() != FINE_CELL) {
            throw new IllegalArgumentException("Window fine lattice cell " + fine.cell() + " must be " + FINE_CELL);
        }
    }

    public static List<RegionKey> regions(WindowKey key) {
        return RegionKey.covering(computeMin(key.wx()) - REACH_OVERHANG, computeMin(key.wz()) - REACH_OVERHANG,
                computeMax(key.wx()) + REACH_OVERHANG, computeMax(key.wz()) + REACH_OVERHANG);
    }

    public static List<RegionKey> lakeRegions(WindowKey key) {
        return RegionKey.lakeOwners(computeMin(key.wx()), computeMin(key.wz()), computeMax(key.wx()), computeMax(key.wz()));
    }

    private static int computeMin(int window) {
        return (window - 1) * WindowKey.SIZE;
    }

    private static int computeMax(int window) {
        return (window + 2) * WindowKey.SIZE - 1;
    }

    public WindowComputation compute(WindowKey key, List<RegionPlan> regions) {
        Objects.requireNonNull(key, "key");
        Map<RegionKey, RegionPlan> plans = plansByKey(key, regions);
        int cellX = Math.multiplyExact(key.wx() - 1, WINDOW_CELLS);
        int cellZ = Math.multiplyExact(key.wz() - 1, WINDOW_CELLS);
        HydrologySampleBuffer samples = new HydrologySampleBuffer(SPAN * SPAN);
        fine.fill(cellX * FINE_STRIDE, cellZ * FINE_STRIDE, SPAN, SPAN, FINE_STRIDE, samples);
        DemGrid natural = new DemGrid(cellX * CELL, cellZ * CELL, CELL, SPAN, SPAN);
        System.arraycopy(samples.height(), 0, natural.values(), 0, SPAN * SPAN);
        DemGrid raw = new DemGrid(natural.originX(), natural.originZ(), CELL, SPAN, SPAN);
        System.arraycopy(natural.values(), 0, raw.values(), 0, SPAN * SPAN);
        ClosedCells closed = new ClosedCells(fine.source().closed(), raw);
        closed.wallUp(raw);
        List<Pond> lakes = regionLakes(plans.values());
        InlandHollows.Hollows hollows = InlandHollows.classify(fine, raw, samples.ocean(), settings.seaLevel(), BASIN_DEPTH,
                settings.drainage().fillEpsilon(), lakes);
        BitSet inland = hollows.inland();
        closed.raise(raw, settings.seaLevel(), settings.seed());
        BurnedTrunks trunks = BurnedTrunks.burn(raw, majorReaches(key, plans), settings.majorTier().inset(), settings.drainage().fillEpsilon(),
                new BurnedTrunks.Land(natural.values(), samples.ocean(), settings.seaLevel(), settings.seaLevel() + settings.deformation().maxFill(),
                        hollows.basins()));
        BitSet seeds = trunks.cells();
        seeds.or(open(samples.ocean()));
        seeds.or(closed.cells());
        DemGrid preliminary = new DemGrid(raw.originX(), raw.originZ(), CELL, SPAN, SPAN);
        System.arraycopy(raw.values(), 0, preliminary.values(), 0, SPAN * SPAN);
        DrainContext context = new DrainContext(samples, trunks, inland, closed);
        Drainage initial = drain(preliminary, seeds, context, lakes);
        BitSet channelHint = (BitSet) initial.channels().clone();
        channelHint.andNot(trunks.cells());
        CupSet cups = ponds.subtractCups(raw, key, samples, channelHint);
        closed.wallUp(raw);
        Drainage drainage;
        if (cups.size() == 0) {
            raw = preliminary;
            drainage = initial;
        } else {
            trunks.descend(raw.values());
            drainage = drain(raw, seeds, context, lakes);
        }
        List<Basin> basins = new ArrayList<>(drainage.basins());
        basins.addAll(BasinExtractor.hollows(natural, inland, drainage.filled(), settings.seaLevel(), basins.size()));
        List<Pond> water = new ArrayList<>(ponds.ponds(raw, drainage.filled(), basins, lakes, fine, cups));
        water.addAll(lakes);
        PondChannelSettlement settlement = new PondChannelSettlement(key, settings, fine);
        ShapedNetwork network;
        ShapedNetwork ended;
        long passes = settlementPasses(water);
        for (long pass = 1; ; pass++) {
            network = guarded(shaper.shape(key, drainage.surface(), drainage.receivers(), drainage.accumulation(), drainage.channels(),
                    samples.ocean(), water, fine, settings.seed()));
            List<Pond> shaped = settlement.settle(approached(network)).ponds();
            if (!lowered(water, shaped)) {
                ended = ended(key, network);
                shaped = settlement.settle(new ShapedNetwork(ended.reaches(), network.ponds())).ponds();
                if (!lowered(water, shaped)) {
                    break;
                }
            }
            if (pass >= passes) {
                throw new IllegalStateException("Window " + key + " ponds did not settle within " + passes + " shaping passes");
            }
            water = replanned(settled(raw, cups, water, shaped));
        }
        List<Reach> reaches = ended.reaches();
        List<Pond> windowPonds = windowPonds(ended.ponds());
        List<Reach> arms = tidal.plan(key, natural, samples, new ShapedNetwork(network.reaches(), ended.ponds()));
        List<Reach> planned = new ArrayList<>(ownedReaches(key, reaches));
        planned.addAll(arms);
        WindowPlan owned = new WindowPlan(key, planned, ownedPonds(key, windowPonds),
                caves.plan(key, natural, samples, new ShapedNetwork(reaches, ended.ponds()), arms),
                OnwardCourses.of(key, reaches, windowPonds));
        requireSeaConnectedHeads(owned, settings.seaLevel());
        return new WindowComputation(owned, reaches, windowPonds);
    }

    /** The rivers with their ends carried into the water there, a pool where there is none, and their way down to it. */
    private ShapedNetwork ended(WindowKey key, ShapedNetwork network) {
        List<Reach> entering = RiverEnds.carryIntoWater(network.reaches(), network.ponds(), openHeights(), settings.seaLevel());
        return guarded(approached(pools.fill(key, new ShapedNetwork(entering, network.ponds()), openHeights())));
    }

    private ShapedNetwork approached(ShapedNetwork network) {
        return new ShapedNetwork(SeaApproach.apply(network.reaches(), network.ponds(), columnHeights(), settings.seaLevel()), network.ponds());
    }

    private ShapedNetwork guarded(ShapedNetwork shaped) {
        return TongueGuard.guard(shaped, columnHeights(), settings.seed(), settings.seaLevel(), settings.deformation().maxFill());
    }

    private NaturalHeights columnHeights() {
        HydrologySampleBuffer column = new HydrologySampleBuffer(1);
        int[] columnX = new int[1];
        int[] columnZ = new int[1];
        return (x, z) -> {
            columnX[0] = x;
            columnZ[0] = z;
            fine.sampleColumns(columnX, columnZ, column);
            return column.height()[0];
        };
    }

    /** Closed ground counts as high, so no river looks for water in it. */
    private NaturalHeights openHeights() {
        NaturalHeights heights = columnHeights();
        ClosedGround closed = fine.source().closed();
        return closed == ClosedGround.NONE ? heights : (x, z) -> closed.contains(x, z) ? ClosedCells.WALL : heights.height(x, z);
    }

    public WindowPlan plan(WindowKey key, List<RegionPlan> regions) {
        return compute(key, regions).owned();
    }

    private static Map<RegionKey, RegionPlan> plansByKey(WindowKey key, List<RegionPlan> regions) {
        Map<RegionKey, RegionPlan> plans = new HashMap<>();
        for (RegionPlan plan : regions) {
            if (plans.put(plan.key(), plan) != null) {
                throw new IllegalArgumentException("Window " + key + " got two plans for region " + plan.key());
            }
        }
        List<RegionKey> needed = lakeRegions(key);
        if (!plans.keySet().equals(new HashSet<>(needed))) {
            throw new IllegalArgumentException("Window " + key + " needs the region plans " + needed + ", got " + plans.keySet());
        }
        return plans;
    }

    private static List<Reach> majorReaches(WindowKey key, Map<RegionKey, RegionPlan> plans) {
        List<Reach> reaches = new ArrayList<>();
        for (RegionKey region : regions(key)) {
            reaches.addAll(plans.get(region).majorReaches());
        }
        reaches.sort(Comparator.comparingLong(Reach::id).thenComparingDouble(reach -> reach.xs()[0])
                .thenComparingDouble(reach -> reach.zs()[0]));
        return reaches;
    }

    private static List<Pond> regionLakes(Collection<RegionPlan> regions) {
        List<Pond> lakes = new ArrayList<>();
        for (RegionPlan region : regions) {
            lakes.addAll(region.lakes());
        }
        lakes.sort(Comparator.comparingLong(Pond::id).thenComparingInt(Pond::floorX).thenComparingInt(Pond::floorZ));
        return List.copyOf(lakes);
    }

    private static BitSet open(boolean[] ocean) {
        BitSet seeds = new BitSet(ocean.length);
        for (int cell = 0; cell < ocean.length; cell++) {
            int i = cell % SPAN;
            int j = cell / SPAN;
            if (ocean[cell] || i == 0 || j == 0 || i == SPAN - 1 || j == SPAN - 1) {
                seeds.set(cell);
            }
        }
        return seeds;
    }

    private Drainage drain(DemGrid raw, BitSet seeds, DrainContext context, List<Pond> lakes) {
        HydrologySampleBuffer samples = context.samples();
        BurnedTrunks trunks = context.trunks();
        float epsilon = settings.drainage().fillEpsilon();
        BitSet sinks = (BitSet) seeds.clone();
        float[] filled = PriorityFlood.fill(raw, sinks, epsilon);
        List<Basin> basins = BasinExtractor.basins(raw, filled, BASIN_DEPTH, settings.seaLevel());
        for (int pass = 0; pass < BREACH_PASSES && breach(raw, filled, basins, lakes, context, sinks); pass++) {
            trunks.descend(raw.values());
            filled = PriorityFlood.fill(raw, sinks, epsilon);
            basins = BasinExtractor.basins(raw, filled, BASIN_DEPTH, settings.seaLevel());
        }
        DemGrid surface = new DemGrid(raw.originX(), raw.originZ(), CELL, SPAN, SPAN);
        System.arraycopy(filled, 0, surface.values(), 0, filled.length);
        int[] receivers = D8Router.receivers(surface, filled, settings.seed());
        trunks.route(receivers);
        float[] weights = new float[filled.length];
        for (int cell = 0; cell < filled.length; cell++) {
            if (samples.ocean()[cell]) {
                receivers[cell] = -1;
            }
            weights[cell] = samples.rainfall()[cell] * CELL * CELL;
        }
        trunks.inject(weights);
        float[] accumulation = FlowAccumulator.accumulate(receivers, filled, weights, settings.drainage().saturationCatchment());
        trunks.pin(accumulation);
        BitSet channels = channels(surface, receivers, accumulation, context);
        return new Drainage(filled, basins, surface, receivers, accumulation, channels);
    }

    private boolean breach(DemGrid raw, float[] filled, List<Basin> basins, List<Pond> lakes, DrainContext context, BitSet sinks) {
        boolean breached = false;
        for (Basin basin : basins) {
            if (oversized(basin) && !underLake(raw, basin, lakes)) {
                BitSet hollow = hollow(raw, basin, context.inland());
                if (!hollow.isEmpty()) {
                    sinks.or(hollow);
                } else if (context.closed().holds(basin)) {
                    continue;
                } else {
                    Breacher.breach(raw, filled, basin, context.closed().cells());
                }
                breached = true;
            }
        }
        return breached;
    }

    private static BitSet hollow(DemGrid raw, Basin basin, BitSet inland) {
        BitSet hollow = new BitSet(raw.values().length);
        for (int cell : basin.cells()) {
            if (inland.get(cell) && !hollow.get(cell)) {
                hollow.or(BasinExtractor.hollow(raw, inland, cell));
            }
        }
        return hollow;
    }

    private boolean oversized(Basin basin) {
        return basin.maxDepth() > settings.drainage().breachDepth()
                || (long) basin.cells().length * CELL * CELL > settings.ponds().natural().maxArea();
    }

    private static boolean underLake(DemGrid raw, Basin basin, List<Pond> lakes) {
        int x = raw.blockX(basin.floorIndex());
        int z = raw.blockZ(basin.floorIndex());
        for (Pond lake : lakes) {
            if (lake.mask().grownContains(x, z)) {
                return true;
            }
        }
        return false;
    }

    private BitSet channels(DemGrid surface, int[] receivers, float[] accumulation, DrainContext context) {
        HydrologySampleBuffer samples = context.samples();
        BitSet candidates = ChannelHeads.candidates(surface, accumulation, samples.permission(), settings.tiers().get(0).minCatchment(),
                settings.seaLevel());
        BitSet channels = ChannelHeads.keep(surface, samples.height(), receivers, candidates, settings.drainage().headRelief(),
                context.trunks()::contains, cell -> keepHead(surface, cell, samples.rainfall()[cell]));
        LowlandChannels.extend(channels, surface.values(), receivers, samples, context.inland(), settings.seaLevel());
        if (settings.tiers().stream().anyMatch(tier -> tier.form().contoured())) {
            LowlandChannels.enterHollows(channels, receivers, context.inland());
        }
        context.closed().dropLost(channels, receivers);
        return channels;
    }

    private boolean keepHead(DemGrid surface, int cell, float rainfall) {
        HydrologySettings.Drainage drainage = settings.drainage();
        float keep = drainage.wetnessThinning() ? Math.clamp(Math.max(drainage.minHeadKeep(), rainfall), 0f, 1f) : 1f;
        keep *= settings.density();
        return CellHash.unit(CellHash.mix(settings.seed(), SALT_HEAD, surface.blockX(cell), surface.blockZ(cell))) < keep;
    }

    private static List<Reach> ownedReaches(WindowKey key, List<Reach> reaches) {
        List<Reach> owned = new ArrayList<>();
        for (Reach reach : reaches) {
            if (key.equals(WindowKey.owning(reach))) {
                owned.add(reach);
            }
        }
        return owned;
    }

    private List<Pond> settled(DemGrid raw, CupSet cups, List<Pond> planned, List<Pond> shaped) {
        List<Pond> settled = new ArrayList<>(shaped.size());
        for (int index = 0; index < shaped.size(); index++) {
            Pond pond = shaped.get(index);
            settled.add(pond.level() < planned.get(index).level() ? ponds.reflood(raw, fine, cups, pond) : pond);
        }
        return settled;
    }

    private long settlementPasses(List<Pond> water) {
        long passes = 1L;
        for (Pond pond : water) {
            if (pond.kind() != PondKind.LAKE) {
                passes += Math.max(0L, (long) pond.level() - settings.seaLevel()) + 1L;
            }
        }
        return passes;
    }

    private static boolean lowered(List<Pond> planned, List<Pond> shaped) {
        for (int index = 0; index < shaped.size(); index++) {
            if (shaped.get(index).level() < planned.get(index).level()) {
                return true;
            }
        }
        return false;
    }

    private static List<Pond> replanned(List<Pond> settled) {
        List<Pond> replanned = new ArrayList<>(settled.size());
        for (Pond pond : settled) {
            if (pond != null) {
                replanned.add(pond.withOutletReachId(0L));
            }
        }
        return replanned;
    }

    private static List<Pond> windowPonds(List<Pond> shaped) {
        List<Pond> window = new ArrayList<>(shaped.size());
        for (Pond pond : shaped) {
            if (pond.kind() != PondKind.LAKE) {
                window.add(pond);
            }
        }
        return window;
    }

    private static List<Pond> ownedPonds(WindowKey key, List<Pond> found) {
        List<Pond> owned = new ArrayList<>();
        for (Pond pond : found) {
            if (key.equals(WindowKey.owning(pond))) {
                owned.add(pond);
            }
        }
        return owned;
    }

    static void requireSeaConnectedHeads(WindowPlan plan, int seaLevel) {
        for (Reach reach : plan.reaches()) {
            if (requireTidal(plan.key(), reach, seaLevel)) {
                continue;
            }
            int mouth = reach.grade().length;
            while (mouth > 0 && reach.style()[mouth - 1] == ReachStyle.MOUTH) {
                mouth--;
            }
            if (mouth < reach.grade().length && reach.downstreamId() != 0L) {
                throw offSea(plan.key(), reach, mouth, ", but its mouth drains into reach " + reach.downstreamId() + " instead of the sea");
            }
            for (int point = 0; point < reach.grade().length; point++) {
                if (reach.grade()[point] < seaLevel) {
                    throw offSea(plan.key(), reach, point, ", below sea level " + seaLevel);
                }
                if (point < mouth && reach.style()[point] == ReachStyle.MOUTH) {
                    throw offSea(plan.key(), reach, point, ", but a mouth lies inside the reach, away from its sea end");
                }
                if (point >= mouth && reach.grade()[point] != seaLevel) {
                    throw offSea(plan.key(), reach, point, ", but the mouth must meet the sea at sea level " + seaLevel);
                }
            }
        }
        for (Pond pond : plan.ponds()) {
            if (pond.level() < seaLevel) {
                throw new IllegalStateException("Window " + plan.key() + " pond " + pond.id() + " at " + pond.floorX() + "," + pond.floorZ()
                        + " stands at " + pond.level() + ", below sea level " + seaLevel);
            }
        }
    }

    private static boolean requireTidal(WindowKey key, Reach reach, int seaLevel) {
        boolean any = false;
        boolean all = true;
        for (ReachStyle style : reach.style()) {
            any |= style == ReachStyle.TIDAL;
            all &= style == ReachStyle.TIDAL;
        }
        if (!any) {
            return false;
        }
        if (!all) {
            throw new IllegalStateException("Window " + key + " sea inlet " + reach.id() + " mixes tidal water with other water styles");
        }
        if (reach.downstreamId() != 0L) {
            throw offSea(key, reach, reach.grade().length - 1, ", but a sea inlet drains into reach " + reach.downstreamId() + " instead of the sea");
        }
        for (int point = 0; point < reach.grade().length; point++) {
            if (reach.grade()[point] != seaLevel) {
                throw offSea(key, reach, point, ", but a sea inlet stands at sea level " + seaLevel);
            }
        }
        return true;
    }

    private static IllegalStateException offSea(WindowKey key, Reach reach, int point, String rule) {
        return new IllegalStateException("Window " + key + " reach " + reach.id() + " " + reach.style()[point] + " point " + point + " at "
                + reach.xs()[point] + "," + reach.zs()[point] + " is graded " + reach.grade()[point] + rule);
    }

    private record Drainage(float[] filled, List<Basin> basins, DemGrid surface, int[] receivers, float[] accumulation, BitSet channels) {
    }

    private record DrainContext(HydrologySampleBuffer samples, BurnedTrunks trunks, BitSet inland, ClosedCells closed) {
    }
}
