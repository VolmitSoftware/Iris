package art.arcane.iris.generation.hydrology.plan;

import art.arcane.iris.generation.hydrology.config.IrisHydrology;
import art.arcane.iris.generation.hydrology.water.Pond;
import art.arcane.iris.generation.hydrology.water.Reach;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static art.arcane.iris.generation.hydrology.plan.WindowPlannerFixtures.LAND;
import static art.arcane.iris.generation.hydrology.plan.WindowPlannerFixtures.SEA_LEVEL;
import static art.arcane.iris.generation.hydrology.plan.WindowPlannerFixtures.SEED;
import static art.arcane.iris.generation.hydrology.plan.WindowPlannerFixtures.assertNoSeaLevelCanyon;
import static art.arcane.iris.generation.hydrology.plan.WindowPlannerFixtures.byId;
import static art.arcane.iris.generation.hydrology.plan.WindowPlannerFixtures.inSquare;
import static art.arcane.iris.generation.hydrology.plan.WindowPlannerFixtures.near;
import static art.arcane.iris.generation.hydrology.plan.WindowPlannerFixtures.planner;
import static art.arcane.iris.generation.hydrology.plan.WindowPlannerFixtures.regionPlans;
import static art.arcane.iris.generation.hydrology.plan.WindowPlannerFixtures.settings;
import static art.arcane.iris.generation.hydrology.plan.WindowPlannerFixtures.tier;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class WindowPlannerSeamTest {
    private static final int SEAM_DISTANCE = 256;

    private static final double VALLEY_HALF_WIDTH = 200D;

    private static final double VALLEY_SEA_INSET = 320D;

    private static final double LINE_STREAM_CATCHMENT = 10000D;

    private static final double LINE_HOLLOW_RADIUS = 240D;

    private static final double LINE_HOLLOW_DEPTH = 90D;

    @Test
    public void seamAgreementOnFractalTerrain() {
        HydrologySettings settings = settings(new IrisHydrology());
        int wx0 = LAND.wx();
        int wz0 = LAND.wz();
        double boxSize = 2 * WindowKey.SIZE;
        Map<RegionKey, RegionPlan> regionCache = new HashMap<>();
        Map<WindowKey, WindowComputation> computations = new HashMap<>();
        for (int wz = wz0; wz <= wz0 + 1; wz++) {
            for (int wx = wx0; wx <= wx0 + 1; wx++) {
                WindowKey key = new WindowKey(wx, wz);
                SyntheticTerrain terrain = SyntheticTerrain.boxedFractal(SEED, wx0 * WindowKey.SIZE - 2D, wz0 * WindowKey.SIZE - 2D, boxSize);
                computations.put(key, planner(settings, terrain).compute(key, regionPlans(settings, terrain, key, regionCache)));
            }
        }
        int reaches = 0;
        int ponds = 0;
        int trunks = 0;
        WindowKey[][] pairs = {
                {new WindowKey(wx0, wz0), new WindowKey(wx0 + 1, wz0)},
                {new WindowKey(wx0, wz0 + 1), new WindowKey(wx0 + 1, wz0 + 1)},
                {new WindowKey(wx0, wz0), new WindowKey(wx0, wz0 + 1)},
                {new WindowKey(wx0 + 1, wz0), new WindowKey(wx0 + 1, wz0 + 1)}
        };
        for (WindowKey[] pair : pairs) {
            for (int side = 0; side < 2; side++) {
                WindowKey owner = pair[side];
                WindowKey other = pair[1 - side];
                Set<Reach> ownedReaches = nearSeamReaches(owner, other, computations.get(owner).owned().reaches());
                Set<Pond> ownedPonds = nearSeamPonds(owner, other, computations.get(owner).owned().ponds());
                assertEquals(owner + " reaches seen from " + other, ownedReaches, nearSeamReaches(owner, other, computations.get(other).allReaches()));
                assertEquals(owner + " ponds seen from " + other, ownedPonds, nearSeamPonds(owner, other, computations.get(other).allPonds()));
                reaches += ownedReaches.size();
                ponds += ownedPonds.size();
                trunks += tier(new ArrayList<>(ownedReaches), settings.majorTier()).size();
            }
        }
        assertTrue("near-seam reaches " + reaches, reaches >= 8);
        assertTrue("near-seam trunk reaches " + trunks, trunks >= 1);
        assertTrue("near-seam ponds " + ponds, ponds >= 1);
    }

    @Test
    public void planIsDeterministic() throws Exception {
        HydrologySettings settings = settings(new IrisHydrology());
        List<RegionPlan> regions = regionPlans(settings, SyntheticTerrain.openFractal(SEED), LAND, new HashMap<>());
        WindowPlanner planner = planner(settings, SyntheticTerrain.openFractal(SEED));
        WindowPlan first = planner.plan(LAND, regions);
        assertFalse(first.reaches().isEmpty());
        assertFalse(first.ponds().isEmpty());
        WindowKey east = new WindowKey(LAND.wx() + 1, LAND.wz());
        planner.compute(east, regionPlans(settings, SyntheticTerrain.openFractal(SEED), east, new HashMap<>()));
        assertEquals(first, planner.plan(LAND, regions));
        assertEquals(first, planner.plan(LAND, reversed(regions)));
        WindowPlanner fresh = planner(settings, SyntheticTerrain.openFractal(SEED));
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            Future<WindowPlan> left = pool.submit(() -> fresh.plan(LAND, regions));
            Future<WindowPlan> right = pool.submit(() -> fresh.plan(LAND, regions));
            assertEquals(first, left.get());
            assertEquals(first, right.get());
        } finally {
            pool.shutdownNow();
        }
    }

    private static float[] lastPoint(Reach reach) {
        int last = reach.xs().length - 1;
        return new float[]{reach.xs()[last], reach.zs()[last]};
    }

    @Test
    public void hollowOnAWindowLineIsPlannedAlikeByBothNeighbours() {
        IrisHydrology config = new IrisHydrology();
        config.getLakes().setEnabled(false);
        config.getPonds().getSeeded().setAlongChannels(false);
        config.getTiers().get(0).setMinCatchment(LINE_STREAM_CATCHMENT);
        config.getUnderground().getSeaInlets().setEnabled(false);
        HydrologySettings settings = settings(config);
        int line = LAND.wx() * WindowKey.SIZE;
        double axis = LAND.wz() * WindowKey.SIZE + SEAM_DISTANCE;
        SyntheticTerrain terrain = SyntheticTerrain.walledValley(axis, VALLEY_HALF_WIDTH, line + 2 * WindowKey.SIZE - VALLEY_SEA_INSET)
                .withPit(line, axis, LINE_HOLLOW_RADIUS, LINE_HOLLOW_DEPTH)
                .withLand((x, z) -> Math.hypot(x - line, z - axis) < LINE_HOLLOW_RADIUS + 2D * WindowPlanner.CELL);
        assertTrue("the hollow floor lies far below the sea", terrain.natural(line, axis) < SEA_LEVEL - 20D);
        WindowKey west = LAND;
        WindowKey east = new WindowKey(LAND.wx() + 1, LAND.wz());
        assertEquals("the east window's planning area starts on the hollow's centre line", line, (east.wx() - 1) * WindowKey.SIZE);
        Map<RegionKey, RegionPlan> cache = new HashMap<>();
        WindowComputation westView = planner(settings, terrain).compute(west, regionPlans(settings, terrain, west, cache));
        WindowComputation eastView = planner(settings, terrain).compute(east, regionPlans(settings, terrain, east, cache));
        Set<Reach> westOwned = nearSeamReaches(west, east, westView.owned().reaches());
        Set<Reach> eastOwned = nearSeamReaches(east, west, eastView.owned().reaches());
        assertEquals(west + " reaches seen from " + east, westOwned, nearSeamReaches(west, east, eastView.allReaches()));
        assertEquals(east + " reaches seen from " + west, eastOwned, nearSeamReaches(east, west, westView.allReaches()));
        List<Reach> owned = new ArrayList<>(westView.owned().reaches());
        owned.addAll(eastView.owned().reaches());
        List<Pond> water = new ArrayList<>(westView.allPonds());
        water.addAll(eastView.allPonds());
        for (RegionPlan region : cache.values()) {
            water.addAll(region.lakes());
        }
        assertNoSeaLevelCanyon(owned, water, terrain);
        Map<Long, Reach> byId = byId(owned);
        int links = 0;
        for (Reach feeder : owned) {
            Reach downstream = byId.get(feeder.downstreamId());
            if (downstream == null || inSquare(west, lastPoint(feeder)) == inSquare(west, lastPoint(downstream))) {
                continue;
            }
            links++;
            int last = feeder.xs().length - 1;
            int drop = feeder.grade()[last] - downstream.grade()[0];
            assertTrue(feeder + " meets " + downstream + " across the window line with a drop of " + drop,
                    drop >= 0 && drop < downstream.tier().waterfallMinDrop());
        }
        assertTrue("reaches near the window line " + westOwned.size() + " + " + eastOwned.size(), westOwned.size() + eastOwned.size() >= 3);
        assertTrue("reach links between the two windows' plans " + links, links >= 1);
        assertTrue("a major river crosses the window line", tier(new ArrayList<>(eastOwned), settings.majorTier()).size()
                + tier(new ArrayList<>(westOwned), settings.majorTier()).size() >= 1);
    }

    private static List<RegionPlan> reversed(List<RegionPlan> plans) {
        List<RegionPlan> reversed = new ArrayList<>(plans);
        Collections.reverse(reversed);
        return reversed;
    }

    private static Set<Reach> nearSeamReaches(WindowKey owner, WindowKey other, List<Reach> reaches) {
        Set<Reach> near = new HashSet<>();
        for (Reach reach : reaches) {
            int last = reach.xs().length - 1;
            if (nearSeam(owner, other, reach.xs()[last], reach.zs()[last])) {
                near.add(reach);
            }
        }
        return near;
    }

    private static Set<Pond> nearSeamPonds(WindowKey owner, WindowKey other, List<Pond> ponds) {
        Set<Pond> near = new HashSet<>();
        for (Pond pond : ponds) {
            if (nearSeam(owner, other, pond.floorX(), pond.floorZ())) {
                near.add(pond);
            }
        }
        return near;
    }

    private static boolean nearSeam(WindowKey owner, WindowKey other, float x, float z) {
        if (!inSquare(owner, x, z)) {
            return false;
        }
        if (owner.wx() != other.wx()) {
            float seam = Math.max(owner.wx(), other.wx()) * WindowKey.SIZE;
            return Math.abs(x - seam) <= SEAM_DISTANCE;
        }
        float seam = Math.max(owner.wz(), other.wz()) * WindowKey.SIZE;
        return Math.abs(z - seam) <= SEAM_DISTANCE;
    }
}
