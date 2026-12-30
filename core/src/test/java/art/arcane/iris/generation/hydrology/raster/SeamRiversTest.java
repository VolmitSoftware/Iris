package art.arcane.iris.generation.hydrology.raster;

import art.arcane.iris.generation.hydrology.config.IrisBankStyle;
import art.arcane.iris.generation.hydrology.plan.IndexedWindow;
import art.arcane.iris.generation.hydrology.plan.OnwardCourses;
import art.arcane.iris.generation.hydrology.plan.WindowKey;
import art.arcane.iris.generation.hydrology.plan.WindowPlan;
import art.arcane.iris.generation.hydrology.water.HydrologyTier;
import art.arcane.iris.generation.hydrology.water.Pond;
import art.arcane.iris.generation.hydrology.water.PondKind;
import art.arcane.iris.generation.hydrology.water.PondMask;
import art.arcane.iris.generation.hydrology.water.Reach;
import art.arcane.iris.generation.hydrology.water.ReachStyle;
import org.junit.Test;

import java.util.Arrays;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

public class SeamRiversTest {
    private static final WindowKey WEST = new WindowKey(0, 0);
    private static final WindowKey EAST = new WindowKey(1, 0);
    private static final int SEA_LEVEL = 40;

    @Test
    public void riverRunsOnAlongTheCourseItsOwnWindowSaw() {
        Reach river = line(1L, 2L, 400, 100, 500, 100, 4f, 60);
        Reach onward = line(2L, 3L, 500, 100, 600, 100, 4f, 58);
        Reach mouth = line(3L, 0L, 600, 100, 700, 100, 4f, 50);

        List<IndexedWindow> joined = join(window(WEST, List.of(river), List.of(), List.of(onward, mouth), List.of()), window(EAST, List.of()));

        assertEquals(List.of(onward, mouth), joined.get(1).plan().reaches());
        assertEquals(List.of(river), joined.get(0).plan().reaches());
    }

    @Test
    public void windowsThatAgreeStayAsTheyAre() {
        Reach river = line(1L, 2L, 400, 100, 500, 100, 4f, 60);
        Reach onward = line(2L, 0L, 500, 100, 600, 100, 4f, 58);
        List<IndexedWindow> windows = List.of(window(WEST, List.of(river), List.of(), List.of(onward), List.of()), window(EAST, List.of(onward)));

        assertSame(windows, SeamRivers.join(windows, SEA_LEVEL, 0f, 0f, 1024f, 512f));
    }

    @Test
    public void riverEndsAtTheLevelOfTheRiverTheNextWindowPlans() {
        Reach river = line(1L, 2L, 400, 100, 500, 100, 4f, 60);
        Reach onward = line(2L, 0L, 500, 100, 700, 100, 4f, 58);
        Reach across = line(9L, 0L, 620, 20, 620, 300, 8f, 55);

        Reach end = join(window(WEST, List.of(river), List.of(), List.of(onward), List.of()), window(EAST, List.of(across))).get(1).index().reach(2L);

        int last = end.xs().length - 1;
        assertTrue("ends in the water across at " + end.xs()[last], Math.abs(end.xs()[last] - 620f) <= 8f);
        assertEquals(55, end.grade()[last]);
        assertEquals(0L, end.downstreamId());
    }

    @Test
    public void repeatedSearchesPreservePointOrderAndResumePastAnEarlierCrossing() {
        Reach river = line(1L, 2L, 400, 100, 500, 100, 4f, 60);
        Reach onward = line(2L, 0L, 500, 100, 700, 100, 4f, 58);
        IndexedWindow west = window(WEST, List.of(river), List.of(), List.of(onward), List.of());
        Reach near = line(9L, 0L, 600, 20, 600, 300, 8f, 55);
        Reach far = line(10L, 0L, 660, 20, 660, 300, 8f, 54);
        IndexedWindow both = window(EAST, List.of(far, near));
        Reach first = join(west, both).get(1).index().reach(2L);
        assertEquals(592f, first.xs()[first.xs().length - 1], 0f);

        Reach later = join(west, window(EAST, List.of(far))).get(1).index().reach(2L);
        assertEquals(652f, later.xs()[later.xs().length - 1], 0f);
        assertEquals(first, join(west, both).get(1).index().reach(2L));

        Reach replanned = line(9L, 0L, 680, 20, 680, 300, 8f, 56);
        assertEquals(later, join(west, window(EAST, List.of(replanned, far))).get(1).index().reach(2L));
        Reach tied = line(8L, 0L, 600, 20, 600, 300, 8f, 57);
        Reach choice = join(west, window(EAST, List.of(near, tied))).get(1).index().reach(2L);
        assertEquals(57, choice.grade()[choice.grade().length - 1]);
    }

    @Test
    public void riverRunsIntoTheHeadOfAWiderRiverItOnlyTouches() {
        Reach river = line(1L, 2L, 400, 100, 500, 100, 4f, 60);
        Reach onward = line(2L, 0L, 500, 100, 700, 100, 4f, 58);
        Reach planned = line(9L, 0L, 600, 112, 600, 300, 9f, 55);

        Reach end = join(window(WEST, List.of(river), List.of(), List.of(onward), List.of()), window(EAST, List.of(planned))).get(1).index().reach(2L);

        int last = end.xs().length - 1;
        assertEquals(600f, end.xs()[last], 0f);
        assertEquals(112f, end.zs()[last], 0f);
        assertEquals(55, end.grade()[last]);
    }

    @Test
    public void riverPassesTheSpringOfASmallerOne() {
        Reach river = line(1L, 2L, 400, 100, 500, 100, 4f, 60);
        Reach onward = line(2L, 0L, 500, 100, 700, 100, 4f, 58);
        Reach spring = line(9L, 0L, 600, 105, 600, 300, 2f, 55);

        List<IndexedWindow> joined = join(window(WEST, List.of(river), List.of(), List.of(onward), List.of()), window(EAST, List.of(spring)));

        assertEquals(onward, joined.get(1).index().reach(2L));
    }

    @Test
    public void riverInsideAWiderRiverOfItsOwnWindowGoesNoFurther() {
        Reach river = line(1L, 2L, 400, 100, 500, 100, 1f, 66, 60);
        Reach onward = line(2L, 0L, 500, 100, 700, 100, 1f, 60, 50);
        Reach wide = line(9L, 0L, 505, 20, 505, 200, 20f, 61);

        List<IndexedWindow> joined = join(window(WEST, List.of(river, wide), List.of(), List.of(onward), List.of()), window(EAST, List.of()));

        assertTrue(joined.get(1).plan().reaches().isEmpty());
        Reach end = joined.get(0).index().reach(1L);
        assertEquals(61, end.grade()[end.grade().length - 1]);
    }

    @Test
    public void riverIsNotCutWhereAFeederOfItsOwnRunsIn() {
        Reach river = line(1L, 2L, 400, 100, 500, 100, 4f, 60);
        Reach onward = line(2L, 0L, 500, 100, 700, 100, 4f, 58);
        Reach feeder = line(9L, 1L, 400, 90, 499, 99, 4f, 59);

        List<IndexedWindow> joined = join(window(WEST, List.of(river, feeder), List.of(), List.of(onward), List.of()), window(EAST, List.of()));

        assertEquals(List.of(onward), joined.get(1).plan().reaches());
    }

    @Test
    public void outletOfAPondRunsOn() {
        Pond pond = pond(5L, 504, 100, 6L);
        Reach river = line(1L, 0L, 400, 100, 504, 100, 4f, 60);
        Reach outlet = line(6L, 0L, 510, 100, 700, 100, 4f, 50);

        List<IndexedWindow> joined = join(window(WEST, List.of(river), List.of(pond), List.of(outlet), List.of()), window(EAST, List.of()));

        assertEquals(List.of(outlet), joined.get(1).plan().reaches());
    }

    @Test
    public void pondBeyondTheBorderComesWithItsOutlet() {
        Pond pond = pond(5L, 540, 100, 6L);
        Reach river = line(1L, 2L, 400, 100, 500, 100, 4f, 60);
        Reach onward = line(2L, 0L, 500, 100, 540, 100, 4f, 58);
        Reach outlet = line(6L, 0L, 545, 100, 700, 100, 4f, 50);

        IndexedWindow east = join(window(WEST, List.of(river), List.of(), List.of(onward, outlet), List.of(pond)), window(EAST, List.of())).get(1);

        assertEquals(List.of(onward, outlet), east.plan().reaches());
        assertEquals(List.of(pond), east.plan().ponds());
    }

    @Test
    public void riverEndsInTheRiverPlannedWhereItsPondWouldStand() {
        Pond pond = pond(5L, 540, 100, 0L);
        Reach river = line(1L, 2L, 400, 100, 500, 100, 4f, 60);
        Reach onward = line(2L, 0L, 500, 100, 537, 100, 4f, 58);
        Reach planned = line(9L, 0L, 542, 103, 700, 103, 1f, 55);

        IndexedWindow east = join(window(WEST, List.of(river), List.of(), List.of(onward), List.of(pond)), window(EAST, List.of(planned))).get(1);

        assertTrue(east.plan().ponds().isEmpty());
        Reach end = east.index().reach(2L);
        int last = end.xs().length - 1;
        assertEquals(542f, end.xs()[last], 0f);
        assertEquals(103f, end.zs()[last], 0f);
        assertEquals(55, end.grade()[last]);
    }

    @Test
    public void riverEndsDirectlyInAPondBeyondTheBorder() {
        Pond pond = pond(5L, 514, 100, 6L);
        Reach river = line(1L, 0L, 400, 100, 511, 100, 4f, 60);
        Reach outlet = line(6L, 0L, 519, 100, 700, 100, 4f, 50);

        IndexedWindow east = join(window(WEST, List.of(river), List.of(), List.of(outlet), List.of(pond)), window(EAST, List.of())).get(1);

        assertEquals(List.of(outlet), east.plan().reaches());
        assertEquals(List.of(pond), east.plan().ponds());
    }

    @Test
    public void riverLedAcrossTheBorderBelongsToTheWindowItNowEndsIn() {
        Pond pond = pond(5L, 514, 100, 0L);
        Reach river = line(1L, 0L, 400, 100, 511, 100, 4f, 60);
        Reach planned = line(9L, 0L, 516, 103, 700, 103, 1f, 55);

        List<IndexedWindow> joined = join(window(WEST, List.of(river), List.of(), List.of(), List.of(pond)), window(EAST, List.of(planned)));

        assertTrue(joined.get(0).plan().reaches().isEmpty());
        assertEquals(55, joined.get(1).index().reach(1L).grade()[joined.get(1).index().reach(1L).grade().length - 1]);
    }

    @Test
    public void riverFarFromTheAreaIsLeftAlone() {
        Reach river = line(1L, 2L, 400, 100, 500, 100, 4f, 60);
        Reach onward = line(2L, 0L, 500, 100, 600, 100, 4f, 58);
        List<IndexedWindow> windows = List.of(window(WEST, List.of(river), List.of(), List.of(onward), List.of()), window(EAST, List.of()));

        assertNull(SeamRivers.join(windows, SEA_LEVEL, 2000f, 0f, 2100f, 100f).get(1).index().reach(2L));
    }

    @Test
    public void orderOfTheWindowsMakesNoDifference() {
        Reach river = line(1L, 2L, 400, 100, 500, 100, 4f, 60);
        Reach onward = line(2L, 0L, 500, 100, 700, 100, 4f, 58);
        Reach back = line(3L, 4L, 620, 200, 520, 200, 6f, 60);
        Reach home = line(4L, 0L, 520, 200, 300, 200, 6f, 57);
        IndexedWindow west = window(WEST, List.of(river), List.of(), List.of(onward), List.of());
        IndexedWindow east = window(EAST, List.of(back), List.of(), List.of(home), List.of());

        List<IndexedWindow> forward = join(west, east);
        List<IndexedWindow> reversed = join(east, west);

        assertEquals(forward.get(0).plan(), reversed.get(1).plan());
        assertEquals(forward.get(1).plan(), reversed.get(0).plan());
        assertEquals(List.of(river, home), forward.get(0).plan().reaches());
        assertEquals(List.of(back, onward), forward.get(1).plan().reaches());
    }

    private static List<IndexedWindow> join(IndexedWindow... windows) {
        return SeamRivers.join(List.of(windows), SEA_LEVEL, 0f, 0f, 1024f, 512f);
    }

    private static IndexedWindow window(WindowKey key, List<Reach> reaches) {
        return window(key, reaches, List.of(), List.of(), List.of());
    }

    private static IndexedWindow window(WindowKey key, List<Reach> reaches, List<Pond> ponds, List<Reach> onward, List<Pond> onwardPonds) {
        return IndexedWindow.of(new WindowPlan(key, reaches, ponds, List.of(), new OnwardCourses(onward, onwardPonds)));
    }

    private static Pond pond(long id, int x, int z, long outlet) {
        int size = 9;
        long[] bits = new long[(size * size + 63) >>> 6];
        Arrays.fill(bits, -1L);
        return new Pond(id, PondKind.CHAINED, 60, 55, x + 5, z, 61f, new PondMask(x - 4, z - 4, 1, size, size, bits), outlet, 0, "water", x, z);
    }

    private static Reach line(long id, long downstream, float fromX, float fromZ, float toX, float toZ, float half, int grade) {
        return line(id, downstream, fromX, fromZ, toX, toZ, half, grade, grade);
    }

    private static Reach line(long id, long downstream, float fromX, float fromZ, float toX, float toZ, float half, int fromGrade, int toGrade) {
        int points = Math.round((float) Math.hypot(toX - fromX, toZ - fromZ)) / 2 + 1;
        float[] xs = new float[points];
        float[] zs = new float[points];
        int[] grades = new int[points];
        float[] halfWidth = new float[points];
        float[] depth = new float[points];
        ReachStyle[] style = new ReachStyle[points];
        for (int point = 0; point < points; point++) {
            float along = point / (float) (points - 1);
            xs[point] = fromX + along * (toX - fromX);
            zs[point] = fromZ + along * (toZ - fromZ);
            grades[point] = Math.round(fromGrade + along * (toGrade - fromGrade));
            halfWidth[point] = half;
            depth[point] = 2f;
            style[point] = ReachStyle.RUN;
        }
        HydrologyTier tier = new HydrologyTier("river", 0f, half, half, 0f, 0.5f, 2, true, 6, 2, 0, IrisBankStyle.SMOOTH,
                new HydrologyTier.Estuary(48, 2.5f), new HydrologyTier.Delta(0, 35f, 64), null, "water", List.of());
        return new Reach(id, tier, downstream, xs, zs, grades, halfWidth, depth, style, 1f);
    }
}
