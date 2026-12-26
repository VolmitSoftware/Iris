package art.arcane.iris.generation.hydrology.plan;

import art.arcane.iris.generation.hydrology.config.IrisHydrology;
import art.arcane.iris.generation.hydrology.engine.HydrologyPlanners;
import art.arcane.iris.generation.hydrology.engine.LandTerrainSource;
import art.arcane.iris.generation.hydrology.grid.ClosedGround;
import art.arcane.iris.generation.hydrology.water.Pond;
import art.arcane.iris.generation.hydrology.water.Reach;
import art.arcane.iris.generation.land.LandPlan;
import art.arcane.iris.testsupport.BoxLand;
import org.junit.BeforeClass;
import org.junit.Test;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/** Rivers, ponds and lakes of Iris around land of another dimension. */
public class LandWaterTest {
    private static final long SEED = 1337L;
    private static final int WINDOWS = 3;
    private static final int BORDER = 48;
    private static final BoxLand LAND = new BoxLand(BORDER, new BoxLand.Box(640, 560, 960, 900));
    private static PlannedScene alone;
    private static PlannedScene beside;

    @BeforeClass
    public static void plan() {
        SyntheticTerrain terrain = SyntheticTerrain.openFractal(6L);
        alone = PlannedScene.plan(terrain, settings(), WINDOWS, WINDOWS);
        beside = PlannedScene.plan(terrain, new LandTerrainSource(terrain, LAND, settings()), settings(), WINDOWS, WINDOWS);
    }

    @Test
    public void noWaterLiesInTheLandOrWhereTheGroundBendsTowardsIt() {
        assertTrue("the land lies where rivers would run", waterNearLand(alone).size() > 500);
        assertEquals(List.of(), waterNearLand(beside));
    }

    @Test
    public void riversGoAroundTheLandAndStillEndInStandingWater() {
        List<Reach> ends = RiversMeetStandingWaterTest.ends(beside);
        List<String> stranded = new ArrayList<>();
        for (Reach reach : ends) {
            if (!RiversMeetStandingWaterTest.standing(beside, RiversMeetStandingWaterTest.endX(reach), RiversMeetStandingWaterTest.endZ(reach))) {
                stranded.add(reach.toString());
            }
        }
        assertEquals(List.of(), stranded);
        assertTrue("river ends " + ends.size(), ends.size() >= 15);
        assertTrue("rivers " + beside.reaches().size() + " of " + alone.reaches().size(), beside.reaches().size() > alone.reaches().size() / 2);
    }

    @Test
    public void riversTurnAwayBeforeTheyReachTheClosedGround() {
        SyntheticTerrain terrain = SyntheticTerrain.openFractal(6L);
        ClosedGround closed = new LandTerrainSource(terrain, LAND, settings()).closed();
        int near = 0;
        int alongTheEdge = 0;
        for (Reach reach : beside.reaches()) {
            for (int point = 0; point < reach.xs().length; point++) {
                near += touches(closed, reach, point, 128) ? 1 : 0;
                alongTheEdge += touches(closed, reach, point, 16) ? 1 : 0;
            }
        }
        assertTrue(alongTheEdge + " of " + near + " river points run along the edge", near > 500 && alongTheEdge * 10 < near);
    }

    private static boolean touches(ClosedGround closed, Reach reach, int point, int blocks) {
        int x = Math.round(reach.xs()[point]);
        int z = Math.round(reach.zs()[point]);
        return closed.touches(x - blocks, z - blocks, x + blocks, z + blocks);
    }

    @Test
    public void pondsAndLakesAreHeldByGroundOutsideTheLand() {
        SyntheticTerrain terrain = SyntheticTerrain.openFractal(6L);
        LandTerrainSource source = new LandTerrainSource(terrain, LAND, settings());
        for (Pond pond : beside.ponds()) {
            for (int z = -1; z <= pond.mask().depth(); z++) {
                for (int x = -1; x <= pond.mask().width(); x++) {
                    int blockX = pond.mask().originX() + x * pond.mask().step();
                    int blockZ = pond.mask().originZ() + z * pond.mask().step();
                    assertTrue(pond.toString(), !pond.mask().contains(blockX, blockZ) || !source.closed().contains(blockX, blockZ));
                }
            }
        }
    }

    @Test
    public void thePlanIsTheSameWhicheverWindowIsPlannedFirst() {
        List<WindowKey> keys = List.of(new WindowKey(0, 0), new WindowKey(1, 0), new WindowKey(1, 1), new WindowKey(1, 2));
        Map<WindowKey, byte[]> forward = plans(keys);
        Map<WindowKey, byte[]> backward = plans(keys.reversed());
        for (WindowKey key : keys) {
            assertArrayEquals(key.toString(), forward.get(key), backward.get(key));
        }
    }

    @Test
    public void groundThatTheLandShutsInGetsNoRiver() {
        BoxLand ring = new BoxLand(16, new BoxLand.Box(300, 300, 1200, 320), new BoxLand.Box(300, 1180, 1200, 1200),
                new BoxLand.Box(300, 300, 320, 1200), new BoxLand.Box(1180, 300, 1200, 1200));
        SyntheticTerrain terrain = SyntheticTerrain.flat(100D).rising(-4096D, 0.03D);
        assertTrue(waterInside(terrain, null) > 0);
        assertEquals(0L, waterInside(terrain, ring));
    }

    private static long waterInside(SyntheticTerrain terrain, BoxLand ring) {
        PlannedScene scene = PlannedScene.plan(terrain, ring == null ? terrain : new LandTerrainSource(terrain, ring, settings()), settings(), 2, 2);
        long points = 0L;
        for (Reach reach : scene.reaches()) {
            for (int point = 0; point < reach.xs().length; point++) {
                float x = reach.xs()[point];
                float z = reach.zs()[point];
                points += x > 300 && x < 1200 && z > 300 && z < 1200 ? 1 : 0;
            }
        }
        return points;
    }

    private static Map<WindowKey, byte[]> plans(List<WindowKey> keys) {
        SyntheticTerrain terrain = SyntheticTerrain.openFractal(6L);
        HydrologySettings settings = settings();
        HydrologyPlanners planners = HydrologyPlanners.create(settings, new LandTerrainSource(terrain, LAND, settings));
        Map<RegionKey, RegionPlan> regions = new HashMap<>();
        Map<WindowKey, byte[]> plans = new HashMap<>();
        for (WindowKey key : keys) {
            List<RegionPlan> around = WindowPlanner.lakeRegions(key).stream().map(region -> regions.computeIfAbsent(region, planners.regions()::plan)).toList();
            plans.put(key, HydrologyPlanCodec.encode(settings, planners.windows().plan(key, around)));
        }
        return plans;
    }

    private static List<String> waterNearLand(PlannedScene scene) {
        List<String> water = new ArrayList<>();
        for (int z = 0; z <= scene.maxZ(); z++) {
            for (int x = 0; x <= scene.maxX(); x++) {
                boolean near = LAND.owner(x, z) != LandPlan.IRIS || LAND.distance(x, z) <= BORDER;
                if (near && scene.head(x, z) != Integer.MIN_VALUE) {
                    water.add(x + "," + z);
                }
            }
        }
        return water;
    }

    private static HydrologySettings settings() {
        IrisHydrology config = PlannedScene.packConfig();
        config.getUnderground().getSinkingRivers().setEnabled(false);
        return HydrologySettings.compile(config, SEED, SyntheticTerrain.SEA_LEVEL, SyntheticTerrain.MIN_Y, SyntheticTerrain.MAX_Y);
    }
}
