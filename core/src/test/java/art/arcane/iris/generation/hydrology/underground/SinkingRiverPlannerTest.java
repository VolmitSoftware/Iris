package art.arcane.iris.generation.hydrology.underground;

import art.arcane.iris.generation.hydrology.config.IrisHydrology;
import art.arcane.iris.generation.hydrology.grid.DemGrid;
import art.arcane.iris.generation.hydrology.grid.HeightLattice;
import art.arcane.iris.generation.hydrology.grid.HydrologySampleBuffer;
import art.arcane.iris.generation.hydrology.grid.HydrologyTerrainSource;
import art.arcane.iris.generation.hydrology.plan.HydrologySettings;
import art.arcane.iris.generation.hydrology.plan.WindowKey;
import art.arcane.iris.generation.hydrology.water.Reach;
import art.arcane.iris.generation.hydrology.water.ReachStyle;
import art.arcane.volmlib.util.collection.KList;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.function.Consumer;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class SinkingRiverPlannerTest {
    private static final int SEA = 63;
    private static final int TOP = 768;
    private static final int GRADE = 210;
    private static final int WINDOW = WindowKey.SIZE;
    private static final long SIDE = 11L;
    private static final long LARGE = 12L;
    private static final long MAIN = 13L;

    /** Hills on both sides of a side river along z = 256 that joins a larger one along x = 440. */
    private record Hills(int grade) implements HydrologyTerrainSource {
        float height(double x, double z) {
            double side = Math.min(60D, 0.7D * Math.max(0D, Math.abs(z - 256D) - 8D));
            double main = Math.min(60D, 0.7D * Math.max(0D, Math.abs(x - 440D) - 12D));
            return (float) (grade + 2D + Math.min(side, main));
        }

        @Override
        public void sample(int[] xs, int[] zs, HydrologySampleBuffer out, boolean baseOnly) {
            for (int index = 0; index < xs.length; index++) {
                out.height()[index] = height(xs[index], zs[index]);
                out.ocean()[index] = false;
                out.rainfall()[index] = 1f;
                out.permission()[index] = HydrologySampleBuffer.ALLOW_STREAMS;
                out.fluidProfile()[index] = null;
            }
        }

        @Override
        public int seaLevel() {
            return SEA;
        }

        @Override
        public int minY() {
            return 0;
        }

        @Override
        public int maxY() {
            return TOP;
        }
    }

    private static HydrologySettings settings(Consumer<IrisHydrology> tweak) {
        IrisHydrology config = new IrisHydrology();
        config.getUnderground().getSinkingRivers().setChance(1D);
        tweak.accept(config);
        return HydrologySettings.compile(config, 1337L, SEA, 0, TOP);
    }

    private static Reach line(long id, long downstream, HydrologySettings settings, int grade, float halfWidth, float catchment, float fromX, float fromZ, float stepX, float stepZ, int points) {
        float[] xs = new float[points];
        float[] zs = new float[points];
        int[] grades = new int[points];
        float[] half = new float[points];
        float[] depth = new float[points];
        ReachStyle[] style = new ReachStyle[points];
        for (int point = 0; point < points; point++) {
            xs[point] = fromX + point * stepX;
            zs[point] = fromZ + point * stepZ;
        }
        Arrays.fill(grades, grade);
        Arrays.fill(half, halfWidth);
        Arrays.fill(depth, 2f);
        Arrays.fill(style, ReachStyle.RUN);
        return new Reach(id, settings.tiers().getFirst(), downstream, xs, zs, grades, half, depth, style, catchment);
    }

    /** @param ground the terrain, whose rivers run at its grade */
    private record Scene(HydrologySettings settings, Hills ground, List<Reach> network) {
        static Scene of(HydrologySettings settings, int grade) {
            return new Scene(settings, new Hills(grade), List.of(
                    line(SIDE, MAIN, settings, grade, 3f, 20_000f, 40f, 256f, 1f, 0f, 400),
                    line(LARGE, MAIN, settings, grade, 5f, 90_000f, 440f, -200f, 0f, 1f, 456),
                    line(MAIN, 0L, settings, grade, 6f, 110_000f, 440f, 256f, 0f, 1f, 500)));
        }

        List<SinkingRiverPlanner.Sunk> plan() {
            HeightLattice lattice = new HeightLattice(ground, 4, false);
            DemGrid natural = new DemGrid(-WINDOW, -WINDOW, 8, 3 * WINDOW / 8, 3 * WINDOW / 8);
            for (int j = 0; j < natural.depth(); j++) {
                for (int i = 0; i < natural.width(); i++) {
                    natural.values()[j * natural.width() + i] = ground.height(-WINDOW + i * 8, -WINDOW + j * 8);
                }
            }
            SinkingRiverPlanner.Rock rock = new SinkingRiverPlanner.Rock(new WindowKey(0, 0), natural, network, List.of());
            return new SinkingRiverPlanner(settings, lattice).plan(rock, network, List.of());
        }

        SinkingRiverPlanner.Sunk only() {
            List<SinkingRiverPlanner.Sunk> sunk = plan();
            assertEquals(1, sunk.size());
            return sunk.getFirst();
        }
    }

    private static Scene scene(long seedRoughness) {
        return Scene.of(settings(config -> config.getUnderground().getSinkingRivers().setRoughness(seedRoughness / 10D)), GRADE);
    }

    @Test
    public void sideRiverEndsInACaveBeforeItJoins() {
        Scene scene = scene(6L);
        SinkingRiverPlanner.Sunk sunk = scene.only();
        Reach whole = scene.network().getFirst();
        Reach river = sunk.river();
        assertEquals(SIDE, river.id());
        assertEquals("nothing carries its water on", 0L, river.downstreamId());
        assertTrue(river.xs().length < whole.xs().length);
        assertArrayEquals(Arrays.copyOf(whole.xs(), river.xs().length), river.xs(), 0f);
        assertArrayEquals(Arrays.copyOf(whole.grade(), river.xs().length), river.grade());
        WaterCave cave = sunk.cave();
        assertEquals(WaterCave.Kind.SINKING_RIVER, cave.kind());
        assertEquals(SIDE, cave.riverId());
        assertEquals(GRADE, cave.mouthLevel());
        int end = river.xs().length - 1;
        assertTrue(Math.hypot(cave.mouthX() - river.xs()[end], cave.mouthZ() - river.zs()[end]) < 8D);
    }

    @Test
    public void caveKeepsTheLevelWhereAWideRiverStillRuns() {
        Scene scene = scene(6L);
        Reach wide = line(SIDE, MAIN, scene.settings(), GRADE, 9f, 20_000f, 40f, 256f, 1f, 0f, 400);
        SinkingRiverPlanner.Sunk sunk = new Scene(scene.settings(), scene.ground(), List.of(wide, scene.network().get(1), scene.network().get(2))).only();
        Reach river = sunk.river();
        int end = river.xs().length - 1;
        WaterCave.Arm arm = sunk.cave().main();
        int step = 0;
        while (arm.level()[step] == GRADE) {
            step++;
        }
        double away = Math.hypot(arm.xs()[step] - river.xs()[end], arm.zs()[step] - river.zs()[end]);
        assertTrue("first step " + away + " blocks past the end of the river", away >= river.halfWidth()[end] + 3D);
    }

    @Test
    public void waterDropsAsFarAsConfigured() {
        SinkingRiverPlanner.Sunk sunk = scene(6L).only();
        WaterCave.Arm arm = sunk.cave().main();
        int drop = arm.level()[0] - arm.level()[arm.last()];
        assertTrue("drop " + drop, drop >= 60 && drop <= 140);
        assertTrue("dry landing", arm.centre()[arm.last()] - arm.floor()[arm.last()] >= arm.level()[arm.last()]);
    }

    @Test
    public void rockStaysOverTheCaveAndItKeepsToItsWindow() {
        Scene scene = scene(6L);
        WaterCave cave = scene.only().cave();
        WaterCave.Arm arm = cave.main();
        float[] along = WaterCaveShape.distances(arm.xs(), arm.zs());
        for (int point = 0; point < along.length; point++) {
            if (along[point] > Descent.COVERED + 8f) {
                float top = arm.centre()[point] + arm.roof()[point];
                assertTrue("roof " + top + " at " + along[point], top + 3f <= scene.ground().height(arm.xs()[point], arm.zs()[point]));
            }
        }
        int[] bounds = cave.bounds();
        assertTrue("reaches " + Arrays.toString(bounds), bounds[0] >= 0 && bounds[1] >= 0 && bounds[2] < WINDOW && bounds[3] < WINDOW);
    }

    @Test
    public void caveWaterIsWalledAndMeetsTheRiver() {
        WaterCave cave = scene(6L).only().cave();
        CutCaves cut = new CutCaves(List.of(cave), WaterCaveRasterizer.Exclusion.NOWHERE);
        cut.assertWalled();
        assertEquals(WaterCaveRasterizer.WET, cut.at(cave.mouthX(), GRADE, cave.mouthZ()));
        assertTrue(cut.count(WaterCaveRasterizer.FALL) > 0L);
    }

    @Test
    public void largestFeederAndLastRiverStayOnTheSurface() {
        for (SinkingRiverPlanner.Sunk sunk : scene(6L).plan()) {
            assertEquals(SIDE, sunk.river().id());
        }
        Scene scene = scene(6L);
        List<Reach> alone = List.of(scene.network().getFirst(), scene.network().getLast());
        assertTrue(new Scene(scene.settings(), scene.ground(), alone).plan().isEmpty());
    }

    @Test
    public void switchedOffNothingSinks() {
        assertTrue(Scene.of(settings(config -> config.getUnderground().getSinkingRivers().setEnabled(false)), GRADE).plan().isEmpty());
        assertTrue(Scene.of(settings(config -> config.getUnderground().getSinkingRivers().setChance(0D)), GRADE).plan().isEmpty());
    }

    @Test
    public void riverWithoutRoomBelowStaysOnTheSurface() {
        assertTrue(Scene.of(settings(config -> {
        }), 78).plan().isEmpty());
    }

    @Test
    public void nothingOpensBelowTheLowestHeight() {
        int lowest = 60;
        int deep = 0;
        for (int roughness = 0; roughness <= 10; roughness += 5) {
            double rough = roughness / 10D;
            List<SinkingRiverPlanner.Sunk> sunk = Scene.of(settings(config -> config.getUnderground().getSinkingRivers().setRoughness(rough).setLowestY(lowest)
                    .setDrop(new KList<>(120, 240)).setFallHeight(new KList<>(32, 32))), GRADE).plan();
            for (SinkingRiverPlanner.Sunk found : sunk) {
                WaterCaveShape shape = new WaterCaveShape(found.cave());
                assertTrue("roughness " + rough + " opens " + shape.minY(), shape.minY() >= lowest);
                deep++;
            }
        }
        assertTrue("caves " + deep, deep > 0);
    }

    @Test
    public void wideRadiusRangeStillFindsRoom() {
        assertEquals(1, Scene.of(settings(config -> config.getUnderground().getSinkingRivers().setRadius(new KList<>(4D, 16D))), GRADE).plan().size());
    }

    @Test
    public void samePlanEveryTime() {
        assertEquals(scene(6L).only(), scene(6L).only());
    }

    @Test
    public void takenRockIsLeftAlone() {
        Scene scene = scene(6L);
        List<WaterCave> found = new ArrayList<>();
        found.add(scene.only().cave());
        HeightLattice lattice = new HeightLattice(scene.ground(), 4, false);
        DemGrid flat = new DemGrid(-WINDOW, -WINDOW, 8, 3 * WINDOW / 8, 3 * WINDOW / 8);
        Arrays.fill(flat.values(), GRADE + 60f);
        SinkingRiverPlanner.Rock rock = new SinkingRiverPlanner.Rock(new WindowKey(0, 0), flat, scene.network(), List.of());
        for (SinkingRiverPlanner.Sunk sunk : new SinkingRiverPlanner(scene.settings(), lattice).plan(rock, scene.network(), found)) {
            assertTrue(Math.hypot(sunk.cave().mouthX() - found.getFirst().mouthX(), sunk.cave().mouthZ() - found.getFirst().mouthZ()) >= 170D);
            new CutCaves(List.of(found.getFirst(), sunk.cave()), WaterCaveRasterizer.Exclusion.NOWHERE).assertWalled();
        }
    }
}
