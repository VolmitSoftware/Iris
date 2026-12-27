package art.arcane.iris.generation.hydrology.plan;

import art.arcane.iris.generation.hydrology.water.Reach;
import art.arcane.iris.generation.hydrology.water.ReachStyle;
import org.junit.Test;

import java.util.ArrayDeque;
import java.util.HashSet;
import java.util.Set;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class WindowSeamRiversTest {
    private static final long SEED = 1337L;
    private static final double COAST_X = 60D;
    private static final double RIDGE_X = 470D;
    private static final double LOWEST_X = 1200D;
    private static final double AXIS_Z = 256D;
    private static final double RAINFALL = 0.25D;
    private static final int WIDE_ENOUGH = 5;

    @Test
    public void riverRunsOnToTheSeaWhereTheNextWindowPlansNone() {
        PlannedScene scene = ridgeScene();
        Reach river = widestLeaving(scene, new WindowKey(1, 0));
        int last = river.xs().length - 1;
        assertTrue("a river leaves the window: " + river, river.halfWidth()[last] >= WIDE_ENOUGH);
        assertTrue("the next window plans no stretch for " + river, scene.reaches().stream().noneMatch(reach -> reach.id() == river.downstreamId()));
        assertTrue("the river ends dry at " + river.xs()[last] + "," + river.zs()[last], reachesTheSea(scene, river));
    }

    private static PlannedScene ridgeScene() {
        SyntheticTerrain terrain = SyntheticTerrain.valleyBehindARidge(COAST_X, RIDGE_X, LOWEST_X, AXIS_Z).withRainfall((x, z) -> RAINFALL);
        return PlannedScene.plan(terrain, PlannedScene.packSettings(SEED), 3, 1);
    }

    private static Reach widestLeaving(PlannedScene scene, WindowKey window) {
        Set<Long> owned = new HashSet<>();
        for (Reach reach : scene.reaches()) {
            owned.add(reach.id());
        }
        Reach widest = null;
        for (Reach reach : scene.reaches()) {
            int last = reach.xs().length - 1;
            if (reach.style()[0] != ReachStyle.TIDAL && reach.downstreamId() != 0L && !owned.contains(reach.downstreamId())
                    && window.equals(WindowKey.containing((int) Math.floor(reach.xs()[last]), (int) Math.floor(reach.zs()[last])))
                    && (widest == null || reach.halfWidth()[last] > widest.halfWidth()[widest.halfWidth().length - 1])) {
                widest = reach;
            }
        }
        assertFalse("no river of window " + window + " goes on without a next stretch", widest == null);
        return widest;
    }

    private static boolean reachesTheSea(PlannedScene scene, Reach river) {
        int last = river.xs().length - 1;
        Set<Long> seen = new HashSet<>();
        ArrayDeque<int[]> open = new ArrayDeque<>();
        open.add(new int[]{Math.round(river.xs()[last]), Math.round(river.zs()[last])});
        while (!open.isEmpty()) {
            int[] column = open.poll();
            int x = column[0];
            int z = column[1];
            if (x < scene.minX() || z < scene.minZ() || x > scene.maxX() || z > scene.maxZ() || !seen.add((long) x << 32 | z & 0xFFFFFFFFL)
                    || scene.head(x, z) == Integer.MIN_VALUE) {
                continue;
            }
            if (scene.natural(x, z) < SyntheticTerrain.SEA_LEVEL) {
                return true;
            }
            open.add(new int[]{x + 1, z});
            open.add(new int[]{x - 1, z});
            open.add(new int[]{x, z + 1});
            open.add(new int[]{x, z - 1});
        }
        return false;
    }
}
