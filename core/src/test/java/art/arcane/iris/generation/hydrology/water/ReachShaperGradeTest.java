package art.arcane.iris.generation.hydrology.water;

import art.arcane.iris.generation.hydrology.grid.DemGrid;
import art.arcane.iris.generation.hydrology.grid.HeightLattice;
import art.arcane.iris.generation.hydrology.plan.HydrologySettings;
import art.arcane.iris.generation.hydrology.water.ReachShaperFixtures.Network;
import art.arcane.iris.generation.hydrology.water.ReachShaperFixtures.Terrain;
import art.arcane.iris.testsupport.SeaCells;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.BitSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.function.DoubleBinaryOperator;

import static art.arcane.iris.generation.hydrology.water.ReachShaperFixtures.CELL;
import static art.arcane.iris.generation.hydrology.water.ReachShaperFixtures.FINE;
import static art.arcane.iris.generation.hydrology.water.ReachShaperFixtures.SEA_LEVEL;
import static art.arcane.iris.generation.hydrology.water.ReachShaperFixtures.SEED;
import static art.arcane.iris.generation.hydrology.water.ReachShaperFixtures.VALLEY_Z;
import static art.arcane.iris.generation.hydrology.water.ReachShaperFixtures.WINDOW;
import static art.arcane.iris.generation.hydrology.water.ReachShaperFixtures.assertNoFold;
import static art.arcane.iris.generation.hydrology.water.ReachShaperFixtures.assertWaterNeverFlowsUphillIntoAPond;
import static art.arcane.iris.generation.hydrology.water.ReachShaperFixtures.byId;
import static art.arcane.iris.generation.hydrology.water.ReachShaperFixtures.draft;
import static art.arcane.iris.generation.hydrology.water.ReachShaperFixtures.feeders;
import static art.arcane.iris.generation.hydrology.water.ReachShaperFixtures.fractal;
import static art.arcane.iris.generation.hydrology.water.ReachShaperFixtures.incoming;
import static art.arcane.iris.generation.hydrology.water.ReachShaperFixtures.minimum;
import static art.arcane.iris.generation.hydrology.water.ReachShaperFixtures.network;
import static art.arcane.iris.generation.hydrology.water.ReachShaperFixtures.noCascades;
import static art.arcane.iris.generation.hydrology.water.ReachShaperFixtures.noPonds;
import static art.arcane.iris.generation.hydrology.water.ReachShaperFixtures.settings;
import static art.arcane.iris.generation.hydrology.water.ReachShaperFixtures.shape;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

public class ReachShaperGradeTest {
    private static final int HANGING_X = 256;

    @Test
    public void gradeNeverRisesDownstream() {
        Random random = new Random(SEED);
        HydrologySettings cascading = settings(config -> {
        });
        HydrologySettings spreading = settings(ReachShaperFixtures::noCascades);
        int[] totals = new int[6];
        int cascadingSteps = 0;
        int spreadSteps = 0;
        for (int trial = 0; trial < 200; trial++) {
            Network network = network(cascading, randomTerrain(random), 40, 40, 2000f, trial % 4 == 0);
            ShapedNetwork stepped = shape(cascading, network);
            ShapedNetwork spread = shape(spreading, network);
            assertNetworkInvariants("trial " + trial, stepped, totals);
            assertNetworkInvariants("trial " + trial + " spread", spread, totals);
            Map<Long, Reach> steppedById = byId(stepped.reaches());
            for (Reach reach : spread.reaches()) {
                Reach twin = steppedById.get(reach.id());
                assertNotNull(twin);
                int fall = reach.tier().waterfallMinDrop();
                int junction = twin.downstreamId() == 0L ? Integer.MIN_VALUE : twin.grade()[twin.grade().length - 1];
                assertTrue("trial " + trial + " " + reach + " gained a waterfall against " + Arrays.toString(twin.grade()),
                        dropsAbove(reach, junction, fall, Integer.MAX_VALUE) <= dropsAbove(twin, Integer.MIN_VALUE, fall, Integer.MAX_VALUE));
                spreadSteps += dropsAbove(reach, junction, 2, Integer.MAX_VALUE);
                cascadingSteps += dropsAbove(twin, junction, 2, Integer.MAX_VALUE);
            }
        }
        assertTrue("reaches " + totals[0], totals[0] > 4000);
        assertTrue("drops " + totals[1], totals[1] > 4000);
        assertTrue("links " + totals[2], totals[2] > 1000);
        assertTrue("mouth points " + totals[3], totals[3] > 100);
        assertTrue("pond outlets " + totals[4], totals[4] > 40);
        assertTrue("visible drops spread " + spreadSteps + " kept " + cascadingSteps, 11 * spreadSteps < 10 * cascadingSteps);
    }

    @Test
    public void confluenceEndpointsAreExact() {
        HydrologySettings settings = settings(config -> {
        });
        Network network = network(settings, fractal(SEED), 64, 64, 2000f, false);
        ShapedNetwork shaped = shape(settings, network);
        Map<Long, Reach> byId = byId(shaped.reaches());
        Map<Long, Integer> incoming = new HashMap<>();
        for (Reach reach : shaped.reaches()) {
            if (reach.downstreamId() == 0L) {
                continue;
            }
            Reach downstream = byId.get(reach.downstreamId());
            assertNotNull(downstream);
            int last = reach.xs().length - 1;
            assertEquals(Float.floatToIntBits(downstream.xs()[0]), Float.floatToIntBits(reach.xs()[last]));
            assertEquals(Float.floatToIntBits(downstream.zs()[0]), Float.floatToIntBits(reach.zs()[last]));
            assertEquals(reach + " into " + downstream, downstream.grade()[0], reach.grade()[last]);
            assertEquals(downstream.xs()[0], (float) Math.round(downstream.xs()[0]), 0f);
            assertEquals(0, Math.floorMod(Math.round(downstream.xs()[0]), CELL));
            assertEquals(0, Math.floorMod(Math.round(downstream.zs()[0]), CELL));
            incoming.merge(downstream.id(), 1, Integer::sum);
        }
        int confluences = 0;
        for (int count : incoming.values()) {
            confluences += count >= 2 ? 1 : 0;
        }
        assertTrue("links " + incoming.size(), incoming.size() >= 10);
        assertTrue("confluences " + confluences, confluences >= 3);
    }

    @Test
    public void feedersMeetTheConfluenceLevelWhereverTheyTouchTheReceivingWater() {
        HydrologySettings settings = settings(config -> {
        });
        int confluences = 0;
        int pooled = 0;
        int inside = 0;
        int falls = 0;
        for (long seed : new long[]{SEED, SEED + 5L, SEED + 9L}) {
            ShapedNetwork shaped = shape(settings, network(settings, fractal(seed), 64, 64, 2000f, false));
            Map<Long, Reach> byId = byId(shaped.reaches());
            Map<Long, List<Reach>> feeders = feeders(shaped.reaches());
            int joins = 0;
            for (Map.Entry<Long, List<Reach>> entry : feeders.entrySet()) {
                Reach downstream = byId.get(entry.getKey());
                List<Reach> siblings = entry.getValue();
                joins += siblings.size() >= 2 ? 1 : 0;
                for (Reach feeder : siblings) {
                    List<ConfluenceGrader.Footprint> receiving = receiving(downstream, siblings, feeder);
                    int level = downstream.grade()[0];
                    for (int point = feeder.xs().length - 1; point >= 0; point--) {
                        double clearance = clearance(receiving, feeder.xs()[point], feeder.zs()[point]);
                        if (clearance > feeder.halfWidth()[point] + 1f) {
                            break;
                        }
                        String at = "seed " + seed + " " + feeder + " into " + downstream + " at point " + point + " with clearance " + clearance;
                        int grade = feeder.grade()[point];
                        boolean heldStart = point == 0 && feeders.containsKey(feeder.id());
                        if (grade != level && (heldStart || clearance > 0D && grade - level > ConfluenceGrader.MARGIN_LOWERING)) {
                            ReachStyle style = feeder.style()[point + 1];
                            assertTrue(at + " stands " + (grade - level) + " above the junction and drops into it as " + style,
                                    style == ReachStyle.CASCADE || style == ReachStyle.WATERFALL);
                            falls++;
                            break;
                        }
                        assertEquals(at, level, grade);
                        pooled++;
                        inside += clearance <= 0D ? 1 : 0;
                    }
                }
            }
            assertTrue("seed " + seed + " confluences " + joins, joins >= 3);
            confluences += joins;
        }
        assertTrue("pooled points " + pooled + " at " + confluences + " confluences", pooled > 3 * confluences);
        assertTrue("pooled points inside the receiving channel " + inside + " at " + confluences + " confluences", inside > 3 * confluences);
        assertTrue("falls into the junction from beside the bank or a held start " + falls, falls > 0);
    }

    @Test
    public void hangingTributaryFallsAtTheReceivingBank() {
        HydrologySettings settings = settings(config -> {
        });
        ShapedNetwork shaped = shape(settings, network(settings, hangingValley(), 64, 64, 2000f, false));
        Map<Long, Reach> byId = byId(shaped.reaches());
        List<Reach> hanging = new ArrayList<>();
        for (Reach reach : shaped.reaches()) {
            if (reach.downstreamId() != 0L && Math.abs(reach.xs()[0] - HANGING_X) <= 32f && reach.zs()[0] < VALLEY_Z - 64f) {
                hanging.add(reach);
            }
        }
        assertEquals("tributaries draining the plateau " + hanging, 1, hanging.size());
        Reach tributary = hanging.get(0);
        Reach downstream = byId.get(tributary.downstreamId());
        assertEquals(tributary.toString(), settings.tiers().get(0), tributary.tier());
        assertEquals(downstream.toString(), settings.tiers().get(1), downstream.tier());
        ConfluenceGrader.Footprint receiving = footprint(downstream);
        int waterfalls = 0;
        for (int point = 0; point < tributary.xs().length; point++) {
            if (tributary.style()[point] == ReachStyle.WATERFALL) {
                waterfalls++;
                double edge = ConfluenceGrader.edgeDistance(receiving, tributary.xs()[point - 1], tributary.zs()[point - 1]);
                assertTrue(tributary + " brink before point " + point + " is inside the receiving channel, " + edge + " from its edge", edge > 0D);
            }
        }
        assertEquals(tributary + " waterfalls", 1, waterfalls);
        int inside = 0;
        for (int point = 0; point < tributary.xs().length; point++) {
            if (ConfluenceGrader.edgeDistance(receiving, tributary.xs()[point], tributary.zs()[point]) <= 0D) {
                inside++;
                assertEquals(tributary + " water inside the receiving channel at point " + point, downstream.grade()[0], tributary.grade()[point]);
            }
        }
        assertTrue(tributary + " points inside the receiving channel " + inside, inside > 0);
    }

    @Test
    public void spreadLowersJunctionStarts() {
        HydrologyTier tier = settings(ReachShaperFixtures::noCascades).tiers().get(0);
        ReachDraft left = draft(tier, 11f, 11f, 11f);
        ReachDraft right = draft(tier, 11f, 11f, 11f);
        ReachDraft trunk = draft(tier, 11f, 8f, 8f, 8f, 8f);
        left.downstream = 2;
        right.downstream = 2;
        trunk.incoming = new int[]{0, 1};
        ReachGrader.grade(List.of(left, right, trunk), new int[]{0, 1, 2}, 0, 6, noPonds(3), SEED);
        for (ReachDraft draft : List.of(left, right, trunk)) {
            for (int index = 1; index < draft.grade.length; index++) {
                int drop = draft.grade[index - 1] - draft.grade[index];
                assertTrue(Arrays.toString(draft.grade), drop == 0 || drop == 1);
            }
        }
        assertEquals(trunk.grade[0], left.last());
        assertEquals(trunk.grade[0], right.last());
        assertEquals(7, trunk.grade[1]);
    }

    @Test
    public void chainedPondsFallStrictlyExceptWhereBothSitAtTheSea() {
        HydrologyTier tier = settings(config -> {
        }).tiers().get(0);
        for (int upper : new int[]{SEA_LEVEL, SEA_LEVEL + 10}) {
            ReachDraft link = draft(tier, upper + 3f, upper + 3f, upper + 3f);
            int[] levels = ReachGrader.grade(List.of(link), new int[]{0}, SEA_LEVEL, 6,
                    new ReachGrader.PondChain(new int[]{upper, upper}, new boolean[2], new int[]{1}, new int[]{0, -1}), SEED);
            assertEquals(upper, levels[0]);
            assertEquals("pond fed by a pond at " + upper, upper == SEA_LEVEL ? SEA_LEVEL : upper - 1, levels[1]);
        }
    }

    @Test
    public void spreadNeverCreatesWaterfalls() {
        HydrologyTier tier = settings(ReachShaperFixtures::noCascades).tiers().get(0);
        float[] ground = new float[24];
        for (int index = 0; index < ground.length; index++) {
            ground[index] = 100f - 2f * index;
        }
        ReachDraft steep = draft(tier, ground);
        ReachGrader.grade(List.of(steep), new int[]{0}, 0, 6, noPonds(1), SEED);
        int[] grade = steep.grade;
        for (int index = 1; index < grade.length; index++) {
            int drop = grade[index - 1] - grade[index];
            assertTrue(Arrays.toString(grade), drop >= 0 && drop < tier.waterfallMinDrop());
        }
        assertTrue(Arrays.toString(grade), grade[0] > (int) ground[0] - tier.inset() - tier.waterfallMinDrop());
        assertEquals((int) ground[ground.length - 1] - tier.inset(), grade[grade.length - 1]);
    }

    @Test
    public void gradingDoesNotNeedDescendingHeights() {
        HydrologySettings settings = settings(config -> {
        });
        int width = 64;
        int depth = 8;
        int row = 4;
        int junction = 40;
        DemGrid flat = new DemGrid(0, 0, CELL, width, depth);
        Arrays.fill(flat.values(), 100f);
        int[] receivers = new int[width * depth];
        float[] accumulation = new float[width * depth];
        Arrays.fill(receivers, -1);
        BitSet channels = new BitSet(width * depth);
        for (int i = 0; i < width; i++) {
            int cell = flat.index(i, row);
            receivers[cell] = i == 0 ? -1 : flat.index(i - 1, row);
            accumulation[cell] = (width - i) * 1000f + (i <= junction ? 4000f : 0f);
            channels.set(cell);
        }
        for (int j = 0; j < row; j++) {
            int cell = flat.index(junction, j);
            receivers[cell] = flat.index(junction, j + 1);
            accumulation[cell] = (j + 1) * 1000f;
            channels.set(cell);
        }
        HeightLattice fine = new HeightLattice(new Terrain((x, z) -> 100D), FINE, false, 1 << 16);
        ShapedNetwork shaped = new ReachShaper(settings).shape(WINDOW, flat, receivers, accumulation, channels,
                SeaCells.atOrBelow(flat, SEA_LEVEL), List.of(), fine, SEED);
        Map<Long, Reach> byId = byId(shaped.reaches());
        int links = 0;
        for (Reach reach : shaped.reaches()) {
            if (reach.downstreamId() != 0L) {
                links++;
                Reach downstream = byId.get(reach.downstreamId());
                assertEquals(downstream.grade()[0], reach.grade()[reach.grade().length - 1]);
            }
        }
        assertTrue("links " + links, links >= 2);
        assertEquals(1, incoming(shaped.reaches()).values().stream().filter(count -> count == 2).count());
    }

    private static void assertNetworkInvariants(String label, ShapedNetwork shaped, int[] totals) {
        Map<Long, Reach> byId = byId(shaped.reaches());
        for (Reach reach : shaped.reaches()) {
            totals[0]++;
            assertNoFold(label, reach);
            int[] grade = reach.grade();
            for (int index = 1; index < grade.length; index++) {
                assertTrue(label + " " + reach + " rises at " + index, grade[index] <= grade[index - 1]);
                totals[1] += grade[index] < grade[index - 1] ? 1 : 0;
            }
            for (int index = 0; index < grade.length; index++) {
                if (reach.style()[index] == ReachStyle.MOUTH) {
                    totals[3]++;
                    assertEquals(label + " " + reach, SEA_LEVEL, grade[index]);
                }
            }
            if (reach.downstreamId() != 0L) {
                totals[2]++;
                Reach downstream = byId.get(reach.downstreamId());
                assertNotNull(label + " " + reach, downstream);
                assertTrue(label + " " + reach + " into " + downstream, downstream.grade()[0] <= grade[grade.length - 1]);
            }
        }
        assertWaterNeverFlowsUphillIntoAPond(label, shaped);
        for (Pond pond : shaped.ponds()) {
            if (pond.outletReachId() != 0L) {
                totals[4]++;
                Reach outlet = byId.get(pond.outletReachId());
                assertNotNull(label + " pond " + pond.id(), outlet);
                assertTrue(label + " pond " + pond.level() + " outlet " + outlet.grade()[0], outlet.grade()[0] <= pond.level());
            }
        }
    }

    private static int dropsAbove(Reach reach, int floor, int minimum, int limit) {
        int[] grade = reach.grade();
        int count = 0;
        for (int index = 1; index < grade.length; index++) {
            int drop = grade[index - 1] - grade[index];
            count += drop >= minimum && drop < limit && grade[index] > floor ? 1 : 0;
        }
        return count;
    }

    private static DoubleBinaryOperator hangingValley() {
        return (x, z) -> {
            double ground = 150D - 0.05D * x + 0.1D * Math.abs(z - VALLEY_Z);
            double across = Math.abs(x - HANGING_X);
            return z < VALLEY_Z - 2 && across <= 32D ? ground + 20D + 0.25D * across : ground;
        };
    }

    private static DoubleBinaryOperator randomTerrain(Random random) {
        double base = 50D + random.nextDouble() * 90D;
        double tiltX = (random.nextDouble() - 0.5D) * 0.4D;
        double tiltZ = (random.nextDouble() - 0.5D) * 0.4D;
        int waves = 4;
        double[] amplitude = new double[waves];
        double[] frequencyX = new double[waves];
        double[] frequencyZ = new double[waves];
        double[] phase = new double[waves];
        for (int wave = 0; wave < waves; wave++) {
            double length = 60D + random.nextDouble() * 240D;
            double angle = random.nextDouble() * 2D * Math.PI;
            amplitude[wave] = 4D + random.nextDouble() * 24D;
            frequencyX[wave] = 2D * Math.PI / length * Math.cos(angle);
            frequencyZ[wave] = 2D * Math.PI / length * Math.sin(angle);
            phase[wave] = random.nextDouble() * 2D * Math.PI;
        }
        double terrace = random.nextBoolean() ? 0D : 2D + random.nextInt(7);
        return (x, z) -> {
            double height = base + tiltX * x + tiltZ * z;
            for (int wave = 0; wave < waves; wave++) {
                height += amplitude[wave] * Math.sin(frequencyX[wave] * x + frequencyZ[wave] * z + phase[wave]);
            }
            if (terrace > 0D) {
                double step = Math.floor(height / terrace) * terrace;
                height = step + 0.2D * (height - step);
            }
            return height;
        };
    }

    private static List<ConfluenceGrader.Footprint> receiving(Reach downstream, List<Reach> siblings, Reach feeder) {
        List<ConfluenceGrader.Footprint> receiving = new ArrayList<>(siblings.size());
        receiving.add(footprint(downstream));
        for (Reach sibling : siblings) {
            if (sibling != feeder) {
                receiving.add(footprint(sibling));
            }
        }
        return receiving;
    }

    private static ConfluenceGrader.Footprint footprint(Reach reach) {
        return new ConfluenceGrader.Footprint(reach.xs(), reach.zs(), reach.halfWidth());
    }

    private static double clearance(List<ConfluenceGrader.Footprint> receiving, float x, float z) {
        double clearance = Double.POSITIVE_INFINITY;
        for (ConfluenceGrader.Footprint channel : receiving) {
            clearance = Math.min(clearance, ConfluenceGrader.edgeDistance(channel, x, z));
        }
        return clearance;
    }
}
