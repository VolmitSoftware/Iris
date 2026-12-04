package art.arcane.iris.generation.hydrology.water;

import art.arcane.iris.generation.hydrology.config.IrisHydrology;
import art.arcane.iris.generation.hydrology.plan.HydrologySettings;
import art.arcane.iris.generation.hydrology.raster.PondChannelSettlement;
import art.arcane.iris.generation.hydrology.water.ReachShaperFixtures.Drop;
import art.arcane.iris.generation.hydrology.water.ReachShaperFixtures.Network;
import art.arcane.volmlib.util.collection.KList;
import org.junit.Test;

import java.util.Arrays;
import java.util.List;
import java.util.function.DoubleBinaryOperator;

import static art.arcane.iris.generation.hydrology.water.ReachShaperFixtures.CELL;
import static art.arcane.iris.generation.hydrology.water.ReachShaperFixtures.FINE;
import static art.arcane.iris.generation.hydrology.water.ReachShaperFixtures.MAX_Y;
import static art.arcane.iris.generation.hydrology.water.ReachShaperFixtures.MIN_Y;
import static art.arcane.iris.generation.hydrology.water.ReachShaperFixtures.SEA_LEVEL;
import static art.arcane.iris.generation.hydrology.water.ReachShaperFixtures.SEED;
import static art.arcane.iris.generation.hydrology.water.ReachShaperFixtures.STATION;
import static art.arcane.iris.generation.hydrology.water.ReachShaperFixtures.STEP_X;
import static art.arcane.iris.generation.hydrology.water.ReachShaperFixtures.VALLEY_THRESHOLD;
import static art.arcane.iris.generation.hydrology.water.ReachShaperFixtures.VALLEY_Z;
import static art.arcane.iris.generation.hydrology.water.ReachShaperFixtures.WINDOW;
import static art.arcane.iris.generation.hydrology.water.ReachShaperFixtures.WINDOW_MAX_X;
import static art.arcane.iris.generation.hydrology.water.ReachShaperFixtures.WINDOW_MIN_X;
import static art.arcane.iris.generation.hydrology.water.ReachShaperFixtures.byId;
import static art.arcane.iris.generation.hydrology.water.ReachShaperFixtures.draft;
import static art.arcane.iris.generation.hydrology.water.ReachShaperFixtures.drops;
import static art.arcane.iris.generation.hydrology.water.ReachShaperFixtures.firstAtOrBelow;
import static art.arcane.iris.generation.hydrology.water.ReachShaperFixtures.graded;
import static art.arcane.iris.generation.hydrology.water.ReachShaperFixtures.minimum;
import static art.arcane.iris.generation.hydrology.water.ReachShaperFixtures.network;
import static art.arcane.iris.generation.hydrology.water.ReachShaperFixtures.noCascades;
import static art.arcane.iris.generation.hydrology.water.ReachShaperFixtures.rectangle;
import static art.arcane.iris.generation.hydrology.water.ReachShaperFixtures.settings;
import static art.arcane.iris.generation.hydrology.water.ReachShaperFixtures.shape;
import static art.arcane.iris.generation.hydrology.water.ReachShaperFixtures.steppedValley;
import static art.arcane.iris.generation.hydrology.water.ReachShaperFixtures.ungrouped;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

public class ReachShaperFallTest {
    @Test
    public void cascadeStepsSurviveWhenTierCascades() {
        List<Drop> cascading = drops(settings(config -> {
        }), steppedValley(3));
        assertEquals("drops " + cascading, 1, cascading.size());
        assertEquals(3, cascading.get(0).size());
        assertEquals(ReachStyle.CASCADE, cascading.get(0).style());

        List<Drop> spread = drops(settings(ReachShaperFixtures::noCascades), steppedValley(3));
        assertTrue("drops " + spread, spread.size() >= 3);
        int total = 0;
        for (Drop drop : spread) {
            assertEquals("drops " + spread, 1, drop.size());
            assertEquals(ReachStyle.RIFFLE, drop.style());
            total += drop.size();
        }
        assertEquals(3, total);
    }

    @Test
    public void dropAtWaterfallMinimumBecomesWaterfall() {
        HydrologySettings cascading = settings(config -> {
        });
        int minimum = cascading.tiers().get(1).waterfallMinDrop();
        List<Drop> waterfall = drops(cascading, steppedValley(minimum));
        assertEquals("drops " + waterfall, 1, waterfall.size());
        assertEquals(minimum, waterfall.get(0).size());
        assertEquals(ReachStyle.WATERFALL, waterfall.get(0).style());

        List<Drop> below = drops(cascading, steppedValley(minimum - 1));
        assertEquals("drops " + below, 1, below.size());
        assertEquals(minimum - 1, below.get(0).size());
        assertEquals(ReachStyle.CASCADE, below.get(0).style());

        List<Drop> unspread = drops(settings(ReachShaperFixtures::noCascades), steppedValley(minimum));
        assertEquals("drops " + unspread, 1, unspread.size());
        assertEquals(minimum, unspread.get(0).size());
        assertEquals(ReachStyle.WATERFALL, unspread.get(0).style());
    }

    @Test
    public void steepRunsGroupIntoStepPools() {
        HydrologyTier tier = settings(config -> {
        }).tiers().get(0);
        float[] ground = new float[32];
        for (int index = 0; index < ground.length; index++) {
            ground[index] = 200f - 4f * index;
        }
        int[] baseline = graded(withSteps(tier, false, 2), ground);
        for (int index = 1; index < baseline.length; index++) {
            assertEquals("ungrouped " + Arrays.toString(baseline), 4, baseline[index - 1] - baseline[index]);
        }
        int[] grade = graded(tier, ground);
        String label = Arrays.toString(grade);
        int last = grade.length - 1;
        assertEquals(label, baseline[0], grade[0]);
        assertEquals(label, baseline[last], grade[last]);
        int drops = 0;
        int pools = 0;
        int level = 1;
        for (int index = 1; index < grade.length; index++) {
            int drop = grade[index - 1] - grade[index];
            assertTrue(label + " at " + index, drop >= 0 && drop <= StepPools.stepMaxDrop(tier));
            assertTrue(label + " above the ungrouped grade at " + index, grade[index] <= baseline[index]);
            if (drop > 0) {
                drops++;
                pools += STATION * level >= 8 ? 1 : 0;
                level = 1;
            } else {
                level++;
            }
        }
        pools += STATION * level >= 8 ? 1 : 0;
        assertTrue(label + " pools " + pools, pools >= 3);
        assertTrue(label + " drops " + drops, drops <= Math.ceil(STATION * last / StepPools.POOL_MIN));

        int[] spread = graded(withSteps(tier, false, tier.waterfallMinDrop()), ground);
        for (int index = 1; index < spread.length; index++) {
            assertTrue("spread " + Arrays.toString(spread), spread[index - 1] - spread[index] < tier.waterfallMinDrop());
        }
    }

    @Test
    public void cliffKeepsOneFallWithAFlatPlungeReach() {
        HydrologyTier tier = settings(config -> {
        }).tiers().get(0);
        float[] ground = new float[32];
        for (int index = 0; index < ground.length; index++) {
            ground[index] = index < 12 ? 160f : 140f - (index - 12);
        }
        int[] grade = graded(tier, ground);
        String label = Arrays.toString(grade);
        int falls = 0;
        int foot = -1;
        for (int index = 1; index < grade.length; index++) {
            int drop = grade[index - 1] - grade[index];
            assertTrue(label, drop >= 0);
            if (drop >= tier.waterfallMinDrop()) {
                falls++;
                foot = index;
            }
        }
        assertEquals(label, 1, falls);
        int end = foot;
        while (end + 1 < grade.length && grade[end + 1] == grade[foot]) {
            end++;
        }
        assertTrue(label + " level below the fall from " + foot + " to " + end, STATION * (end - foot) >= StepPools.PLUNGE_MIN);

        HydrologySettings settings = settings(config -> {
        });
        DoubleBinaryOperator cliff = steppedValley(12);
        float brink = brinkMidpoint(shape(settings, network(settings, cliff, 64, 64, VALLEY_THRESHOLD, false)));
        assertTrue("brink midpoint " + brink, brink >= STEP_X - 3);
        assertTrue("brink midpoint " + brink, brink <= STEP_X);
    }

    @Test
    public void cliffBetweenLatticeNodesKeepsWaterBelowTheGround() {
        HydrologySettings settings = settings(config -> {
        });
        int[] brinks = {190, 190, 190, 194, 194, 194, 194};
        for (int edge = 0; edge < brinks.length; edge++) {
            int cliffX = STEP_X - 3 + edge;
            DoubleBinaryOperator cliff = (x, z) -> (x < 2 * CELL ? 140D : x < cliffX ? 120D : 108D) + 0.1D * Math.abs(z - VALLEY_Z);
            ShapedNetwork shaped = shape(settings, network(settings, cliff, 64, 64, VALLEY_THRESHOLD, false));
            for (Reach reach : shaped.reaches()) {
                for (int index = 0; index < reach.xs().length; index++) {
                    double natural = cliff.applyAsDouble(reach.xs()[index], reach.zs()[index]);
                    assertTrue("cliff " + cliffX + " " + reach + " at " + index + " x " + reach.xs()[index] + " grade " + reach.grade()[index]
                            + " natural " + natural, reach.grade()[index] <= natural);
                }
            }
            assertEquals("cliff " + cliffX + " brink midpoint", brinks[edge], brinkMidpoint(shaped), 0.5f);
        }
    }

    @Test
    public void cliffAtAnyStationPhaseKeepsWaterBelowTheGround() {
        HydrologySettings settings = settings(config -> {
        });
        for (int origin = 0; origin < FINE; origin++) {
            for (double edge = STEP_X - 2D; edge <= STEP_X + 2D; edge += 0.5D) {
                double cliffX = edge;
                DoubleBinaryOperator cliff = (x, z) -> (x < 2 * CELL ? 140D : x < cliffX ? 120D : 108D) + 0.1D * Math.abs(z - VALLEY_Z);
                ShapedNetwork shaped = shape(settings, network(settings, cliff, origin, 64, 64, CELL, VALLEY_THRESHOLD, false));
                for (Reach reach : shaped.reaches()) {
                    for (int index = 0; index < reach.xs().length; index++) {
                        double natural = cliff.applyAsDouble(reach.xs()[index], reach.zs()[index]);
                        assertTrue("origin " + origin + " cliff " + cliffX + " " + reach + " at " + index + " x " + reach.xs()[index]
                                + " grade " + reach.grade()[index] + " natural " + natural, reach.grade()[index] <= natural);
                    }
                }
                float brink = brinkMidpoint(shaped);
                assertTrue("origin " + origin + " cliff " + cliffX + " brink midpoint " + brink, brink >= cliffX - 5D && brink <= cliffX);
            }
        }
    }

    @Test
    public void stepsBelowTheWaterfallMinimumKeepTheFullGroundRead() {
        HydrologySettings settings = settings(config -> {
        });
        DoubleBinaryOperator forward = steppedValley(5);
        DoubleBinaryOperator mirrored = (x, z) -> forward.applyAsDouble(504D - x, z);
        float before = STEP_X - firstAtOrBelow(shape(settings, network(settings, forward, 64, 64, VALLEY_THRESHOLD, false)), 113, true);
        float mirroredBefore = firstAtOrBelow(shape(settings, network(settings, mirrored, 64, 64, VALLEY_THRESHOLD, false)), 113, false) - (504 - STEP_X);
        assertTrue("the full read starts the lower level 5.5 before the step, the trimmed read 1.5: " + before, before >= 4f);
        assertEquals("a step below the waterfall minimum reads the same both ways", before, mirroredBefore, 1e-3f);
    }

    @Test
    public void cliffBrinkStaysAtTheEdgeOnEverySeed() {
        for (long seed = 1L; seed <= 24L; seed++) {
            HydrologySettings settings = HydrologySettings.compile(new IrisHydrology(), seed, SEA_LEVEL, MIN_Y, MAX_Y);
            for (int edge = STEP_X - 3; edge <= STEP_X + 3; edge++) {
                int cliffX = edge;
                DoubleBinaryOperator cliff = (x, z) -> (x < 2 * CELL ? 140D : x < cliffX ? 120D : 108D) + 0.1D * Math.abs(z - VALLEY_Z);
                ShapedNetwork shaped = shape(settings, network(settings, cliff, 64, 64, VALLEY_THRESHOLD, false), seed);
                String label = "seed " + seed + " cliff " + cliffX;
                for (Reach reach : shaped.reaches()) {
                    for (int index = 0; index < reach.xs().length; index++) {
                        double natural = cliff.applyAsDouble(reach.xs()[index], reach.zs()[index]);
                        assertTrue(label + " " + reach + " at " + index + " grade " + reach.grade()[index] + " natural " + natural,
                                reach.grade()[index] <= natural);
                    }
                }
                float brink = brinkMidpoint(shaped);
                assertTrue(label + " brink midpoint " + brink, brink >= cliffX - 5 && brink <= cliffX);
                assertTrue(label + " brink midpoint " + brink, cliffX != STEP_X || brink >= STEP_X - 3);
                double tilt = brinkTilt(shaped);
                assertTrue(label + " chord tilt at the fall " + tilt, tilt <= 25D);
            }
        }
    }

    private static double brinkTilt(ShapedNetwork shaped) {
        for (Reach reach : shaped.reaches()) {
            for (int index = 1; index < reach.xs().length; index++) {
                if (reach.xs()[index] >= WINDOW_MIN_X && reach.xs()[index] <= WINDOW_MAX_X
                        && reach.grade()[index - 1] - reach.grade()[index] >= reach.tier().waterfallMinDrop()) {
                    return Math.toDegrees(Math.atan2(Math.abs(reach.zs()[index] - reach.zs()[index - 1]), Math.abs(reach.xs()[index] - reach.xs()[index - 1])));
                }
            }
        }
        throw new AssertionError("no fall in the step window");
    }

    @Test
    public void waterfallFootFlaresWithinTierMax() {
        HydrologySettings open = settings(config -> config.getTiers().forEach(tier -> tier.setHalfWidth(new KList<>(2D, 32D))));
        HydrologySettings capped = settings(config -> config.getTiers().forEach(tier -> tier.setHalfWidth(new KList<>(3D, 4D))));
        for (long seed = 1L; seed <= 24L; seed++) {
            Reach roomy = fallingReach(open, 64, seed);
            int foot = footOf(roomy);
            String label = "seed " + seed + " " + Arrays.toString(roomy.halfWidth()) + ": ";
            float above = roomy.halfWidth()[foot - 1];
            assertEquals(label + "half as wide again at the foot", 1.5f * above, roomy.halfWidth()[foot], 0.05f * above);
            assertFlareFades(label, roomy, foot);
            for (float width : roomy.halfWidth()) {
                assertTrue(label + "within the tier maximum", width <= roomy.tier().maxHalfWidth());
            }

            Reach full = fallingReach(capped, 64, seed);
            int cappedFoot = footOf(full);
            assertTrue("seed " + seed + " the channel has room to flare", full.halfWidth()[cappedFoot - 1] * 1.5f > full.tier().maxHalfWidth());
            assertEquals("seed " + seed + " the flare stops at the tier maximum", full.tier().maxHalfWidth(), full.halfWidth()[cappedFoot], 1e-3f);

            Reach ending = fallingReach(open, 26, seed);
            int last = ending.xs().length - 1;
            int endFoot = footOf(ending);
            float below = ReachShaper.distances(ending.xs(), ending.zs())[last] - ReachShaper.distances(ending.xs(), ending.zs())[endFoot];
            assertTrue("seed " + seed + " the reach ends inside the pool: " + below, below < plungeSpan(ending, endFoot));
            assertEquals("seed " + seed + " the last point keeps its width, which feeds the next reach", ending.tier().halfWidth(ending.catchment()),
                    ending.halfWidth()[last], 1e-3f);
        }
    }

    @Test
    public void plungeFlareSkipsTheEndsOutletZonesAndTheSea() {
        int count = 12;
        float[] distance = new float[count];
        for (int point = 0; point < count; point++) {
            distance[point] = point * 2f;
        }
        int[] grade = new int[count];
        boolean[] noOcean = new boolean[count];
        boolean[] noZone = new boolean[count];
        Arrays.fill(grade, 0, 3, 90);
        Arrays.fill(grade, 3, count, 78);
        ReachStyle[] style = ReachShaper.styles(grade, noOcean, noZone, 6, SEA_LEVEL, 2);
        float[] flare = ReachShaper.plungeFlare(grade, style, noOcean, distance, 0f, 6);
        assertEquals(ReachShaper.PLUNGE_FLARE, flare[3], 0f);
        assertEquals("nothing above the foot", 0f, flare[2], 0f);
        assertTrue("fades through the pool", flare[3] > flare[4] && flare[4] > flare[5] && flare[5] > 0f);
        assertEquals("gone past the pool", 0f, flare[3 + (int) Math.ceil(StepPools.plungeLength(12) / 2f)], 0f);

        assertEquals("the protected outlet does not flare", 0f, ReachShaper.plungeFlare(grade, style, noOcean, distance, 10f, 6)[4], 0f);
        assertTrue("past the protected outlet it does", ReachShaper.plungeFlare(grade, style, noOcean, distance, 7f, 6)[4] > 0f);

        int[] atFirst = new int[count];
        Arrays.fill(atFirst, 1, count, -12);
        atFirst[0] = 0;
        assertEquals("index 0 never flares", 0f, ReachShaper.plungeFlare(atFirst, ReachShaper.styles(atFirst, noOcean, noZone, 6, -40, 2), noOcean, distance, 0f, 6)[0], 0f);
        int[] atLast = new int[count];
        atLast[count - 1] = -12;
        assertEquals("the last index never flares", 0f, ReachShaper.plungeFlare(atLast, ReachShaper.styles(atLast, noOcean, noZone, 6, -40, 2), noOcean, distance, 0f, 6)[count - 1], 0f);

        boolean[] ocean = new boolean[count];
        Arrays.fill(ocean, 3, count, true);
        ReachStyle[] mouth = ReachShaper.styles(grade, ocean, noZone, 6, SEA_LEVEL, 2);
        float[] atSea = ReachShaper.plungeFlare(grade, mouth, ocean, distance, 0f, 6);
        for (int point = 0; point < count; point++) {
            assertEquals("a fall into the sea flares nothing at " + point, 0f, atSea[point], 0f);
        }

        boolean[] estuary = new boolean[count];
        Arrays.fill(estuary, 5, count, true);
        float[] aboveEstuary = ReachShaper.plungeFlare(grade, ReachShaper.styles(grade, estuary, noZone, 6, SEA_LEVEL, 2), estuary, distance, 0f, 6);
        assertTrue("the fall above the estuary flares", aboveEstuary[3] > 0f && aboveEstuary[4] > 0f);
        for (int point = 5; point < count; point++) {
            assertEquals("the flare stops where the sea starts, at " + point, 0f, aboveEstuary[point], 0f);
        }
    }

    @Test
    public void plungeFlareStaysOutOfTheRunningMaximum() {
        HydrologySettings settings = settings(config -> config.getTiers().forEach(tier -> tier.setHalfWidth(new KList<>(2D, 32D))));
        HydrologyTier tier = settings.tiers().get(0);
        int points = 64;
        int foot = 50;
        float[] ground = new float[points];
        Arrays.fill(ground, 0, foot, 90f);
        Arrays.fill(ground, foot, points, 78f);
        ReachDraft draft = draft(tier, ground);
        draft.grade = new int[points];
        Arrays.fill(draft.grade, 0, foot, 90);
        Arrays.fill(draft.grade, foot, points, 78);
        draft.catchments = new float[points];
        Arrays.fill(draft.catchments, 40000f);
        draft.outletZone = new boolean[points];
        draft.style = ReachShaper.styles(draft.grade, draft.ocean, draft.outletZone, tier.waterfallMinDrop(), SEA_LEVEL, 2);
        ReachShaper.widths(draft, 0f, 0f);
        float law = tier.halfWidth(40000f);
        assertEquals("the foot flares", 1.5f * law, draft.halfWidth[foot], 1e-3f);
        assertEquals("the channel's own width is what feeds downstream", law, draft.maxHalfWidth, 1e-3f);
    }

    private static void assertFlareFades(String label, Reach reach, int foot) {
        float[] along = ReachShaper.distances(reach.xs(), reach.zs());
        float span = plungeSpan(reach, foot);
        float channel = reach.halfWidth()[foot - 1];
        for (int point = foot + 1; point < reach.xs().length; point++) {
            float below = along[point] - along[foot];
            if (below >= span) {
                assertTrue(label + "past the pool at " + point, reach.halfWidth()[point] < 1.1f * channel);
                break;
            } else {
                assertTrue(label + "narrows down the pool at " + point, reach.halfWidth()[point] <= reach.halfWidth()[point - 1] + 0.05f);
            }
        }
    }

    private static float plungeSpan(Reach reach, int foot) {
        return StepPools.plungeLength(reach.grade()[foot - 1] - reach.grade()[foot]);
    }

    private static Reach fallingReach(HydrologySettings settings, int cells, long seed) {
        ShapedNetwork shaped = shape(settings, network(settings, steppedValley(12), cells, 64, VALLEY_THRESHOLD, false), seed);
        for (Reach reach : shaped.reaches()) {
            if (footOf(reach) > 0) {
                return reach;
            }
        }
        throw new AssertionError("no fall in " + shaped.reaches());
    }

    private static int footOf(Reach reach) {
        for (int point = 1; point < reach.xs().length; point++) {
            if (reach.grade()[point - 1] - reach.grade()[point] >= reach.tier().waterfallMinDrop()) {
                return point;
            }
        }
        return -1;
    }

    private static float brinkMidpoint(ShapedNetwork shaped) {
        int falls = 0;
        float midpoint = Float.NaN;
        for (Reach reach : shaped.reaches()) {
            for (int index = 1; index < reach.xs().length; index++) {
                if (reach.xs()[index] < WINDOW_MIN_X || reach.xs()[index] > WINDOW_MAX_X) {
                    continue;
                }
                if (reach.grade()[index - 1] - reach.grade()[index] >= reach.tier().waterfallMinDrop()) {
                    falls++;
                    midpoint = (reach.xs()[index - 1] + reach.xs()[index]) / 2f;
                }
            }
        }
        assertEquals("falls in the step window", 1, falls);
        return midpoint;
    }

    @Test
    public void gentlerRunsHoldPoolsMeasuredAlongTheChannel() {
        HydrologyTier tier = settings(config -> {
        }).tiers().get(2);
        float[] ground = new float[48];
        for (int index = 0; index < ground.length; index++) {
            ground[index] = 200f - 2f * index;
        }
        int[] grade = graded(tier, ground);
        int pools = 0;
        int first = 0;
        for (int index = 1; index <= grade.length; index++) {
            if (index == grade.length || grade[index] < grade[first]) {
                pools += STATION * (index - 1 - first) >= 8 ? 1 : 0;
                first = index;
            }
        }
        assertTrue(Arrays.toString(grade) + " pools " + pools, pools >= 3);
    }

    @Test
    public void closeFallsStaySeparateWhenTheLowerLandsOnTheEndLevel() {
        HydrologyTier tier = settings(config -> {
        }).tiers().get(0);
        float[] ground = new float[24];
        for (int index = 0; index < ground.length; index++) {
            ground[index] = index < 10 ? 160f : index < 12 ? 140f : 130f;
        }
        int[] baseline = graded(withSteps(tier, false, 2), ground);
        int[] grade = graded(tier, ground);
        String label = Arrays.toString(baseline) + " grouped " + Arrays.toString(grade);
        assertEquals(label, baseline[10], grade[10]);
        assertEquals(label, baseline[11], grade[11]);
        assertEquals(label, baseline[12], grade[12]);
        assertEquals(label, baseline[23], grade[12]);
    }

    @Test
    public void tallFallsRollOverAtTheBrinkAndKeepEveryFall() {
        HydrologyTier tier = settings(config -> {
        }).tiers().get(0);
        float[] ground = new float[32];
        for (int index = 0; index < ground.length; index++) {
            ground[index] = index < 10 ? 160f : index < 20 ? 140f : 133f;
        }
        int[] baseline = graded(withSteps(tier, false, 2), ground);
        int[] grade = graded(tier, ground);
        String label = Arrays.toString(baseline) + " grouped " + Arrays.toString(grade);
        assertEquals(label, baseline[9] - StepPools.ROLLOVER_DROP, grade[9]);
        assertEquals(label, baseline[0], grade[0]);
        assertEquals(label, baseline[10], grade[10]);
        assertEquals(label, baseline[20], grade[20]);
        assertEquals(label, baseline[19], grade[19]);
    }

    @Test
    public void stepPoolsNeverMoveDropsIntoPondOutletZones() {
        DoubleBinaryOperator terrain = (x, z) -> (x <= 344D ? 150D - 0.05D * x : 150D - 0.05D * 344D - 0.5D * (x - 344D))
                + 0.1D * Math.abs(z - VALLEY_Z);
        HydrologySettings grouping = settings(config -> {
        });
        HydrologySettings ungrouped = settings(ReachShaperFixtures::ungrouped);
        Network open = network(grouping, terrain, 64, 64, VALLEY_THRESHOLD, false);
        int level = (int) Math.floor(terrain.applyAsDouble(340, VALLEY_Z)) + 1;
        Pond drained = new Pond(11L, PondKind.NATURAL, level, level - 3, 288, VALLEY_Z, level + 1f, rectangle(300, VALLEY_Z - 12, 11, 7),
                0L, 0, "water", 320, VALLEY_Z);
        Network network = new Network(open.grid(), open.receivers(), open.accumulation(), open.channels(), List.of(drained), open.fine());
        ShapedNetwork grouped = shape(grouping, network);
        ShapedNetwork plain = shape(ungrouped, network);
        Reach outlet = byId(grouped.reaches()).get(grouped.ponds().get(0).outletReachId());
        Reach baseline = byId(plain.reaches()).get(plain.ponds().get(0).outletReachId());
        assertNotNull(outlet);
        assertNotNull(baseline);
        assertTrue(Arrays.equals(baseline.xs(), outlet.xs()) && Arrays.equals(baseline.zs(), outlet.zs()));
        String label = Arrays.toString(baseline.grade()) + " grouped " + Arrays.toString(outlet.grade());
        float protectedStart = Math.max(ReachShaper.OUTLET_LENGTH, 2f * (outlet.halfWidth()[0] + 1f));
        float along = 0f;
        boolean zone = true;
        int lowered = 0;
        for (int point = 0; point < outlet.grade().length; point++) {
            if (point > 0) {
                along += (float) Math.hypot(outlet.xs()[point] - outlet.xs()[point - 1], outlet.zs()[point] - outlet.zs()[point - 1]);
            }
            zone = zone && (along <= protectedStart || baseline.style()[point] == ReachStyle.POND_OUTLET);
            if (zone) {
                assertEquals(label + " inside the outlet zone at " + point, baseline.grade()[point], outlet.grade()[point]);
            } else {
                assertTrue(label + " above the ungrouped grade at " + point, outlet.grade()[point] <= baseline.grade()[point]);
                lowered += outlet.grade()[point] < baseline.grade()[point] ? 1 : 0;
            }
        }
        assertTrue(label + " grouped below the outlet zone", lowered > 0);
        List<Pond> groupedPonds = PondChannelSettlement.settle(WINDOW, grouped, SEED, SEA_LEVEL).ponds();
        List<Pond> plainPonds = PondChannelSettlement.settle(WINDOW, plain, SEED, SEA_LEVEL).ponds();
        assertEquals(plainPonds.size(), groupedPonds.size());
        for (int pond = 0; pond < plainPonds.size(); pond++) {
            assertEquals("pond " + pond, plainPonds.get(pond).level(), groupedPonds.get(pond).level());
        }
        assertEquals(level, groupedPonds.get(0).level());
    }

    @Test
    public void heldLipStepThatShowsAsTwoBlocksIsACascade() {
        int[] grade = {76, 76, 76, 75, 75};
        boolean[] ocean = new boolean[grade.length];
        boolean[] held = {true, true, true, false, false};
        assertEquals("a one-block step off a held lip that the even head snap shows as two blocks",
                List.of(ReachStyle.POND_OUTLET, ReachStyle.POND_OUTLET, ReachStyle.POND_OUTLET, ReachStyle.CASCADE, ReachStyle.RUN),
                List.of(ReachShaper.styles(grade, ocean, held, 6, SEA_LEVEL, 2)));
        assertEquals("the same step hidden by the head snap", ReachStyle.RIFFLE, ReachShaper.styles(grade, ocean, held, 6, SEA_LEVEL + 1, 2)[3]);
        assertEquals("a one-block step that leaves no held lip", ReachStyle.RIFFLE,
                ReachShaper.styles(grade, ocean, new boolean[grade.length], 6, SEA_LEVEL, 2)[3]);
        int[] zoned = {78, 78, 77, 77, 77};
        boolean[] zone = {true, true, true, true, false};
        assertEquals("a one-block step inside an outlet zone that the head snap shows as two blocks",
                List.of(ReachStyle.POND_OUTLET, ReachStyle.POND_OUTLET, ReachStyle.CASCADE, ReachStyle.POND_OUTLET, ReachStyle.RUN),
                List.of(ReachShaper.styles(zoned, ocean, zone, 6, SEA_LEVEL, 2)));
        assertEquals("the same step inside the zone hidden by the head snap", ReachStyle.POND_OUTLET,
                ReachShaper.styles(zoned, ocean, zone, 6, SEA_LEVEL + 1, 2)[2]);
    }

    private static HydrologyTier withSteps(HydrologyTier tier, boolean cascades, int waterfallMinDrop) {
        return new HydrologyTier(tier.name(), tier.minCatchment(), tier.minHalfWidth(), tier.maxHalfWidth(), tier.widthFactor(), tier.depthRatio(),
                tier.inset(), cascades, waterfallMinDrop, 2, tier.bankBand(), tier.bankStyle(), tier.estuary(), tier.delta(), tier.materials(),
                tier.fluid(), tier.decorators());
    }
}
