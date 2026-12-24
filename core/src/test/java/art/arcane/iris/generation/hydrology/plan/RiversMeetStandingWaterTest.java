package art.arcane.iris.generation.hydrology.plan;

import art.arcane.iris.generation.hydrology.config.IrisHydrology;
import art.arcane.iris.generation.hydrology.raster.WaterRole;
import art.arcane.iris.generation.hydrology.water.Reach;
import art.arcane.iris.generation.hydrology.water.ReachStyle;
import org.junit.Test;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Predicate;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/** A river that runs into no other river has to touch the lake, pond or sea it runs into. */
public class RiversMeetStandingWaterTest {
    private static final long SEED = 1337L;
    /** Has two lakes well inside the planned windows. */
    private static final long LAKE_TERRAIN = 6L;
    private static final int WINDOWS = 3;
    private static final int FROM_EDGE = 64;
    private static final int STRETCH = 12;
    private static final int COAST = 24;
    private static final int[][] SIDES = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};

    @Test
    public void plainRiversEndInStandingWater() {
        PlannedScene scene = scene(config -> { });
        assertEveryEnd(scene, reach -> standing(scene, endX(reach), endZ(reach)));
    }

    @Test
    public void designedRiversTouchTheWaterTheyEndIn() {
        PlannedScene scene = scene(DesignedRiversTest::designed);
        assertEveryEnd(scene, reach -> standing(scene, endX(reach), endZ(reach)) && touchesStandingWater(scene, reach));
    }

    private static void assertEveryEnd(PlannedScene scene, Predicate<Reach> inWater) {
        List<Reach> ends = ends(scene);
        List<String> stranded = new ArrayList<>();
        for (Reach reach : ends) {
            if (!inWater.test(reach)) {
                stranded.add(reach.toString());
            }
        }
        assertTrue("river ends " + ends.size(), ends.size() >= 20);
        assertEquals("rivers that stop short of their lake or the sea", List.of(), stranded);
    }

    static PlannedScene scene(Consumer<IrisHydrology> look) {
        IrisHydrology config = PlannedScene.packConfig();
        config.getUnderground().getSinkingRivers().setEnabled(false);
        look.accept(config);
        HydrologySettings settings = HydrologySettings.compile(config, SEED, SyntheticTerrain.SEA_LEVEL, SyntheticTerrain.MIN_Y, SyntheticTerrain.MAX_Y);
        return PlannedScene.plan(SyntheticTerrain.openFractal(LAKE_TERRAIN), settings, WINDOWS, WINDOWS);
    }

    /** Rivers that run into no other river. Near the edge the water they run into may belong to a window that is not planned. */
    static List<Reach> ends(PlannedScene scene) {
        List<Reach> ends = new ArrayList<>();
        for (Reach reach : scene.reaches()) {
            int x = endX(reach);
            int z = endZ(reach);
            boolean inside = Math.min(x, z) >= FROM_EDGE && Math.max(x, z) <= scene.maxX() - FROM_EDGE;
            boolean inlet = reach.style()[0] == ReachStyle.TIDAL;
            boolean offCoast = reach.style()[reach.style().length - 1] == ReachStyle.MOUTH && !seaNear(scene, x, z);
            if (reach.downstreamId() == 0L && inside && !inlet && !offCoast) {
                ends.add(reach);
            }
        }
        return ends;
    }

    private static boolean seaNear(PlannedScene scene, int x, int z) {
        for (int dx = -COAST; dx <= COAST; dx++) {
            for (int dz = -COAST; dz <= COAST; dz++) {
                if (dx * dx + dz * dz <= COAST * COAST && scene.natural(x + dx, z + dz) < SyntheticTerrain.SEA_LEVEL) {
                    return true;
                }
            }
        }
        return false;
    }

    /** Follows the river's own water over its last blocks, side to side, until it meets standing water. */
    static boolean touchesStandingWater(PlannedScene scene, Reach reach) {
        int around = (int) Math.ceil(reach.halfWidth()[reach.halfWidth().length - 1]) + STRETCH;
        ArrayDeque<int[]> open = new ArrayDeque<>();
        Set<Long> seen = new HashSet<>();
        for (int x = endX(reach) - around; x <= endX(reach) + around; x++) {
            for (int z = endZ(reach) - around; z <= endZ(reach) + around; z++) {
                boolean standing = scene.role(x, z) == WaterRole.POND;
                if (!standing && scene.head(x, z) != Integer.MIN_VALUE && scene.feature(x, z) == reach.id()) {
                    open.add(new int[]{x, z});
                }
            }
        }
        if (open.isEmpty()) {
            return standing(scene, endX(reach), endZ(reach));
        }
        while (!open.isEmpty()) {
            int[] column = open.poll();
            if (standing(scene, column[0], column[1])) {
                return true;
            }
            boolean inBox = Math.abs(column[0] - endX(reach)) <= around && Math.abs(column[1] - endZ(reach)) <= around;
            if (inBox && scene.head(column[0], column[1]) != Integer.MIN_VALUE && seen.add((long) column[0] << 32 | column[1])) {
                for (int[] side : SIDES) {
                    open.add(new int[]{column[0] + side[0], column[1] + side[1]});
                }
            }
        }
        return false;
    }

    private static boolean standing(PlannedScene scene, int x, int z) {
        return scene.role(x, z) == WaterRole.POND || scene.natural(x, z) < SyntheticTerrain.SEA_LEVEL && scene.terrain(x, z) < SyntheticTerrain.SEA_LEVEL;
    }

    static int endX(Reach reach) {
        return Math.round(reach.xs()[reach.xs().length - 1]);
    }

    static int endZ(Reach reach) {
        return Math.round(reach.zs()[reach.zs().length - 1]);
    }
}
