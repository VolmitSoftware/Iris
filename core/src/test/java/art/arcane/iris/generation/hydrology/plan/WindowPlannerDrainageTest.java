package art.arcane.iris.generation.hydrology.plan;

import art.arcane.iris.generation.hydrology.config.IrisHydrology;
import art.arcane.iris.generation.hydrology.grid.D8Router;
import art.arcane.iris.generation.hydrology.grid.DemGrid;
import art.arcane.iris.generation.hydrology.grid.HeightLattice;
import art.arcane.iris.generation.hydrology.water.HydrologyTier;
import art.arcane.iris.generation.hydrology.water.Pond;
import art.arcane.iris.generation.hydrology.water.PondKind;
import art.arcane.iris.generation.hydrology.water.PondPlanner;
import art.arcane.iris.generation.hydrology.water.Reach;
import art.arcane.iris.generation.hydrology.water.ReachShaper;
import art.arcane.iris.generation.hydrology.water.ReachStyle;
import art.arcane.iris.generation.hydrology.water.ShapedNetwork;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static art.arcane.iris.generation.hydrology.plan.WindowPlannerFixtures.LAND;
import static art.arcane.iris.generation.hydrology.plan.WindowPlannerFixtures.ORIGIN;
import static art.arcane.iris.generation.hydrology.plan.WindowPlannerFixtures.SEA_LEVEL;
import static art.arcane.iris.generation.hydrology.plan.WindowPlannerFixtures.SEED;
import static art.arcane.iris.generation.hydrology.plan.WindowPlannerFixtures.byId;
import static art.arcane.iris.generation.hydrology.plan.WindowPlannerFixtures.end;
import static art.arcane.iris.generation.hydrology.plan.WindowPlannerFixtures.inPond;
import static art.arcane.iris.generation.hydrology.plan.WindowPlannerFixtures.inSquare;
import static art.arcane.iris.generation.hydrology.plan.WindowPlannerFixtures.maxX;
import static art.arcane.iris.generation.hydrology.plan.WindowPlannerFixtures.minX;
import static art.arcane.iris.generation.hydrology.plan.WindowPlannerFixtures.near;
import static art.arcane.iris.generation.hydrology.plan.WindowPlannerFixtures.noRegions;
import static art.arcane.iris.generation.hydrology.plan.WindowPlannerFixtures.planner;
import static art.arcane.iris.generation.hydrology.plan.WindowPlannerFixtures.regionPlans;
import static art.arcane.iris.generation.hydrology.plan.WindowPlannerFixtures.settings;
import static art.arcane.iris.generation.hydrology.plan.WindowPlannerFixtures.tier;
import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;

public class WindowPlannerDrainageTest {
    @Test
    public void zeroDensityRemovesLocalChannelsAndPonds() {
        HydrologySettings settings = settings(new IrisHydrology().setDensity(0D));
        WindowPlan plan = planner(settings, SyntheticTerrain.trunkValley()).plan(LAND, noRegions(LAND));
        assertTrue(plan.reaches().isEmpty());
        assertTrue(plan.ponds().isEmpty());
    }

    @Test
    public void burnedTrunkCapturesLocalDrainage() {
        HydrologySettings settings = settings(new IrisHydrology());
        SyntheticTerrain terrain = SyntheticTerrain.trunkValley();
        WindowKey key = new WindowKey(6, 4);
        List<RegionPlan> regions = regionPlans(settings, terrain, key, new HashMap<>());
        List<Reach> trunks = new ArrayList<>();
        for (RegionPlan region : regions) {
            trunks.addAll(region.majorReaches());
        }
        Set<Float> trunkCatchments = new HashSet<>();
        for (Reach trunk : trunks) {
            trunkCatchments.add(trunk.catchment());
        }
        WindowPlanner planner = planner(settings, terrain);
        WindowComputation burned = planner.compute(key, regions);
        HydrologyTier major = settings.majorTier();
        List<Reach> majors = tier(burned.allReaches(), major);
        for (Reach reach : majors) {
            assertTrue(reach + " carries an L0 catchment", trunkCatchments.contains(reach.catchment()));
        }
        assertTrue("L0 trunk points in the window", trunkPointsFollowed(key, trunks, majors) >= 4);
        WindowComputation dry = planner(settings, terrain.withRainfall((x, z) -> 0D)).compute(key, regions);
        assertEquals("a rainless window keeps only the trunk", dry.allReaches(), tier(dry.allReaches(), major));
        assertTrue("rainless trunk points in the window", trunkPointsFollowed(key, trunks, dry.allReaches()) >= 4);
        Map<Long, Reach> byId = byId(burned.allReaches());
        int tributaries = 0;
        for (Reach reach : burned.allReaches()) {
            Reach downstream = byId.get(reach.downstreamId());
            if (!reach.tier().equals(major) && downstream != null && downstream.tier().equals(major)) {
                tributaries++;
            }
        }
        assertTrue("tributaries joining the trunk " + tributaries, tributaries >= 3);
        float entry = (key.wx() + 2) * WindowKey.SIZE - 96f;
        assertTrue("burned trunk is major at the upstream edge", maxX(majors) >= entry);
        assertTrue("local drainage alone is not major at the upstream edge", maxX(tier(planner.compute(key, noRegions(key)).allReaches(), major)) < entry);
    }

    @Test
    public void trunkFollowsValleyFloor() {
        HydrologySettings settings = settings(new IrisHydrology());
        SyntheticTerrain terrain = SyntheticTerrain.trunkValley();
        WindowKey key = new WindowKey(6, 4);
        WindowComputation computation = planner(settings, terrain).compute(key, regionPlans(settings, terrain, key, new HashMap<>()));
        double floor = 3292.5D;
        int checked = 0;
        for (Reach reach : tier(computation.allReaches(), settings.majorTier())) {
            for (int point = 0; point < reach.xs().length; point++) {
                float x = reach.xs()[point];
                float z = reach.zs()[point];
                if (z >= 1900f && z <= 2150f && x >= 3240f && x <= 3380f) {
                    assertEquals("tributary trunk at z=" + z, floor, x, 2 * WindowPlanner.CELL);
                    checked++;
                }
            }
        }
        assertTrue("tributary trunk points " + checked, checked >= 50);
    }

    @Test
    public void blockedStreamsInterruptTrunkAtBothLevels() {
        HydrologySettings settings = settings(new IrisHydrology());
        float bandWest = 3264f;
        float bandEast = 3392f;
        SyntheticTerrain terrain = SyntheticTerrain.trunkValley().withStreamsBlocked((x, z) -> x >= bandWest && x < bandEast);
        WindowKey key = new WindowKey(6, 4);
        List<RegionPlan> regions = regionPlans(settings, terrain, key, new HashMap<>());
        List<Reach> trunks = new ArrayList<>();
        for (RegionPlan region : regions) {
            trunks.addAll(region.majorReaches());
        }
        assertFalse(trunks.isEmpty());
        for (Reach trunk : trunks) {
            for (float x : trunk.xs()) {
                assertTrue(trunk + " stays out of the blocked band", x < bandWest || x >= bandEast);
            }
        }
        assertTrue("L0 trunk west of the band", minX(trunks) < bandWest);
        assertTrue("L0 trunk east of the band", maxX(trunks) >= bandEast);
        WindowComputation computation = planner(settings, terrain).compute(key, regions);
        float margin = TrunkRouter.CORRIDOR - WindowPlanner.CELL;
        for (Reach reach : computation.allReaches()) {
            for (float x : reach.xs()) {
                assertTrue(reach + " stays out of the blocked band", x < bandWest + margin || x > bandEast - margin);
            }
        }
        List<Reach> majors = tier(computation.allReaches(), settings.majorTier());
        assertTrue("L1 trunk west of the band", minX(majors) < bandWest);
        assertTrue("L1 trunk east of the band", maxX(majors) >= bandEast);
    }

    @Test
    public void channelsStartAtStreamThreshold() {
        for (double minCatchment : new double[]{1500D, 3000D}) {
            IrisHydrology config = new IrisHydrology();
            config.getTiers().get(0).setMinCatchment(minCatchment);
            config.getDrainage().setWetnessThinning(false);
            config.getPonds().getNatural().setEnabled(false);
            config.getPonds().getSeeded().setEnabled(false);
            HydrologySettings settings = settings(config);
            float rainfall = 0.5f;
            SyntheticTerrain terrain = SyntheticTerrain.southSlope(150D, 0.05D)
                    .withRainfall((x, z) -> x >= 256D && x < 256D + WindowPlanner.CELL ? rainfall : 0D);
            WindowComputation computation = planner(settings, terrain).compute(ORIGIN, noRegions(ORIGIN));
            List<Reach> heads = heads(computation.allReaches());
            assertEquals("heads " + heads, 1, heads.size());
            Reach head = heads.get(0);
            float perCell = rainfall * WindowPlanner.CELL * WindowPlanner.CELL;
            int headRow = (int) Math.ceil(minCatchment / perCell) - 1;
            assertTrue(perCell * (headRow + 1) >= minCatchment && perCell * headRow < minCatchment);
            assertEquals(256f, head.xs()[0], 0f);
            assertEquals("threshold " + minCatchment, -WindowKey.SIZE + headRow * WindowPlanner.CELL, head.zs()[0], 0f);
            for (Reach reach : computation.allReaches()) {
                assertTrue(reach + " starts below the head", reach.zs()[0] >= head.zs()[0]);
            }
        }
    }

    @Test
    public void gentleSlopeNeedsHeadRelief() {
        double[][] cases = {{0.02D, 1D, 1D}, {0.01D, 1D, 0D}, {0.01D, 0.5D, 1D}};
        for (double[] scenario : cases) {
            IrisHydrology config = new IrisHydrology();
            config.getDrainage().setWetnessThinning(false);
            config.getDrainage().setHeadRelief(scenario[1]);
            config.getPonds().getNatural().setEnabled(false);
            config.getPonds().getSeeded().setEnabled(false);
            SyntheticTerrain terrain = SyntheticTerrain.southSlope(150D, scenario[0])
                    .withRainfall((x, z) -> x >= 256D && x < 256D + WindowPlanner.CELL ? 1D : 0D);
            WindowComputation computation = planner(settings(config), terrain).compute(ORIGIN, noRegions(ORIGIN));
            assertEquals("gradient " + scenario[0] + " relief " + scenario[1], (int) scenario[2], heads(computation.allReaches()).size());
        }
    }

    @Test
    public void wetnessThinningDropsHeadsNotTrunkAccumulation() {
        SyntheticTerrain terrain = SyntheticTerrain.openFractal(SEED).withRainfall((x, z) -> 0.3D);
        IrisHydrology thinning = new IrisHydrology();
        thinning.getPonds().getSeeded().setAlongChannels(false);
        IrisHydrology full = new IrisHydrology();
        full.getPonds().getSeeded().setAlongChannels(false);
        full.getDrainage().setWetnessThinning(false);
        HydrologySettings thinned = settings(thinning);
        List<RegionPlan> regions = regionPlans(thinned, terrain, LAND, new HashMap<>());
        WindowComputation on = planner(thinned, terrain).compute(LAND, regions);
        WindowComputation off = planner(settings(full), terrain).compute(LAND, regions);
        int headsOn = heads(on.allReaches()).size();
        int headsOff = heads(off.allReaches()).size();
        assertTrue("heads with thinning " + headsOn + " without " + headsOff, headsOn > 0 && headsOn < headsOff);
        Map<String, Set<Float>> catchmentsByEnd = new HashMap<>();
        for (Reach reach : off.allReaches()) {
            catchmentsByEnd.computeIfAbsent(end(reach), ignored -> new HashSet<>()).add(reach.catchment());
        }
        int compared = 0;
        for (Reach reach : on.allReaches()) {
            int last = reach.xs().length - 1;
            if (onAreaBorder(LAND, reach.xs()[last], reach.zs()[last])) {
                continue;
            }
            Set<Float> unthinned = catchmentsByEnd.get(end(reach));
            assertNotNull(reach + " ends where an unthinned reach ends", unthinned);
            assertTrue(reach + " keeps its catchment " + unthinned, unthinned.contains(reach.catchment()));
            compared++;
        }
        assertTrue("compared reaches " + compared, compared > 0);
    }

    @Test
    public void allOceanWindowPlansEmpty() {
        HydrologySettings settings = settings(new IrisHydrology());
        SyntheticTerrain terrain = SyntheticTerrain.flat(SEA_LEVEL - 20D);
        List<RegionPlan> regions = regionPlans(settings, terrain, ORIGIN, new HashMap<>());
        for (RegionPlan region : regions) {
            assertTrue(region.majorReaches().isEmpty() && region.lakes().isEmpty());
        }
        WindowComputation computation = planner(settings, terrain).compute(ORIGIN, regions);
        assertTrue(computation.owned().reaches().isEmpty());
        assertTrue(computation.owned().ponds().isEmpty());
        assertTrue(computation.allReaches().isEmpty());
        assertTrue(computation.allPonds().isEmpty());
    }

    @Test
    public void flatPlateauSproutsNoParallelChannels() {
        HydrologySettings settings = settings(new IrisHydrology());
        SyntheticTerrain terrain = SyntheticTerrain.flat(100D);
        assertTrue(planner(settings, terrain).compute(ORIGIN, noRegions(ORIGIN)).allReaches().isEmpty());
        WindowComputation computation = planner(settings, terrain).compute(ORIGIN, regionPlans(settings, terrain, ORIGIN, new HashMap<>()));
        assertEquals("only burned trunks remain", computation.allReaches(), tier(computation.allReaches(), settings.majorTier()));
    }

    @Test
    public void flatPlateauDrainsWithoutStrandedCells() {
        IrisHydrology config = new IrisHydrology();
        config.getDrainage().setHeadRelief(0D);
        HydrologySettings settings = settings(config);
        SyntheticTerrain terrain = SyntheticTerrain.flat(100D);
        WindowComputation computation = planner(settings, terrain).compute(ORIGIN, regionPlans(settings, terrain, ORIGIN, new HashMap<>()));
        Map<Long, Reach> byId = byId(computation.allReaches());
        for (Reach reach : computation.allReaches()) {
            int last = reach.xs().length - 1;
            float x = reach.xs()[last];
            float z = reach.zs()[last];
            boolean linked = byId.containsKey(reach.downstreamId());
            boolean border = onAreaBorder(ORIGIN, x, z);
            boolean pooled = inPond(computation.allPonds(), x, z);
            assertTrue(reach + " drains to an outlet", linked || border || pooled || reach.style()[last] == ReachStyle.MOUTH);
        }
        for (Pond pond : computation.allPonds()) {
            assertTrue(pond + " is a cup on level ground", pond.kind() == PondKind.SEEDED || pond.kind() == PondKind.CHAINED);
        }
    }

    @Test
    public void routesOverTiedGroundFollowTheWorldSeed() {
        int[] first = tiedRoutes(11L);
        assertArrayEquals("the same seed takes the same routes", first, tiedRoutes(11L));
        assertFalse("another seed takes other routes", Arrays.equals(first, tiedRoutes(12L)));
    }

    private static int[] tiedRoutes(long seed) {
        IrisHydrology config = new IrisHydrology();
        config.getPonds().getNatural().setEnabled(false);
        config.getPonds().getSeeded().setEnabled(false);
        HydrologySettings settings = HydrologySettings.compile(config, seed, SEA_LEVEL, SyntheticTerrain.MIN_Y, SyntheticTerrain.MAX_Y);
        ReachShaper shaper = mock(ReachShaper.class);
        int[][] routes = new int[1][];
        doAnswer(call -> {
            DemGrid surface = call.getArgument(1);
            routes[0] = call.getArgument(2);
            assertArrayEquals("seed " + seed, D8Router.receivers(surface, surface.values(), seed), routes[0]);
            return new ShapedNetwork(List.of(), List.of());
        }).when(shaper).shape(any(), any(), any(), any(), any(), any(), any(), any(), anyLong());
        new WindowPlanner(settings, new HeightLattice(SyntheticTerrain.pyramid(512D, 512D), WindowPlanner.FINE_CELL, false, 1 << 21), new PondPlanner(settings), shaper)
                .plan(ORIGIN, noRegions(ORIGIN));
        return routes[0];
    }

    private static List<Reach> heads(List<Reach> reaches) {
        Set<Long> fed = new HashSet<>();
        for (Reach reach : reaches) {
            fed.add(reach.downstreamId());
        }
        List<Reach> heads = new ArrayList<>();
        for (Reach reach : reaches) {
            if (!fed.contains(reach.id()) && reach.style()[0] != ReachStyle.POND_OUTLET) {
                heads.add(reach);
            }
        }
        return heads;
    }

    private static int trunkPointsFollowed(WindowKey key, List<Reach> trunks, List<Reach> reaches) {
        int followed = 0;
        for (Reach trunk : trunks) {
            for (int point = 0; point < trunk.xs().length; point++) {
                if (inSquare(key, trunk.xs()[point], trunk.zs()[point])) {
                    assertTrue("trunk point " + trunk.xs()[point] + "," + trunk.zs()[point],
                            near(reaches, trunk.xs()[point], trunk.zs()[point], TrunkRouter.CORRIDOR + WindowPlanner.CELL));
                    followed++;
                }
            }
        }
        return followed;
    }

    private static boolean onAreaBorder(WindowKey key, float x, float z) {
        float minX = (key.wx() - 1) * WindowKey.SIZE + WindowPlanner.CELL;
        float minZ = (key.wz() - 1) * WindowKey.SIZE + WindowPlanner.CELL;
        float maxX = (key.wx() + 2) * WindowKey.SIZE - 2 * WindowPlanner.CELL;
        float maxZ = (key.wz() + 2) * WindowKey.SIZE - 2 * WindowPlanner.CELL;
        return x <= minX || z <= minZ || x >= maxX || z >= maxZ;
    }
}
