package art.arcane.iris.generation.hydrology.water;

import art.arcane.iris.generation.hydrology.config.IrisChannelEdge;
import art.arcane.iris.generation.hydrology.config.IrisHydrology;
import art.arcane.iris.generation.hydrology.config.IrisHydrologyTier;
import art.arcane.iris.generation.hydrology.plan.HydrologySettings;
import art.arcane.iris.generation.hydrology.raster.NaturalHeights;
import art.arcane.volmlib.util.collection.KList;
import org.junit.Test;

import java.util.Arrays;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

/** Rivers here run along x = 0..40 at z = 0, toward water that starts further on. */
public class RiverEndsTest {
    private static final int SEA_LEVEL = 40;
    private static final int LAKE_LEVEL = 66;
    private static final int RIVER_LEVEL = 67;
    private static final int POINTS = 41;
    private static final float HALF_WIDTH = 6f;

    @Test
    public void riverOnTheShoreRunsOnIntoTheLake() {
        NaturalHeights shoreAt50 = (x, z) -> x < 50 ? 67D : 60D;
        Reach carried = carried(river(tier(IrisChannelEdge.LINE), ReachStyle.RUN, 0L), lake(), shoreAt50);
        assertTrue("ends at " + endX(carried), endX(carried) >= 54f);
        assertEquals("level in the lake", LAKE_LEVEL, lastGrade(carried));
        assertEquals("the plain look keeps its level up to the shore", RIVER_LEVEL, carried.grade()[POINTS - 1]);
        assertEquals("the plain look keeps its width", HALF_WIDTH, carried.halfWidth()[POINTS - 1], 0f);
    }

    @Test
    public void contouredRiverOpensUpTowardTheLake() {
        NaturalHeights shoreAt50 = (x, z) -> x < 50 ? 67D : 60D;
        Reach carried = carried(river(tier(IrisChannelEdge.CONTOUR), ReachStyle.RUN, 0L), lake(), shoreAt50);
        int last = carried.xs().length - 1;
        assertEquals("width in the lake", HALF_WIDTH * (1f + RiverEnds.WIDENING), carried.halfWidth()[last], 1e-4f);
        assertEquals("width upstream", HALF_WIDTH, carried.halfWidth()[0], 0f);
        for (int point = 1; point <= last; point++) {
            assertTrue("narrows at " + point, carried.halfWidth()[point] >= carried.halfWidth()[point - 1]);
        }
    }

    @Test
    public void riverPassesAPuddleBehindTheShore() {
        NaturalHeights puddleThenLake = (x, z) -> x >= 42 && x < 45 && Math.abs(z) < 2 || x >= 58 ? 60D : 67D;
        Reach carried = carried(river(tier(IrisChannelEdge.LINE), ReachStyle.RUN, 0L), lake(), puddleThenLake);
        assertTrue("ends at " + endX(carried), endX(carried) >= 58f);
    }

    @Test
    public void riverLeavesACutOffCornerOfItsPond() {
        PondMask mask = mask((x, z) -> x >= 39 && x <= 41 && Math.abs(z) <= 1 || x >= 50 && x <= 75 && Math.abs(z) <= 12);
        Pond pond = pond(PondKind.NATURAL, mask);
        Reach carried = carried(river(tier(IrisChannelEdge.LINE), ReachStyle.RUN, 0L), pond, (x, z) -> 67D);
        assertTrue("ends at " + endX(carried), endX(carried) >= 50f && mask.contains(Math.round(endX(carried)), 0));
    }

    @Test
    public void riverOnTheCoastRunsOnIntoTheSeaAsItsMouth() {
        NaturalHeights coastAt46 = (x, z) -> x < 46 ? SEA_LEVEL : SEA_LEVEL - 5D;
        Reach river = river(tier(IrisChannelEdge.LINE), ReachStyle.MOUTH, 0L);
        Reach carried = RiverEnds.carryIntoWater(List.of(river), List.of(), coastAt46, SEA_LEVEL).get(0);
        assertTrue("ends at " + endX(carried), endX(carried) >= 46f);
        assertEquals(ReachStyle.MOUTH, carried.style()[carried.style().length - 1]);
    }

    @Test
    public void riverAtSeaLevelRunsOnIntoTheSeaInland() {
        NaturalHeights puddleThenSea = (x, z) -> x >= 38 && x < 43 && Math.abs(z) < 2 || x >= 46 ? SEA_LEVEL - 1D : SEA_LEVEL + 1D;
        Reach river = river(tier(IrisChannelEdge.LINE), ReachStyle.RUN, 0L, SEA_LEVEL);
        Reach carried = RiverEnds.carryIntoWater(List.of(river), List.of(), puddleThenSea, SEA_LEVEL).get(0);
        assertTrue("ends at " + endX(carried), endX(carried) >= 46f);
        assertEquals("no coast here, so no mouth", ReachStyle.RUN, carried.style()[carried.style().length - 1]);
    }

    @Test
    public void otherRiversStayAsTheyAre() {
        HydrologyTier tier = tier(IrisChannelEdge.LINE);
        Reach joining = river(tier, ReachStyle.RUN, 7L);
        assertSame("runs into another river", joining, carried(joining, lake(), (x, z) -> 67D));
        Reach arrived = river(tier, ReachStyle.RUN, 0L);
        assertSame("already in the lake", arrived, carried(arrived, lake(), (x, z) -> x < 30 ? 67D : 60D));
    }

    private static Reach carried(Reach reach, Pond water, NaturalHeights natural) {
        return RiverEnds.carryIntoWater(List.of(reach), List.of(water), natural, SEA_LEVEL).get(0);
    }

    private static float endX(Reach reach) {
        return reach.xs()[reach.xs().length - 1];
    }

    private static int lastGrade(Reach reach) {
        return reach.grade()[reach.grade().length - 1];
    }

    private static Reach river(HydrologyTier tier, ReachStyle end, long downstream) {
        return river(tier, end, downstream, end == ReachStyle.MOUTH ? SEA_LEVEL : RIVER_LEVEL);
    }

    private static Reach river(HydrologyTier tier, ReachStyle end, long downstream, int level) {
        float[] xs = new float[POINTS];
        int[] grade = new int[POINTS];
        float[] halfWidth = new float[POINTS];
        float[] depth = new float[POINTS];
        ReachStyle[] style = new ReachStyle[POINTS];
        for (int point = 0; point < POINTS; point++) {
            xs[point] = point;
        }
        Arrays.fill(grade, level);
        Arrays.fill(halfWidth, HALF_WIDTH);
        Arrays.fill(depth, 2f);
        Arrays.fill(style, end);
        return new Reach(1L, tier, downstream, xs, new float[POINTS], grade, halfWidth, depth, style, 1000f);
    }

    private static Pond lake() {
        return pond(PondKind.LAKE, mask((x, z) -> x >= 36));
    }

    private static Pond pond(PondKind kind, PondMask mask) {
        return new Pond(2L, kind, LAKE_LEVEL, LAKE_LEVEL - 6, 80, 0, LAKE_LEVEL + 1f, mask, 0L, 0, "water", 70, 0);
    }

    private static PondMask mask(Shape shape) {
        int width = 80;
        int depth = 80;
        long[] bits = new long[(width * depth + 63) >> 6];
        for (int j = 0; j < depth; j++) {
            for (int i = 0; i < width; i++) {
                if (shape.holds(i + 10, j - 40)) {
                    int index = j * width + i;
                    bits[index >>> 6] |= 1L << index;
                }
            }
        }
        return new PondMask(10, -40, 1, width, depth, bits);
    }

    private static HydrologyTier tier(IrisChannelEdge edge) {
        IrisHydrology config = new IrisHydrology();
        config.setTiers(new KList<>(new IrisHydrologyTier().setName("river").setEdge(edge).setStepHeight(1)));
        return HydrologySettings.compile(config, 1337L, SEA_LEVEL, -64, 320).tiers().get(0);
    }

    private interface Shape {
        boolean holds(int x, int z);
    }
}
