package art.arcane.iris.generation.hydrology.plan;

import art.arcane.iris.generation.hydrology.config.IrisHydrology;
import art.arcane.iris.generation.hydrology.grid.HeightLattice;
import art.arcane.iris.generation.hydrology.water.HydrologyTier;
import art.arcane.iris.generation.hydrology.water.Pond;
import art.arcane.iris.generation.hydrology.water.PondPlanner;
import art.arcane.iris.generation.hydrology.water.Reach;
import art.arcane.iris.generation.hydrology.water.ReachShaper;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertTrue;

final class WindowPlannerFixtures {
    static final long SEED = 1337L;
    static final int SEA_LEVEL = SyntheticTerrain.SEA_LEVEL;
    static final WindowKey ORIGIN = new WindowKey(0, 0);
    static final WindowKey LAND = new WindowKey(4, 4);
    static final int RIM_CUT = 24;

    private WindowPlannerFixtures() {
    }

    static boolean inSquare(WindowKey key, float[] point) {
        return inSquare(key, point[0], point[1]);
    }

    static void assertNoSeaLevelCanyon(PlannedScene scene, SyntheticTerrain terrain) {
        assertNoSeaLevelCanyon(scene.reaches(), scene.ponds(), terrain);
    }

    static void assertNoSeaLevelCanyon(List<Reach> reaches, List<Pond> ponds, SyntheticTerrain terrain) {
        for (Reach reach : reaches) {
            for (int point = 0; point < reach.grade().length; point++) {
                double ground = terrain.natural(reach.xs()[point], reach.zs()[point]);
                if (pondAt(ponds, reach.xs()[point], reach.zs()[point]) == null) {
                    assertTrue(reach + " point " + point + " is held at the sea under ground at " + ground,
                            reach.grade()[point] > SEA_LEVEL + 2 || ground < SEA_LEVEL + RIM_CUT);
                }
            }
        }
    }

    static Pond pondAt(List<Pond> ponds, double x, double z) {
        for (Pond pond : ponds) {
            if (pond.mask().contains((int) Math.floor(x), (int) Math.floor(z))) {
                return pond;
            }
        }
        return null;
    }

    static HydrologySettings settings(IrisHydrology config) {
        return HydrologySettings.compile(config, SEED, SEA_LEVEL, SyntheticTerrain.MIN_Y, SyntheticTerrain.MAX_Y);
    }

    static WindowPlanner planner(HydrologySettings settings, SyntheticTerrain terrain) {
        return new WindowPlanner(settings,
                new HeightLattice(terrain, WindowPlanner.FINE_CELL, false, 1 << 21), new PondPlanner(settings), new ReachShaper(settings));
    }

    static RegionPlanner regionPlanner(HydrologySettings settings, SyntheticTerrain terrain) {
        return new RegionPlanner(settings, new HeightLattice(terrain, RegionPlanner.CELL, true, 1 << 18),
                new HeightLattice(terrain, RegionPlanner.FINE_CELL, false, 1 << 20), new PondPlanner(settings), new ReachShaper(settings));
    }

    static List<RegionPlan> regionPlans(HydrologySettings settings, SyntheticTerrain terrain, WindowKey key, Map<RegionKey, RegionPlan> cache) {
        RegionPlanner planner = regionPlanner(settings, terrain);
        List<RegionPlan> plans = new ArrayList<>();
        for (RegionKey region : WindowPlanner.lakeRegions(key)) {
            plans.add(cache.computeIfAbsent(region, planner::plan));
        }
        return plans;
    }

    static List<RegionPlan> noRegions(WindowKey key) {
        List<RegionPlan> plans = new ArrayList<>();
        for (RegionKey region : WindowPlanner.lakeRegions(key)) {
            plans.add(new RegionPlan(region, List.of(), List.of()));
        }
        return plans;
    }

    static String end(Reach reach) {
        int last = reach.xs().length - 1;
        return reach.xs()[last] + "," + reach.zs()[last];
    }

    static Map<Long, Reach> byId(List<Reach> reaches) {
        Map<Long, Reach> byId = new HashMap<>();
        for (Reach reach : reaches) {
            byId.put(reach.id(), reach);
        }
        return byId;
    }

    static List<Reach> tier(List<Reach> reaches, HydrologyTier tier) {
        List<Reach> matching = new ArrayList<>();
        for (Reach reach : reaches) {
            if (reach.tier().equals(tier)) {
                matching.add(reach);
            }
        }
        return matching;
    }

    static boolean inSquare(WindowKey key, float x, float z) {
        return key.equals(WindowKey.containing((int) Math.floor(x), (int) Math.floor(z)));
    }

    static boolean near(List<Reach> reaches, float x, float z, double distance) {
        for (Reach reach : reaches) {
            for (int point = 0; point < reach.xs().length; point++) {
                if (Math.hypot(reach.xs()[point] - x, reach.zs()[point] - z) <= distance) {
                    return true;
                }
            }
        }
        return false;
    }

    static float minX(List<Reach> reaches) {
        float min = Float.POSITIVE_INFINITY;
        for (Reach reach : reaches) {
            for (float x : reach.xs()) {
                min = Math.min(min, x);
            }
        }
        return min;
    }

    static float maxX(List<Reach> reaches) {
        float max = Float.NEGATIVE_INFINITY;
        for (Reach reach : reaches) {
            for (float x : reach.xs()) {
                max = Math.max(max, x);
            }
        }
        return max;
    }

    static boolean inPond(List<Pond> ponds, float x, float z) {
        for (Pond pond : ponds) {
            if (pond.mask().contains((int) Math.floor(x), (int) Math.floor(z))) {
                return true;
            }
        }
        return false;
    }
}
