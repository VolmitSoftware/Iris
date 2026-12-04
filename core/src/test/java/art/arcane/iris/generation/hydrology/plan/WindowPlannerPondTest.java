package art.arcane.iris.generation.hydrology.plan;

import art.arcane.iris.generation.hydrology.config.IrisHydrology;
import art.arcane.iris.generation.hydrology.grid.HeightLattice;
import art.arcane.iris.generation.hydrology.raster.TongueGuard;
import art.arcane.iris.generation.hydrology.raster.WaterHeads;
import art.arcane.iris.generation.hydrology.water.CupSet;
import art.arcane.iris.generation.hydrology.water.Pond;
import art.arcane.iris.generation.hydrology.water.PondKind;
import art.arcane.iris.generation.hydrology.water.PondMask;
import art.arcane.iris.generation.hydrology.water.PondPlanner;
import art.arcane.iris.generation.hydrology.water.Reach;
import art.arcane.iris.generation.hydrology.water.ReachShaper;
import art.arcane.iris.generation.hydrology.water.ReachStyle;
import art.arcane.iris.generation.hydrology.water.ShapedNetwork;
import org.junit.Test;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

import static art.arcane.iris.generation.hydrology.plan.WindowPlannerFixtures.LAND;
import static art.arcane.iris.generation.hydrology.plan.WindowPlannerFixtures.ORIGIN;
import static art.arcane.iris.generation.hydrology.plan.WindowPlannerFixtures.SEA_LEVEL;
import static art.arcane.iris.generation.hydrology.plan.WindowPlannerFixtures.SEED;
import static art.arcane.iris.generation.hydrology.plan.WindowPlannerFixtures.byId;
import static art.arcane.iris.generation.hydrology.plan.WindowPlannerFixtures.inPond;
import static art.arcane.iris.generation.hydrology.plan.WindowPlannerFixtures.minX;
import static art.arcane.iris.generation.hydrology.plan.WindowPlannerFixtures.noRegions;
import static art.arcane.iris.generation.hydrology.plan.WindowPlannerFixtures.planner;
import static art.arcane.iris.generation.hydrology.plan.WindowPlannerFixtures.regionPlanner;
import static art.arcane.iris.generation.hydrology.plan.WindowPlannerFixtures.regionPlans;
import static art.arcane.iris.generation.hydrology.plan.WindowPlannerFixtures.settings;
import static art.arcane.iris.generation.hydrology.plan.WindowPlannerFixtures.tier;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.spy;

public class WindowPlannerPondTest {
    @Test
    public void shrinkingPondReplansUntilItsChangedOutletStopsLowering() {
        HydrologySettings settings = settings(new IrisHydrology());
        SyntheticTerrain terrain = SyntheticTerrain.flat(100D).withPit(64D, 64D, 20D, 20D);
        int width = 41;
        long[] bits = new long[(width * width + 63) >>> 6];
        for (int z = -20; z <= 20; z++) {
            for (int x = -20; x <= 20; x++) {
                if (x * x + z * z < 400) {
                    int cell = (z + 20) * width + x + 20;
                    bits[cell >>> 6] |= 1L << cell;
                }
            }
        }
        Pond initial = new Pond(19L, PondKind.NATURAL, 100, 80, 84, 64, 100f,
                new PondMask(44, 44, 1, width, width, bits), 0L, 0, "water", 64, 64);
        PondPlanner ponds = spy(new PondPlanner(settings));
        doReturn(CupSet.EMPTY).when(ponds).subtractCups(any(), any(), any(), any());
        doReturn(List.of(initial)).when(ponds).ponds(any(), any(), any(), any(), any(), any());
        ReachShaper shaper = mock(ReachShaper.class);
        AtomicInteger passes = new AtomicInteger();
        doAnswer(call -> {
            List<Pond> water = call.getArgument(6);
            Pond pond = single(water);
            passes.incrementAndGet();
            int head = pond.level() > 96 ? 96 : 94;
            Reach outlet = new Reach(20L, settings.tiers().get(0), 0L, new float[]{64f, 64f}, new float[]{32f, 96f},
                    new int[]{head, head}, new float[]{2f, 2f}, new float[]{2f, 2f}, new ReachStyle[]{ReachStyle.RUN, ReachStyle.RUN}, 1000f);
            return new ShapedNetwork(List.of(outlet), List.of(pond.withOutletReachId(outlet.id())));
        }).when(shaper).shape(any(), any(), any(), any(), any(), any(), any(), any(), anyLong());
        WindowPlanner planner = new WindowPlanner(settings,
                new HeightLattice(terrain, WindowPlanner.FINE_CELL, false, 1 << 18), ponds, shaper);

        WindowComputation settled = planner.compute(ORIGIN, noRegions(ORIGIN));

        Pond pond = single(settled.allPonds());
        assertEquals(3, passes.get());
        assertEquals(94, pond.level());
        assertEquals(20L, pond.outletReachId());
        assertTrue(initial.mask().contains(83, 64));
        assertFalse(pond.mask().contains(83, 64));
        assertTrue(pond.mask().contains(64, 64));
        assertEquals(94, settled.allReaches().get(0).grade()[0]);
    }

    @Test
    public void planningStopsTonguesThatWouldRaiseTheBedOverMaxFill() {
        int stopped = 0;
        SyntheticTerrain terrain = SyntheticTerrain.southSlope(300D, 5D);
        for (long seed = 1L; seed <= 6L; seed++) {
            HydrologySettings settings = HydrologySettings.compile(new IrisHydrology(), seed, SyntheticTerrain.SEA_LEVEL, SyntheticTerrain.MIN_Y, SyntheticTerrain.MAX_Y);
            Reach river = new Reach(30L, settings.tiers().get(0), 0L, new float[]{64f, 64f}, new float[]{20f, 40f}, new int[]{200, 160},
                    new float[]{8f, 8f}, new float[]{2f, 2f}, new ReachStyle[]{ReachStyle.RUN, ReachStyle.WATERFALL}, 1000f);
            ReachShaper shaper = mock(ReachShaper.class);
            doAnswer(call -> new ShapedNetwork(List.of(river), List.of())).when(shaper).shape(any(), any(), any(), any(), any(), any(), any(), any(), anyLong());
            WindowPlanner planner = new WindowPlanner(settings, new HeightLattice(terrain, WindowPlanner.FINE_CELL, false, 1 << 18), new PondPlanner(settings), shaper);
            Reach planned = planner.compute(ORIGIN, noRegions(ORIGIN)).allReaches().get(0);
            ShapedNetwork expected = TongueGuard.guard(new ShapedNetwork(List.of(river), List.of()), (x, z) -> 300D - 5D * z, seed, SyntheticTerrain.SEA_LEVEL,
                    settings.deformation().maxFill());
            assertEquals("seed " + seed, expected.reaches().get(0), planned);
            stopped += planned.straightFalls().length;
        }
        assertTrue("stopped tongues " + stopped, stopped > 0);
    }

    @Test
    public void oversizedBasinsAreBreached() {
        int centre = 256;
        for (boolean deep : new boolean[]{true, false}) {
            SyntheticTerrain terrain = SyntheticTerrain.slopedPit(centre, centre, 96D, deep ? 40D : 12D);
            for (boolean capped : new boolean[]{true, false}) {
                IrisHydrology config = new IrisHydrology();
                config.getPonds().getSeeded().setEnabled(false);
                if (deep && !capped) {
                    config.getDrainage().setBreachDepth(64);
                }
                if (!deep && capped) {
                    config.getPonds().getNatural().setMaxArea(8192);
                }
                WindowComputation computation = planner(settings(config), terrain).compute(ORIGIN, noRegions(ORIGIN));
                assertEquals((deep ? "deep" : "wide") + " basin capped=" + capped + " ponds " + computation.allPonds(),
                        !capped, inPond(computation.allPonds(), centre, centre));
            }
        }
    }

    @Test
    public void regionLakesFeedReachesButStayInRegionPlans() {
        HydrologySettings settings = settings(new IrisHydrology());
        SyntheticTerrain terrain = SyntheticTerrain.crater(2304D, 2304D, 150, 700D);
        WindowKey key = WindowKey.containing(2304, 2304);
        List<RegionPlan> regions = regionPlans(settings, terrain, key, new HashMap<>());
        List<Pond> lakes = new ArrayList<>();
        List<Reach> trunks = new ArrayList<>();
        for (RegionPlan region : regions) {
            lakes.addAll(region.lakes());
            trunks.addAll(region.majorReaches());
        }
        assertEquals("region lakes " + lakes, 1, lakes.size());
        Pond lake = lakes.get(0);
        int leaving = 0;
        for (Reach trunk : trunks) {
            leaving += nearLake(lake, trunk.xs()[0], trunk.zs()[0]) ? 1 : 0;
        }
        assertTrue("L0 major rivers rising in the lake " + leaving, leaving >= 1);
        WindowComputation computation = planner(settings, terrain).compute(key, regions);
        for (Pond pond : computation.allPonds()) {
            assertTrue(pond + " is a window pond", pond.kind() != PondKind.LAKE);
            assertFalse(pond + " overlaps the lake", pond.mask().overlaps(lake.mask()));
        }
        assertNoInflowEndsBelowItsLake(computation.allReaches(), lakes);
        int inflows = 0;
        int outlets = 0;
        for (Reach reach : computation.allReaches()) {
            int last = reach.xs().length - 1;
            inflows += reach.downstreamId() == 0L && inPond(List.of(lake), reach.xs()[last], reach.zs()[last]) ? 1 : 0;
            boolean outlet = reach.style()[0] == ReachStyle.POND_OUTLET && reach.tier().equals(settings.majorTier());
            outlets += outlet && nearLake(lake, reach.xs()[0], reach.zs()[0]) ? 1 : 0;
        }
        assertTrue("reaches ending in the lake " + inflows, inflows >= 3);
        assertTrue("major lake outlet reaches " + outlets, outlets >= 1);
    }

    @Test
    public void windowSeesEveryLakeInItsComputeArea() {
        Map<Pond, RegionKey> owners = new HashMap<>();
        HydrologySettings fractal = HydrologySettings.compile(new IrisHydrology(), 2L, SEA_LEVEL, SyntheticTerrain.MIN_Y, SyntheticTerrain.MAX_Y);
        RegionPlanner fractalPlanner = regionPlanner(fractal, SyntheticTerrain.openFractal(2L));
        for (int rz = -2; rz <= 0; rz++) {
            for (int rx = 0; rx <= 2; rx++) {
                RegionKey key = new RegionKey(rx, rz);
                for (Pond lake : fractalPlanner.plan(key).lakes()) {
                    owners.put(lake, key);
                }
            }
        }
        HydrologySettings settings = settings(withoutMajorRivers());
        SyntheticTerrain valley = SyntheticTerrain.valleyLake().withPit(5300D, 2248D, 70D, 10D);
        RegionKey owner = new RegionKey(0, 0);
        Pond lake = single(regionPlanner(settings, valley).plan(owner).lakes());
        owners.put(lake, owner);
        int checked = 0;
        int beyondReaches = 0;
        for (Map.Entry<Pond, RegionKey> entry : owners.entrySet()) {
            PondMask mask = entry.getKey().mask();
            int minWx = Math.floorDiv(mask.originX(), WindowKey.SIZE) - 2;
            int maxWx = Math.floorDiv(mask.originX() + mask.width() * mask.step(), WindowKey.SIZE) + 2;
            int minWz = Math.floorDiv(mask.originZ(), WindowKey.SIZE) - 2;
            int maxWz = Math.floorDiv(mask.originZ() + mask.depth() * mask.step(), WindowKey.SIZE) + 2;
            for (int wz = minWz; wz <= maxWz; wz++) {
                for (int wx = minWx; wx <= maxWx; wx++) {
                    WindowKey window = new WindowKey(wx, wz);
                    if (maskTouchesComputeArea(mask, window)) {
                        assertTrue(entry.getKey() + " owned by " + entry.getValue() + " reaches " + window,
                                WindowPlanner.lakeRegions(window).contains(entry.getValue()));
                        beyondReaches += WindowPlanner.regions(window).contains(entry.getValue()) ? 0 : 1;
                        checked++;
                    }
                }
            }
        }
        assertTrue("window and lake pairs " + checked, checked >= 50);
        assertTrue("pairs outside the reach regions " + beyondReaches, beyondReaches >= 1);
        WindowKey key = new WindowKey(11, 4);
        assertFalse(WindowPlanner.regions(key).contains(owner));
        for (Pond pond : planner(settings, valley).compute(key, regionPlans(settings, valley, key, new HashMap<>())).allPonds()) {
            assertFalse(pond + " lies in the lake", pond.mask().overlaps(lake.mask()));
        }
        assertTrue("without the lake the pit holds a pond", inPond(planner(settings, valley).compute(key, noRegions(key)).allPonds(), 5300f, 2248f));
    }

    @Test
    public void lakeExemptsBasinFromBreaching() {
        IrisHydrology config = withoutMajorRivers();
        config.getPonds().getSeeded().setEnabled(false);
        HydrologySettings settings = settings(config);
        float pitX = 2960f;
        float pitZ = 2304f;
        SyntheticTerrain terrain = SyntheticTerrain.crater(2304D, 2304D, 150, 700D).withPit(pitX, pitZ, 32D, 6D);
        WindowKey key = WindowKey.containing(2304, 2304);
        List<RegionPlan> regions = regionPlans(settings, terrain, key, new HashMap<>());
        Pond lake = single(regions.stream().flatMap(region -> region.lakes().stream()).toList());
        assertFalse("the notch pit lies outside the lake", lake.mask().grownContains((int) pitX, (int) pitZ));
        assertTrue("the unbreached crater leaves the notch pit standing", inPond(planner(settings, terrain).compute(key, regions).allPonds(), pitX, pitZ));
        assertFalse("breaching the crater drains the notch pit", inPond(planner(settings, terrain).compute(key, noRegions(key)).allPonds(), pitX, pitZ));
    }

    @Test
    public void chainedCupsFollowPreliminaryChannels() {
        HydrologySettings settings = settings(new IrisHydrology());
        List<RegionPlan> regions = regionPlans(settings, SyntheticTerrain.openFractal(SEED), LAND, new HashMap<>());
        assertTrue("chained cups", count(planner(settings, SyntheticTerrain.openFractal(SEED)).compute(LAND, regions).allPonds(), PondKind.CHAINED) > 0);
        IrisHydrology unchained = new IrisHydrology();
        unchained.getPonds().getSeeded().setAlongChannels(false);
        HydrologySettings plain = settings(unchained);
        assertEquals(0, count(planner(plain, SyntheticTerrain.openFractal(SEED)).compute(LAND, regions).allPonds(), PondKind.CHAINED));
    }

    @Test
    public void noInflowEndsBelowTheLakeItEnters() {
        HydrologySettings settings = settings(new IrisHydrology());
        int lakeInflows = 0;
        for (long seed : new long[]{3L, 11L, 17L, 23L}) {
            SyntheticTerrain terrain = SyntheticTerrain.boxedFractal(seed, LAND.wx() * WindowKey.SIZE - 2D, LAND.wz() * WindowKey.SIZE - 2D,
                    2 * WindowKey.SIZE);
            Map<RegionKey, RegionPlan> cache = new HashMap<>();
            for (int wz = LAND.wz(); wz <= LAND.wz() + 1; wz++) {
                for (int wx = LAND.wx(); wx <= LAND.wx() + 1; wx++) {
                    WindowKey key = new WindowKey(wx, wz);
                    List<RegionPlan> regions = regionPlans(settings, terrain, key, cache);
                    List<Pond> lakes = new ArrayList<>();
                    for (RegionPlan region : regions) {
                        lakes.addAll(region.lakes());
                    }
                    lakeInflows += assertNoInflowEndsBelowItsLake(planner(settings, terrain).compute(key, regions).allReaches(), lakes);
                }
            }
        }
        assertTrue("reaches ending in a lake " + lakeInflows, lakeInflows > 0);
    }

    @Test
    public void settledPondsKeepTheirInflowsAndOutletsOnTheirShore() {
        HydrologySettings settings = settings(new IrisHydrology());
        int outlets = 0;
        int inflows = 0;
        int loweredInSample = 0;
        for (long seed : new long[]{1L, 2L, 5L, 8L}) {
            SyntheticTerrain terrain = SyntheticTerrain.boxedFractal(seed, LAND.wx() * WindowKey.SIZE - 2D, LAND.wz() * WindowKey.SIZE - 2D,
                    2 * WindowKey.SIZE);
            Map<RegionKey, RegionPlan> cache = new HashMap<>();
            for (int wz = LAND.wz(); wz <= LAND.wz() + 1; wz++) {
                for (int wx = LAND.wx(); wx <= LAND.wx() + 1; wx++) {
                    WindowKey key = new WindowKey(wx, wz);
                    List<RegionPlan> regions = regionPlans(settings, terrain, key, cache);
                    Set<Long> lowered = new HashSet<>();
                    WindowComputation computation = loweringWatched(settings, terrain, lowered).compute(key, regions);
                    for (Pond pond : computation.allPonds()) {
                        loweredInSample += lowered.contains(pond.id()) ? 1 : 0;
                    }
                    List<Pond> water = new ArrayList<>(computation.allPonds());
                    for (RegionPlan region : regions) {
                        water.addAll(region.lakes());
                    }
                    for (Reach reach : computation.allReaches()) {
                        int last = reach.xs().length - 1;
                        if (reach.downstreamId() != 0L || reach.grade()[last] <= settings.seaLevel()
                                || nearWindowEdge(reach.xs()[last]) || nearWindowEdge(reach.zs()[last])) {
                            continue;
                        }
                        Pond entered = null;
                        for (Pond pond : water) {
                            if (nearMask(pond.mask(), reach.xs()[last], reach.zs()[last], WindowPlanner.CELL)) {
                                entered = pond;
                                break;
                            }
                        }
                        assertNotNull(reach + " ends inland at " + reach.xs()[last] + "," + reach.zs()[last] + " off every pond shore", entered);
                        inflows++;
                        assertTrue(reach + " ends at " + reach.grade()[last] + " below the pond it enters at " + entered.level(),
                                reach.grade()[last] >= entered.level());
                    }
                    Map<Long, Reach> byId = byId(computation.allReaches());
                    for (Pond pond : computation.allPonds()) {
                        Reach outlet = byId.get(pond.outletReachId());
                        if (outlet == null) {
                            continue;
                        }
                        outlets++;
                        assertOutletLeavesAtThePondHead(pond, outlet);
                        assertTrue(pond + " outlet " + outlet + " starts above it", outlet.grade()[0] <= pond.level());
                    }
                }
            }
        }
        assertTrue("pond outlets " + outlets, outlets > 0);
        assertTrue("pond inflows " + inflows, inflows > 0);
        assertTrue("ponds the shaper lowered and the planner settled " + loweredInSample, loweredInSample > 0);
    }

    private static WindowPlanner loweringWatched(HydrologySettings settings, SyntheticTerrain terrain, Set<Long> lowered) {
        ReachShaper shaper = spy(new ReachShaper(settings));
        doAnswer(call -> {
            List<Pond> planned = call.getArgument(6);
            ShapedNetwork network = (ShapedNetwork) call.callRealMethod();
            Map<Long, Integer> levels = new HashMap<>();
            for (Pond pond : planned) {
                levels.put(pond.id(), pond.level());
            }
            for (Pond pond : network.ponds()) {
                Integer level = levels.get(pond.id());
                if (level != null && pond.level() < level) {
                    lowered.add(pond.id());
                }
            }
            return network;
        }).when(shaper).shape(any(), any(), any(), any(), any(), any(), any(), any(), anyLong());
        return new WindowPlanner(settings,
                new HeightLattice(terrain, WindowPlanner.FINE_CELL, false, 1 << 21), new PondPlanner(settings), shaper);
    }

    private static boolean nearWindowEdge(float coordinate) {
        int offset = Math.floorMod((int) Math.floor(coordinate), WindowKey.SIZE);
        return offset < WindowPlanner.CELL || offset >= WindowKey.SIZE - WindowPlanner.CELL;
    }

    @Test
    public void pondOutletsAndConfluencesMeetConnectedWater() {
        int outlets = 0;
        int feeders = 0;
        for (long seed = 1L; seed <= 7L; seed++) {
            PlannedScene scene = PlannedScene.plan(SyntheticTerrain.openFractal(seed), PlannedScene.packSettings(SEED), 1, 1);
            assertEquals("detached outlets on openFractal(" + seed + ")", List.of(), WaterInvariants.detachedOutlets(scene));
            assertEquals("confluence tongues on openFractal(" + seed + ")", List.of(), WaterInvariants.confluenceTongues(scene));
            outlets += WaterInvariants.checkedPonds(scene).size();
            feeders += WaterInvariants.checkedFeeders(scene).size();
        }
        assertTrue("pond outlets checked " + outlets, outlets >= 50);
        assertTrue("confluence feeders checked " + feeders, feeders >= 300);
    }

    private static void assertOutletLeavesAtThePondHead(Pond pond, Reach outlet) {
        PondMask mask = pond.mask();
        int leading = 0;
        while (leading + 1 < outlet.xs().length && touchesShore(mask, outlet, leading)) {
            leading++;
        }
        assertTrue(pond + " outlet " + outlet.id() + " starts off its shore at " + outlet.xs()[0] + "," + outlet.zs()[0], leading > 0);
        int head = WaterHeads.standing(pond.level(), SEA_LEVEL);
        for (int segment = 0; segment < leading; segment++) {
            int[] box = segmentBox(outlet, segment);
            for (int z = box[1]; z <= box[3]; z++) {
                for (int x = box[0]; x <= box[2]; x++) {
                    int[] covering = nearestCovering(outlet, x, z);
                    if (covering[0] == segment && onShore(mask, x, z)) {
                        assertEquals(pond + " outlet " + outlet.id() + " water at " + x + "," + z, head,
                                WaterHeads.snap(outlet.grade()[covering[1]], SEA_LEVEL, outlet.tier().stepHeight()));
                    }
                }
            }
        }
    }

    private static boolean touchesShore(PondMask mask, Reach outlet, int segment) {
        int[] box = segmentBox(outlet, segment);
        for (int z = box[1]; z <= box[3]; z++) {
            for (int x = box[0]; x <= box[2]; x++) {
                if (onShore(mask, x, z) && covers(outlet, segment, x, z)) {
                    return true;
                }
            }
        }
        return false;
    }

    private static boolean onShore(PondMask mask, int x, int z) {
        return mask.contains(x, z) || mask.contains(x + 1, z) || mask.contains(x - 1, z) || mask.contains(x, z + 1) || mask.contains(x, z - 1);
    }

    private static int[] segmentBox(Reach reach, int segment) {
        float radius = Math.max(reach.halfWidth()[segment], reach.halfWidth()[segment + 1]);
        return new int[]{(int) Math.floor(Math.min(reach.xs()[segment], reach.xs()[segment + 1]) - radius),
                (int) Math.floor(Math.min(reach.zs()[segment], reach.zs()[segment + 1]) - radius),
                (int) Math.ceil(Math.max(reach.xs()[segment], reach.xs()[segment + 1]) + radius),
                (int) Math.ceil(Math.max(reach.zs()[segment], reach.zs()[segment + 1]) + radius)};
    }

    private static int[] nearestCovering(Reach reach, int x, int z) {
        double nearest = Double.POSITIVE_INFINITY;
        int[] found = {-1, -1};
        for (int segment = 0; segment + 1 < reach.xs().length; segment++) {
            double t = WaterInvariants.along(reach, segment, x, z);
            double distance = WaterInvariants.offset(reach, segment, t, x, z);
            if (distance <= WaterInvariants.width(reach, segment, t) && distance < nearest) {
                nearest = distance;
                found[0] = segment;
                found[1] = t < 0.5D ? segment : segment + 1;
            }
        }
        return found;
    }

    private static boolean covers(Reach reach, int segment, int x, int z) {
        double t = WaterInvariants.along(reach, segment, x, z);
        return WaterInvariants.offset(reach, segment, t, x, z) <= WaterInvariants.width(reach, segment, t);
    }

    private static boolean nearMask(PondMask mask, float x, float z, int distance) {
        for (int dz = -distance; dz <= distance; dz++) {
            for (int dx = -distance; dx <= distance; dx++) {
                if (mask.contains((int) Math.floor(x) + dx, (int) Math.floor(z) + dz)) {
                    return true;
                }
            }
        }
        return false;
    }

    private static int assertNoInflowEndsBelowItsLake(List<Reach> reaches, List<Pond> lakes) {
        int checked = 0;
        for (Reach reach : reaches) {
            int last = reach.xs().length - 1;
            if (reach.downstreamId() != 0L) {
                continue;
            }
            for (Pond lake : lakes) {
                if (lake.mask().contains((int) Math.floor(reach.xs()[last]), (int) Math.floor(reach.zs()[last]))) {
                    checked++;
                    assertTrue(reach + " ends at " + reach.grade()[last] + " below lake " + lake.id() + " at " + lake.level(),
                            reach.grade()[last] >= lake.level());
                }
            }
        }
        return checked;
    }

    private static IrisHydrology withoutMajorRivers() {
        IrisHydrology config = new IrisHydrology();
        config.getTiers().get(2).setMinCatchment(1.0e7D);
        return config;
    }

    private static Pond single(List<Pond> ponds) {
        assertEquals("ponds " + ponds, 1, ponds.size());
        return ponds.get(0);
    }

    private static int count(List<Pond> ponds, PondKind kind) {
        int matching = 0;
        for (Pond pond : ponds) {
            matching += pond.kind() == kind ? 1 : 0;
        }
        return matching;
    }

    private static boolean maskTouchesComputeArea(PondMask mask, WindowKey window) {
        int minX = (window.wx() - 1) * WindowKey.SIZE;
        int minZ = (window.wz() - 1) * WindowKey.SIZE;
        for (int j = 0; j < mask.depth(); j++) {
            for (int i = 0; i < mask.width(); i++) {
                int x = mask.originX() + i * mask.step();
                int z = mask.originZ() + j * mask.step();
                if (x >= minX && x < minX + 3 * WindowKey.SIZE && z >= minZ && z < minZ + 3 * WindowKey.SIZE && mask.contains(x, z)) {
                    return true;
                }
            }
        }
        return false;
    }

    private static boolean nearLake(Pond lake, float x, float z) {
        int step = lake.mask().step();
        for (int dz = -2 * step; dz <= 2 * step; dz += step) {
            for (int dx = -2 * step; dx <= 2 * step; dx += step) {
                if (lake.mask().contains((int) Math.floor(x) + dx, (int) Math.floor(z) + dz)) {
                    return true;
                }
            }
        }
        return false;
    }
}
