package art.arcane.iris.generation.hydrology.plan;

import art.arcane.iris.generation.hydrology.config.IrisHydrology;
import art.arcane.iris.generation.hydrology.config.IrisHydrologyTier;
import art.arcane.iris.generation.hydrology.grid.HeightLattice;
import art.arcane.iris.generation.hydrology.raster.WaterRole;
import art.arcane.iris.generation.hydrology.water.CupSet;
import art.arcane.iris.generation.hydrology.water.HydrologyTier;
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

import static art.arcane.iris.generation.hydrology.plan.WindowPlannerFixtures.LAND;
import static art.arcane.iris.generation.hydrology.plan.WindowPlannerFixtures.ORIGIN;
import static art.arcane.iris.generation.hydrology.plan.WindowPlannerFixtures.RIM_CUT;
import static art.arcane.iris.generation.hydrology.plan.WindowPlannerFixtures.SEA_LEVEL;
import static art.arcane.iris.generation.hydrology.plan.WindowPlannerFixtures.SEED;
import static art.arcane.iris.generation.hydrology.plan.WindowPlannerFixtures.assertNoSeaLevelCanyon;
import static art.arcane.iris.generation.hydrology.plan.WindowPlannerFixtures.maxX;
import static art.arcane.iris.generation.hydrology.plan.WindowPlannerFixtures.minX;
import static art.arcane.iris.generation.hydrology.plan.WindowPlannerFixtures.noRegions;
import static art.arcane.iris.generation.hydrology.plan.WindowPlannerFixtures.planner;
import static art.arcane.iris.generation.hydrology.plan.WindowPlannerFixtures.pondAt;
import static art.arcane.iris.generation.hydrology.plan.WindowPlannerFixtures.regionPlans;
import static art.arcane.iris.generation.hydrology.plan.WindowPlannerFixtures.settings;
import static art.arcane.iris.generation.hydrology.plan.WindowPlannerFixtures.tier;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.spy;

public class WindowPlannerSeaLevelTest {
    private static final double COAST_DROP = 20D;

    private static final double CLIFF_COAST_X = 300D;

    private static final double HOLLOW_X = 600D;

    private static final double HOLLOW_Z = 512D;

    private static final double HOLLOW_RADIUS = 100D;

    private static final double HOLLOW_DEPTH = 64D;

    private static final double PIT_X = 900D;

    private static final double PIT_Z = 512D;

    private static final double PIT_RADIUS = 50D;

    private static final double PIT_DEPTH = 30D;

    private static final int DEEP_CUT = 12;

    private static final int SLIVER_REACH = 32;

    private static final double HOLLOW_EDGE = 8D;

    private static final double CRATER_X = 512D;

    private static final double CRATER_Z = 512D;

    private static final int CRATER_SPILL = 75;

    private static final double CRATER_RIM = 120D;

    private static final long DELTA_SEED = 5L;

    @Test
    public void seaConnectedHeadsAcceptWholeTidalReachesAtSeaLevelOnly() {
        HydrologySettings settings = settings(new IrisHydrology());
        WindowKey key = new WindowKey(0, 0);
        int sea = settings.seaLevel();
        WindowPlanner.requireSeaConnectedHeads(new WindowPlan(key, List.of(tidal(settings, sea, 0L, ReachStyle.TIDAL)), List.of()), sea);
        assertThrows(IllegalStateException.class,
                () -> WindowPlanner.requireSeaConnectedHeads(new WindowPlan(key, List.of(tidal(settings, sea + 2, 0L, ReachStyle.TIDAL)), List.of()), sea));
        assertThrows(IllegalStateException.class,
                () -> WindowPlanner.requireSeaConnectedHeads(new WindowPlan(key, List.of(tidal(settings, sea, 9L, ReachStyle.TIDAL)), List.of()), sea));
        assertThrows(IllegalStateException.class,
                () -> WindowPlanner.requireSeaConnectedHeads(new WindowPlan(key, List.of(tidal(settings, sea, 0L, ReachStyle.RUN)), List.of()), sea));
    }

    private static Reach tidal(HydrologySettings settings, int grade, long downstream, ReachStyle last) {
        return new Reach(5L, settings.tidalTier(), downstream, new float[]{0f, 8f}, new float[]{0f, 0f}, new int[]{grade, grade},
                new float[]{2f, 4f}, new float[]{1f, 1f}, new ReachStyle[]{ReachStyle.TIDAL, last}, 0f);
    }

    @Test
    public void seaConnectedHeadsSitAtSeaLevel() {
        HydrologySettings settings = PlannedScene.packSettings(SEED);
        PlannedScene fractal = PlannedScene.plan(SyntheticTerrain.openFractal(1L).lowered(COAST_DROP), settings, 2, 2);
        PlannedScene cliff = PlannedScene.plan(SyntheticTerrain.cliffCoast(CLIFF_COAST_X), settings, 2, 2);
        SeaColumns fractalColumns = assertSeaConnectedHeads("openFractal(1) lowered " + COAST_DROP, fractal);
        SeaColumns cliffColumns = assertSeaConnectedHeads("cliffCoast(" + CLIFF_COAST_X + ")", cliff);
        assertTrue("mouth vertices on the coastal fractal " + fractalColumns.vertices(), fractalColumns.vertices() >= 100);
        assertTrue("mouth columns on the coastal fractal " + fractalColumns.mouths(), fractalColumns.mouths() >= 1000);
        assertTrue("mouth columns on the cliff coast " + cliffColumns.mouths(), cliffColumns.mouths() >= 1000);
    }

    @Test
    public void coastalBanksNeverRaiseTheSeaFloor() {
        PlannedScene scene = PlannedScene.plan(SyntheticTerrain.openFractal(1L).lowered(COAST_DROP), PlannedScene.packSettings(SEED), 2, 2);
        int banksInTheSea = 0;
        int raised = 0;
        int emergent = 0;
        int holding = 0;
        String first = null;
        for (int z = scene.minZ() + WaterInvariants.EDGE_MARGIN; z <= scene.maxZ() - WaterInvariants.EDGE_MARGIN; z++) {
            for (int x = scene.minX() + WaterInvariants.EDGE_MARGIN; x <= scene.maxX() - WaterInvariants.EDGE_MARGIN; x++) {
                int natural = scene.natural(x, z);
                if (natural >= SEA_LEVEL || scene.head(x, z) != Integer.MIN_VALUE) {
                    continue;
                }
                banksInTheSea += scene.role(x, z) == WaterRole.BANK ? 1 : 0;
                int ground = scene.terrain(x, z);
                if (ground <= natural) {
                    continue;
                }
                if (holdsWaterAboveTheSea(scene, x, z)) {
                    holding++;
                    continue;
                }
                raised++;
                emergent += ground >= SEA_LEVEL ? 1 : 0;
                if (first == null) {
                    first = scene.role(x, z) + " at " + x + "," + z + " raised from " + natural + " to " + ground;
                }
            }
        }
        assertTrue("bank columns in the sea " + banksInTheSea, banksInTheSea >= 1000);
        assertEquals("sea columns raised " + raised + " (" + emergent + " out of the sea, " + holding + " holding water above the sea), first "
                + first, 0, raised);
    }

    private static boolean holdsWaterAboveTheSea(PlannedScene scene, int x, int z) {
        int[][] sides = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
        for (int[] side : sides) {
            if (scene.head(x + side[0], z + side[1]) > SEA_LEVEL) {
                return true;
            }
        }
        return false;
    }

    @Test
    public void coastalDeltasBelongToOneWindowAndPersist() {
        IrisHydrology config = PlannedScene.packConfig();
        for (IrisHydrologyTier tier : config.getTiers()) {
            tier.getDelta().setChannels(2);
        }
        HydrologySettings settings = HydrologySettings.compile(config, SEED, SEA_LEVEL, SyntheticTerrain.MIN_Y, SyntheticTerrain.MAX_Y);
        SyntheticTerrain coast = SyntheticTerrain.boxedFractal(DELTA_SEED, LAND.wx() * WindowKey.SIZE - 2D, LAND.wz() * WindowKey.SIZE - 2D,
                2 * WindowKey.SIZE);
        Map<WindowKey, WindowComputation> fanned = coastalWindows(settings, coast);
        Set<Long> plain = new HashSet<>();
        for (WindowComputation computation : coastalWindows(PlannedScene.packSettings(SEED), coast).values()) {
            for (Reach reach : computation.allReaches()) {
                plain.add(reach.id());
            }
        }
        Map<Long, WindowKey> owners = new HashMap<>();
        int shared = 0;
        for (Map.Entry<WindowKey, WindowComputation> entry : fanned.entrySet()) {
            WindowPlan owned = entry.getValue().owned();
            for (Reach reach : owned.reaches()) {
                if (plain.contains(reach.id())) {
                    continue;
                }
                assertNull("delta channel " + reach.id() + " has one owner", owners.put(reach.id(), entry.getKey()));
                int last = reach.xs().length - 1;
                assertEquals(reach + " belongs to the window of its sea end", entry.getKey(),
                        WindowKey.containing((int) Math.floor(reach.xs()[last]), (int) Math.floor(reach.zs()[last])));
                assertEquals(reach + " drains to the sea", 0L, reach.downstreamId());
                for (int point = 0; point < reach.grade().length; point++) {
                    assertEquals(reach + " point " + point, ReachStyle.MOUTH, reach.style()[point]);
                    assertEquals(reach + " point " + point, SEA_LEVEL, reach.grade()[point]);
                }
                for (Map.Entry<WindowKey, WindowComputation> other : fanned.entrySet()) {
                    if (other.getKey().equals(entry.getKey())) {
                        continue;
                    }
                    for (Reach seen : other.getValue().allReaches()) {
                        if (seen.id() == reach.id()) {
                            shared++;
                            assertEquals(reach + " seen from " + other.getKey(), reach, seen);
                        }
                    }
                }
            }
            assertEquals(entry.getKey() + " plan round-trips its delta", owned,
                    HydrologyPlanCodec.decodeWindow(settings, HydrologyPlanCodec.encode(settings, owned)).orElseThrow());
        }
        assertTrue("delta channels on the bounded coast " + owners.size(), owners.size() >= 8);
        assertTrue("delta channels also planned by a neighbouring window " + shared, shared >= 8);
    }

    private static Map<WindowKey, WindowComputation> coastalWindows(HydrologySettings settings, SyntheticTerrain terrain) {
        Map<RegionKey, RegionPlan> regions = new HashMap<>();
        Map<WindowKey, WindowComputation> computations = new HashMap<>();
        for (int wz = LAND.wz(); wz <= LAND.wz() + 1; wz++) {
            for (int wx = LAND.wx(); wx <= LAND.wx() + 1; wx++) {
                WindowKey key = new WindowKey(wx, wz);
                computations.put(key, planner(settings, terrain).compute(key, regionPlans(settings, terrain, key, regions)));
            }
        }
        return computations;
    }

    @Test
    public void planWithAMouthBelowSeaFailsClosed() {
        HydrologySettings settings = settings(new IrisHydrology());
        Reach mouth = coastal(4711L, settings.tiers().get(0), SEA_LEVEL - 1, ReachStyle.MOUTH);
        assertFailsClosed(settings, List.of(mouth), List.of(), "reach 4711");
    }

    @Test
    public void seaSliversInsideAReachLeaveNoMouthsTrenchesOrLostPonds() {
        HydrologySettings settings = settings(new IrisHydrology());
        PlannedScene dry = PlannedScene.plan(SyntheticTerrain.valleySlope().withPit(PIT_X, PIT_Z, PIT_RADIUS, PIT_DEPTH), settings, 2, 2);
        int dryCuts = deepCuts(dry);
        for (double stripX : new double[]{817D, 841D}) {
            PlannedScene scene = PlannedScene.plan(SyntheticTerrain.seaStrip(stripX, 4D).withPit(PIT_X, PIT_Z, PIT_RADIUS, PIT_DEPTH), settings, 2, 2);
            int crossing = 0;
            for (Reach reach : scene.reaches()) {
                for (int point = 0; point < reach.style().length; point++) {
                    assertNotEquals(reach + " point " + point + " over the sliver at x " + stripX + " is a mouth", ReachStyle.MOUTH, reach.style()[point]);
                    crossing += reach.xs()[point] >= stripX - 2D && reach.xs()[point] < stripX + 6D ? 1 : 0;
                }
            }
            assertTrue("reach points crossing the sea sliver at x " + stripX + ": " + crossing, crossing > 0);
            int away = assertPondsOffTheSliverChainAreKept(dry, scene, stripX);
            assertTrue("ponds away from the sea sliver at x " + stripX + ": " + away, away > 10);
            int cuts = deepCuts(scene);
            assertTrue("reach points cut more than " + DEEP_CUT + " below the ground with the sliver at x " + stripX + ": " + cuts + ", without it "
                    + dryCuts, cuts <= dryCuts + dryCuts / 50);
        }
    }

    private static int assertPondsOffTheSliverChainAreKept(PlannedScene dry, PlannedScene scene, double stripX) {
        Map<Long, Pond> ponds = new HashMap<>();
        for (Pond pond : scene.ponds()) {
            ponds.put(pond.id(), pond);
        }
        Set<Long> chain = pondsDownstreamOfTheSliver(dry, stripX);
        int away = 0;
        for (Pond pond : dry.ponds()) {
            if (Math.abs(pond.floorX() - stripX) <= SLIVER_REACH) {
                continue;
            }
            Pond kept = ponds.get(pond.id());
            assertNotNull(pond + " beyond the sea sliver at x " + stripX + " is kept", kept);
            if (!chain.contains(pond.id())) {
                away++;
                assertEquals(pond + " level with the sea sliver at x " + stripX, pond.level(), kept.level());
            }
        }
        return away;
    }

    private static Set<Long> pondsDownstreamOfTheSliver(PlannedScene dry, double stripX) {
        Map<Long, Reach> reaches = new HashMap<>();
        for (Reach reach : dry.reaches()) {
            reaches.put(reach.id(), reach);
        }
        Set<Long> chain = new HashSet<>();
        List<Reach> frontier = new ArrayList<>();
        for (Reach reach : dry.reaches()) {
            for (float x : reach.xs()) {
                if (Math.abs(x - stripX) <= SLIVER_REACH) {
                    chain.add(reach.id());
                    frontier.add(reach);
                    break;
                }
            }
        }
        Set<Long> exempt = new HashSet<>();
        for (Pond pond : dry.ponds()) {
            if (Math.abs(pond.floorX() - stripX) <= SLIVER_REACH) {
                exempt.add(pond.id());
                follow(reaches.get(pond.outletReachId()), chain, frontier);
            }
        }
        for (int index = 0; index < frontier.size(); index++) {
            Reach reach = frontier.get(index);
            follow(reaches.get(reach.downstreamId()), chain, frontier);
            int last = reach.xs().length - 1;
            for (Pond pond : dry.ponds()) {
                if (pond.mask().nearest(reach.xs()[last], reach.zs()[last], reach.halfWidth()[last] + 2f) != null) {
                    exempt.add(pond.id());
                    follow(reaches.get(pond.outletReachId()), chain, frontier);
                }
            }
        }
        return exempt;
    }

    private static void follow(Reach reach, Set<Long> chain, List<Reach> frontier) {
        if (reach != null && chain.add(reach.id())) {
            frontier.add(reach);
        }
    }

    private static int deepCuts(PlannedScene scene) {
        int deep = 0;
        for (Reach reach : scene.reaches()) {
            for (int point = 0; point < reach.grade().length; point++) {
                int x = (int) Math.floor(reach.xs()[point]);
                int z = (int) Math.floor(reach.zs()[point]);
                if (pondAt(scene.ponds(), x, z) == null && scene.natural(x, z) - reach.grade()[point] > DEEP_CUT) {
                    deep++;
                }
            }
        }
        return deep;
    }

    @Test
    public void inlandBelowSeaHollowsHoldPondsNotMouths() {
        HydrologySettings settings = settings(new IrisHydrology());
        SyntheticTerrain hollow = SyntheticTerrain.valleySlope().withPit(HOLLOW_X, HOLLOW_Z, HOLLOW_RADIUS, HOLLOW_DEPTH);
        assertTrue("the hollow floor lies far below the sea", hollow.natural(HOLLOW_X, HOLLOW_Z) < SEA_LEVEL - 20D);
        PlannedScene inland = PlannedScene.plan(hollow.withLand((x, z) -> true), settings, 2, 2);
        Pond pond = pondAt(inland.ponds(), HOLLOW_X, HOLLOW_Z);
        assertNotNull("a pond holds the inland hollow, ponds " + inland.ponds(), pond);
        assertEquals("the inland hollow holds water at the sea surface " + pond, SEA_LEVEL, pond.level());
        int inflows = 0;
        for (Reach reach : inland.reaches()) {
            for (int point = 0; point < reach.style().length; point++) {
                assertNotEquals(reach + " point " + point + " is a sea mouth inland", ReachStyle.MOUTH, reach.style()[point]);
            }
            int last = reach.xs().length - 1;
            if (pond.mask().contains((int) Math.floor(reach.xs()[last]), (int) Math.floor(reach.zs()[last]))) {
                inflows++;
                assertEquals(reach + " ends in the hollow pond", 0L, reach.downstreamId());
                assertTrue(reach + " meets the hollow pond at or above its level", reach.grade()[last] >= pond.level());
            }
        }
        assertTrue("streams draining into the hollow end in its pond: " + inflows, inflows > 0);
        assertEquals("the inland hollow pond has no outlet", 0L, pond.outletReachId());
        assertNoSeaLevelCanyon(inland, hollow);
        PlannedScene valley = PlannedScene.plan(SyntheticTerrain.valleySlope().withLand((x, z) -> true), settings, 2, 2);
        int beyond = deepCutsBeyond(inland, HOLLOW_X + 1.5D * HOLLOW_RADIUS);
        int open = deepCutsBeyond(valley, HOLLOW_X + 1.5D * HOLLOW_RADIUS);
        assertTrue("reach points cut more than " + DEEP_CUT + " deep past the hollow rim: " + beyond + ", in the same valley without the hollow "
                + open, beyond <= open + open / 50);
        assertEquals("the hollow centre is pond water", WaterRole.POND, inland.role((int) HOLLOW_X, (int) HOLLOW_Z));
        assertEquals("the hollow pond surface", SEA_LEVEL, inland.head((int) HOLLOW_X, (int) HOLLOW_Z));
        for (int z = inland.minZ() + WaterInvariants.EDGE_MARGIN; z <= inland.maxZ() - WaterInvariants.EDGE_MARGIN; z++) {
            for (int x = inland.minX() + WaterInvariants.EDGE_MARGIN; x <= inland.maxX() - WaterInvariants.EDGE_MARGIN; x++) {
                assertNotEquals("no sea mouth water inland at " + x + "," + z, WaterRole.MOUTH, inland.role(x, z));
            }
        }
        PlannedScene sea = PlannedScene.plan(hollow, settings, 2, 2);
        assertNull("the same hollow with sea intent is the sea, not a pond", pondAt(sea.ponds(), HOLLOW_X, HOLLOW_Z));
        int mouths = 0;
        for (Reach reach : sea.reaches()) {
            int last = reach.xs().length - 1;
            if (reach.style()[last] == ReachStyle.MOUTH && Math.hypot(reach.xs()[last] - HOLLOW_X, reach.zs()[last] - HOLLOW_Z) < HOLLOW_RADIUS) {
                mouths++;
            }
        }
        assertTrue("streams entering the sea-intent hollow keep their mouths: " + mouths, mouths > 0);
    }

    @Test
    public void pondlessInlandHollowsStopStreamsAtTheirEdge() {
        HydrologySettings settings = settings(new IrisHydrology());
        SyntheticTerrain hollow = SyntheticTerrain.valleySlope().withPit(HOLLOW_X, HOLLOW_Z, HOLLOW_RADIUS, HOLLOW_DEPTH).withLand((x, z) -> true)
                .withPondsBlocked((x, z) -> Math.hypot(x - HOLLOW_X, z - HOLLOW_Z) < HOLLOW_RADIUS);
        PlannedScene scene = PlannedScene.plan(hollow, settings, 2, 2);
        assertNull("no pond fills a hollow whose policy blocks ponds", pondAt(scene.ponds(), HOLLOW_X, HOLLOW_Z));
        int edges = 0;
        for (Reach reach : scene.reaches()) {
            for (int point = 0; point < reach.grade().length; point++) {
                double ground = hollow.natural(reach.xs()[point], reach.zs()[point]);
                assertNotEquals(reach + " point " + point + " is a sea mouth inland", ReachStyle.MOUTH, reach.style()[point]);
                assertTrue(reach + " point " + point + " runs into the hollow over ground at " + ground, ground >= SEA_LEVEL - HOLLOW_EDGE);
            }
            int last = reach.xs().length - 1;
            if (reach.downstreamId() == 0L && Math.hypot(reach.xs()[last] - HOLLOW_X, reach.zs()[last] - HOLLOW_Z) < HOLLOW_RADIUS) {
                edges++;
                assertTrue(reach + " ends at the hollow edge", hollow.natural(reach.xs()[last], reach.zs()[last]) < SEA_LEVEL + HOLLOW_EDGE);
            }
        }
        assertTrue("streams draining into the hollow end at its edge: " + edges, edges > 0);
        assertNoSeaLevelCanyon(scene, hollow);
    }

    private static int deepCutsBeyond(PlannedScene scene, double minX) {
        int deep = 0;
        for (Reach reach : scene.reaches()) {
            for (int point = 0; point < reach.grade().length; point++) {
                int x = (int) Math.floor(reach.xs()[point]);
                int z = (int) Math.floor(reach.zs()[point]);
                if (x > minX && pondAt(scene.ponds(), x, z) == null && scene.natural(x, z) - reach.grade()[point] > DEEP_CUT) {
                    deep++;
                }
            }
        }
        return deep;
    }

    @Test
    public void deepInlandHollowsKeepTheirRim() {
        HydrologySettings settings = settings(new IrisHydrology());
        SyntheticTerrain crater = SyntheticTerrain.crater(CRATER_X, CRATER_Z, CRATER_SPILL, CRATER_RIM)
                .withLand((x, z) -> Math.hypot(x - CRATER_X, z - CRATER_Z) < CRATER_RIM + 50D);
        double floor = crater.natural(CRATER_X, CRATER_Z);
        assertTrue("the crater floor lies below the sea and deeper than the breach depth under its spill " + floor,
                floor < SEA_LEVEL && CRATER_SPILL - floor > settings.drainage().breachDepth());
        PlannedScene scene = PlannedScene.plan(crater, settings, 2, 2);
        Pond pond = pondAt(scene.ponds(), CRATER_X, CRATER_Z);
        assertNotNull("a pond holds the crater floor, ponds " + scene.ponds(), pond);
        assertEquals(pond.toString(), SEA_LEVEL, pond.level());
        assertEquals("the crater pond has no outlet " + pond, 0L, pond.outletReachId());
        int rim = 0;
        for (Reach reach : scene.reaches()) {
            for (int point = 0; point < reach.grade().length; point++) {
                double distance = Math.hypot(reach.xs()[point] - CRATER_X, reach.zs()[point] - CRATER_Z);
                if (distance < 0.5D * CRATER_RIM || distance > CRATER_RIM + 100D) {
                    continue;
                }
                rim++;
                double ground = crater.natural(reach.xs()[point], reach.zs()[point]);
                assertNotEquals(reach + " point " + point + " is a sea mouth in the crater", ReachStyle.MOUTH, reach.style()[point]);
                assertTrue(reach + " point " + point + " cuts through the crater rim, graded " + reach.grade()[point] + " under ground " + ground,
                        ground - reach.grade()[point] <= RIM_CUT);
            }
        }
        assertTrue("reach points on the crater walls " + rim, rim > 100);
    }

    @Test
    public void planWithWaterOffTheSeaSurfaceFailsClosed() {
        HydrologySettings settings = settings(new IrisHydrology());
        HydrologyTier stream = settings.tiers().get(0);
        assertFailsClosed(settings, List.of(coastal(4712L, stream, SEA_LEVEL + 1, ReachStyle.MOUTH)), List.of(), "reach 4712");
        assertFailsClosed(settings, List.of(coastal(4713L, stream, SEA_LEVEL - 1, ReachStyle.RUN)), List.of(), "reach 4713");
        Reach crossing = new Reach(4715L, stream, 0L, new float[]{64f, 80f, 96f}, new float[]{64f, 64f, 64f},
                new int[]{SEA_LEVEL + 6, SEA_LEVEL + 4, SEA_LEVEL + 2}, new float[]{2f, 2f, 2f}, new float[]{1f, 1f, 1f},
                new ReachStyle[]{ReachStyle.RUN, ReachStyle.MOUTH, ReachStyle.RUN}, 1000f);
        assertFailsClosed(settings, List.of(crossing), List.of(), "reach 4715");
        Reach linked = new Reach(4716L, stream, 4717L, new float[]{64f, 80f, 96f}, new float[]{64f, 64f, 64f},
                new int[]{SEA_LEVEL + 2, SEA_LEVEL, SEA_LEVEL}, new float[]{2f, 2f, 2f}, new float[]{1f, 1f, 1f},
                new ReachStyle[]{ReachStyle.RUN, ReachStyle.MOUTH, ReachStyle.MOUTH}, 1000f);
        assertFailsClosed(settings, List.of(linked), List.of(), "reach 4716");
        int width = 9;
        long[] bits = new long[(width * width + 63) >>> 6];
        for (int cell = 0; cell < width * width; cell++) {
            bits[cell >>> 6] |= 1L << cell;
        }
        Pond sunken = new Pond(4714L, PondKind.NATURAL, SEA_LEVEL - 1, SEA_LEVEL - 4, 132, 128, SEA_LEVEL,
                new PondMask(124, 124, 1, width, width, bits), 0L, 0, "water", 128, 128);
        assertFailsClosed(settings, List.of(), List.of(sunken), "pond 4714");
    }

    private static Reach coastal(long id, HydrologyTier tier, int mouthGrade, ReachStyle mouthStyle) {
        return new Reach(id, tier, 0L, new float[]{64f, 80f, 96f}, new float[]{64f, 64f, 64f},
                new int[]{mouthGrade + 2, mouthGrade + 2, mouthGrade}, new float[]{2f, 2f, 2f}, new float[]{1f, 1f, 1f},
                new ReachStyle[]{ReachStyle.RUN, ReachStyle.RUN, mouthStyle}, 1000f);
    }

    private static void assertFailsClosed(HydrologySettings settings, List<Reach> reaches, List<Pond> water, String feature) {
        WindowPlanner planner = plannerReturning(settings, reaches, water);
        IllegalStateException failure = assertThrows(feature + " off the sea surface", IllegalStateException.class,
                () -> planner.compute(ORIGIN, noRegions(ORIGIN)));
        assertTrue(failure.getMessage(), failure.getMessage().contains(feature) && failure.getMessage().contains("Window " + ORIGIN));
    }

    private static WindowPlanner plannerReturning(HydrologySettings settings, List<Reach> reaches, List<Pond> water) {
        PondPlanner ponds = spy(new PondPlanner(settings));
        doReturn(CupSet.EMPTY).when(ponds).subtractCups(any(), any(), any(), any());
        doReturn(water).when(ponds).ponds(any(), any(), any(), any(), any(), any());
        ReachShaper shaper = mock(ReachShaper.class);
        doReturn(new ShapedNetwork(reaches, water)).when(shaper).shape(any(), any(), any(), any(), any(), any(), any(), any(), anyLong());
        return new WindowPlanner(settings, new HeightLattice(SyntheticTerrain.flat(100D), WindowPlanner.FINE_CELL, false, 1 << 18), ponds, shaper);
    }

    private static SeaColumns assertSeaConnectedHeads(String name, PlannedScene scene) {
        int vertices = 0;
        for (Reach reach : scene.reaches()) {
            for (int point = 0; point < reach.grade().length; point++) {
                assertTrue(name + " " + reach + " point " + point + " grade " + reach.grade()[point], reach.grade()[point] >= SEA_LEVEL);
                if (reach.style()[point] == ReachStyle.MOUTH) {
                    vertices++;
                    assertEquals(name + " " + reach + " mouth point " + point, SEA_LEVEL, reach.grade()[point]);
                }
            }
        }
        for (Pond pond : scene.ponds()) {
            assertTrue(name + " " + pond, pond.level() >= SEA_LEVEL);
        }
        int mouths = 0;
        int inlets = 0;
        for (int z = scene.minZ() + WaterInvariants.EDGE_MARGIN; z <= scene.maxZ() - WaterInvariants.EDGE_MARGIN; z++) {
            for (int x = scene.minX() + WaterInvariants.EDGE_MARGIN; x <= scene.maxX() - WaterInvariants.EDGE_MARGIN; x++) {
                WaterRole role = scene.role(x, z);
                if (role == WaterRole.MOUTH || role == WaterRole.INLET) {
                    assertEquals(name + " " + role + " head at " + x + "," + z, SEA_LEVEL, scene.head(x, z));
                    mouths += role == WaterRole.MOUTH ? 1 : 0;
                    inlets += role == WaterRole.INLET ? 1 : 0;
                }
            }
        }
        assertEquals(name + " water below the sea surface", List.of(), WaterInvariants.subSeaAir(scene, SEA_LEVEL));
        return new SeaColumns(vertices, mouths, inlets);
    }

    private record SeaColumns(int vertices, int mouths, int inlets) {
    }
}
