package art.arcane.iris.generation.hydrology.plan;

import art.arcane.iris.generation.hydrology.config.IrisChannelEdge;
import art.arcane.iris.generation.hydrology.config.IrisHydrology;
import art.arcane.iris.generation.hydrology.config.IrisHydrologyTier;
import art.arcane.iris.generation.hydrology.config.IrisMeanderShape;
import art.arcane.iris.generation.hydrology.water.Reach;
import art.arcane.volmlib.util.collection.KList;
import org.junit.Test;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Consumer;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/** Winding rivers in wide beds and valleys, planned over neighbouring windows. */
public class DesignedRiversTest {
    private static final long SEED = 1337L;
    private static final double RAINFALL = 0.6D;
    private static final int WINDOWS = 3;
    private static final double WIDEST_GAP = 96D;
    private static final int[][] SIDES = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};

    @Test
    public void everyReachHasOneOwnerAndFindsTheNext() {
        int contourLinks = 0;
        int windingLinks = 0;
        for (long terrain = 1L; terrain <= 3L; terrain++) {
            Set<Long> brokenByDrainage = brokenLinks(terrain);
            contourLinks += assertLinked(scene(terrain, WINDOWS, config -> config.getTiers().forEach(tier -> tier.setEdge(IrisChannelEdge.CONTOUR))),
                    brokenByDrainage, "contour, terrain " + terrain);
            windingLinks += assertLinked(scene(terrain, WINDOWS, DesignedRiversTest::designed), brokenByDrainage, "winding, terrain " + terrain);
        }
        assertTrue("contour links " + contourLinks, contourLinks >= 10);
        assertTrue("winding links " + windingLinks, windingLinks >= 5);
    }

    @Test
    public void groundBesideDesignedRiversHoldsTheirWater() {
        PlannedScene scene = scene(1L, 2, DesignedRiversTest::designed);
        int size = 2 * WindowKey.SIZE;
        List<String> leaks = new ArrayList<>();
        int shores = 0;
        for (int x = 32; x < size - 32; x++) {
            for (int z = 32; z < size - 32; z++) {
                if (scene.head(x, z) == Integer.MIN_VALUE) {
                    continue;
                }
                for (int[] side : SIDES) {
                    int dryX = x + side[0];
                    int dryZ = z + side[1];
                    if (scene.head(dryX, dryZ) != Integer.MIN_VALUE) {
                        continue;
                    }
                    shores++;
                    if (scene.terrain(dryX, dryZ) < scene.head(x, z)) {
                        leaks.add(dryX + "," + dryZ);
                    }
                }
            }
        }
        assertTrue("shores " + shores, shores > 2000);
        assertEquals("ground below the water beside it", List.of(), leaks);
    }

    /** Links the plain look already loses, where neighbouring windows see different drainage at their border. */
    private static Set<Long> brokenLinks(long terrain) {
        Set<Long> broken = new HashSet<>();
        links(scene(terrain, WINDOWS, config -> { }), "plain, terrain " + terrain).forEach((reach, next) -> {
            if (next.isEmpty()) {
                broken.add(reach.id());
            }
        });
        return broken;
    }

    private static int assertLinked(PlannedScene scene, Set<Long> brokenByDrainage, String label) {
        Map<Reach, Optional<Reach>> links = links(scene, label);
        links.forEach((reach, next) -> {
            int last = reach.xs().length - 1;
            if (next.isEmpty()) {
                assertTrue(label + ": nobody owns what follows " + reach, brokenByDrainage.contains(reach.id()));
                return;
            }
            assertTrue(label + ": " + reach + " ends far from " + next,
                    Math.hypot(next.get().xs()[0] - reach.xs()[last], next.get().zs()[0] - reach.zs()[last]) < WIDEST_GAP);
        });
        return links.size();
    }

    /** What follows every reach that ends in the middle window, empty where no window owns it. */
    private static Map<Reach, Optional<Reach>> links(PlannedScene scene, String label) {
        Map<Long, Reach> byId = new HashMap<>();
        for (Reach reach : scene.reaches()) {
            assertNull(label + ": two windows own " + reach, byId.put(reach.id(), reach));
        }
        int far = (WINDOWS - 1) * WindowKey.SIZE;
        Map<Reach, Optional<Reach>> links = new IdentityHashMap<>();
        for (Reach reach : scene.reaches()) {
            int last = reach.xs().length - 1;
            float x = reach.xs()[last];
            float z = reach.zs()[last];
            if (reach.downstreamId() != 0L && x >= WindowKey.SIZE && z >= WindowKey.SIZE && x < far && z < far) {
                links.put(reach, Optional.ofNullable(byId.get(reach.downstreamId())));
            }
        }
        return links;
    }

    private static PlannedScene scene(long terrain, int windows, Consumer<IrisHydrology> look) {
        IrisHydrology config = PlannedScene.packConfig();
        look.accept(config);
        HydrologySettings settings = HydrologySettings.compile(config, SEED, SyntheticTerrain.SEA_LEVEL, SyntheticTerrain.MIN_Y, SyntheticTerrain.MAX_Y);
        return PlannedScene.plan(SyntheticTerrain.openFractal(terrain).withRainfall((x, z) -> RAINFALL), settings, windows, windows);
    }

    private static void designed(IrisHydrology config) {
        double[][] beds = {{1.5D, 5D}, {5D, 14D}, {14D, 28D}};
        for (int index = 0; index < beds.length; index++) {
            IrisHydrologyTier tier = config.getTiers().get(index);
            tier.setEdge(IrisChannelEdge.CONTOUR).setHalfWidth(new KList<>(beds[index][0], beds[index][1])).setStepHeight(1).setBankBand(4).setCleanShores(true);
            tier.getMeander().setShape(IrisMeanderShape.WINDING).setWavelength(4D);
            tier.getRiverbed().setEnabled(true);
            tier.getValley().setEnabled(true);
            tier.getSource().setGrowth(160).setMinLength(70);
        }
    }
}
