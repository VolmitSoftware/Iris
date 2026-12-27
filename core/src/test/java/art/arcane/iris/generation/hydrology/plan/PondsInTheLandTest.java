package art.arcane.iris.generation.hydrology.plan;

import art.arcane.iris.generation.hydrology.config.IrisChannelEdge;
import art.arcane.iris.generation.hydrology.config.IrisHydrology;
import art.arcane.iris.generation.hydrology.config.IrisHydrologyTier;
import art.arcane.iris.generation.hydrology.raster.WaterRole;
import art.arcane.iris.generation.hydrology.water.Pond;
import art.arcane.iris.generation.hydrology.water.PondKind;
import art.arcane.iris.generation.hydrology.water.PondMask;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class PondsInTheLandTest {
    /** Blocks from the water within which the land must not fall away under it. */
    private static final float AROUND = 5f;
    private static final double MOST_LOW = 0.2D;

    @Test
    public void riversLeaveNoPondOverTheLand() {
        int ponds = 0;
        List<String> proud = new ArrayList<>();
        for (long seed = 1L; seed <= 3L; seed++) {
            PlannedScene scene = PlannedScene.plan(SyntheticTerrain.openFractal(seed), valleys(seed), 2, 2);
            for (Pond pond : scene.ponds()) {
                double low = lowShare(scene, pond);
                if (pond.kind() == PondKind.LAKE || Double.isNaN(low)) {
                    continue;
                }
                ponds++;
                if (low > MOST_LOW) {
                    proud.add("seed " + seed + " " + pond.kind() + " " + pond.floorX() + "," + pond.floorZ() + " " + low);
                }
            }
        }
        assertTrue("ponds " + ponds, ponds >= 40);
        assertEquals("of " + ponds + " ponds " + proud, List.of(), proud);
    }

    /** The share of the dry land close to a pond that lies two blocks or more under its water. */
    private static double lowShare(PlannedScene scene, Pond pond) {
        PondMask mask = pond.mask();
        int water = Integer.MIN_VALUE;
        for (int z = mask.originZ(); z < mask.originZ() + mask.depth(); z++) {
            for (int x = mask.originX(); x < mask.originX() + mask.width(); x++) {
                if (inside(scene, x, z) && mask.contains(x, z) && scene.role(x, z) == WaterRole.POND) {
                    water = Math.max(water, scene.head(x, z));
                }
            }
        }
        int dry = 0;
        int low = 0;
        int reach = (int) AROUND;
        for (int z = mask.originZ() - reach; z < mask.originZ() + mask.depth() + reach; z++) {
            for (int x = mask.originX() - reach; x < mask.originX() + mask.width() + reach; x++) {
                if (!inside(scene, x, z) || mask.nearest(x, z, 2f) != null || mask.nearest(x, z, AROUND) == null || scene.head(x, z) != Integer.MIN_VALUE) {
                    continue;
                }
                dry++;
                low += scene.terrain(x, z) <= water - 2 ? 1 : 0;
            }
        }
        return water == Integer.MIN_VALUE || dry == 0 ? Double.NaN : low / (double) dry;
    }

    private static boolean inside(PlannedScene scene, int x, int z) {
        return x >= scene.minX() && z >= scene.minZ() && x <= scene.maxX() && z <= scene.maxZ();
    }

    private static HydrologySettings valleys(long seed) {
        IrisHydrology config = PlannedScene.packConfig();
        for (IrisHydrologyTier tier : config.getTiers()) {
            tier.setEdge(IrisChannelEdge.CONTOUR).setStepHeight(1);
            tier.getValley().setEnabled(true);
        }
        return HydrologySettings.compile(config, seed, SyntheticTerrain.SEA_LEVEL, SyntheticTerrain.MIN_Y, SyntheticTerrain.MAX_Y);
    }
}
