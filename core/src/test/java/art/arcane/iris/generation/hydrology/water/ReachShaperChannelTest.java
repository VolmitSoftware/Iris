package art.arcane.iris.generation.hydrology.water;

import art.arcane.iris.generation.hydrology.grid.ChannelHeads;
import art.arcane.iris.generation.hydrology.grid.HydrologySampleBuffer;
import art.arcane.iris.generation.hydrology.plan.HydrologySettings;
import art.arcane.iris.generation.hydrology.water.ReachShaperFixtures.Network;
import art.arcane.iris.testsupport.SeaCells;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.BitSet;
import java.util.List;
import java.util.Map;
import java.util.function.DoubleBinaryOperator;

import static art.arcane.iris.generation.hydrology.water.ReachShaperFixtures.CELL;
import static art.arcane.iris.generation.hydrology.water.ReachShaperFixtures.SEA_LEVEL;
import static art.arcane.iris.generation.hydrology.water.ReachShaperFixtures.SEED;
import static art.arcane.iris.generation.hydrology.water.ReachShaperFixtures.STATION;
import static art.arcane.iris.generation.hydrology.water.ReachShaperFixtures.STEP_X;
import static art.arcane.iris.generation.hydrology.water.ReachShaperFixtures.VALLEY_THRESHOLD;
import static art.arcane.iris.generation.hydrology.water.ReachShaperFixtures.VALLEY_Z;
import static art.arcane.iris.generation.hydrology.water.ReachShaperFixtures.assertNoFold;
import static art.arcane.iris.generation.hydrology.water.ReachShaperFixtures.byId;
import static art.arcane.iris.generation.hydrology.water.ReachShaperFixtures.ends;
import static art.arcane.iris.generation.hydrology.water.ReachShaperFixtures.firstAtOrBelow;
import static art.arcane.iris.generation.hydrology.water.ReachShaperFixtures.fractal;
import static art.arcane.iris.generation.hydrology.water.ReachShaperFixtures.lerp;
import static art.arcane.iris.generation.hydrology.water.ReachShaperFixtures.maximum;
import static art.arcane.iris.generation.hydrology.water.ReachShaperFixtures.minimum;
import static art.arcane.iris.generation.hydrology.water.ReachShaperFixtures.network;
import static art.arcane.iris.generation.hydrology.water.ReachShaperFixtures.offset;
import static art.arcane.iris.generation.hydrology.water.ReachShaperFixtures.settings;
import static art.arcane.iris.generation.hydrology.water.ReachShaperFixtures.shape;
import static art.arcane.iris.generation.hydrology.water.ReachShaperFixtures.steppedValley;
import static art.arcane.iris.generation.hydrology.water.ReachShaperFixtures.turn;
import static art.arcane.iris.generation.hydrology.water.ReachShaperFixtures.valueNoise;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

public class ReachShaperChannelTest {
    @Test
    public void steepPlanarChannelsCurveWithoutLongStraightRunsOrKinks() {
        HydrologySettings settings = settings(config -> {
        });
        double east = Math.cos(Math.toRadians(30D));
        double south = Math.sin(Math.toRadians(30D));
        DoubleBinaryOperator terrain = (x, z) -> 300D - 0.6D * (x * east + z * south) + 1.5D * valueNoise(SEED, x / 24D, z / 24D);
        ShapedNetwork shaped = shape(settings, network(settings, terrain, 64, 64, 2000f, false));
        int measured = 0;
        double longestRun = 0D;
        double sharpest = 0D;
        for (Reach reach : shaped.reaches()) {
            assertNoFold("steep", reach);
            for (int index = 0; index < reach.xs().length; index++) {
                double natural = Math.max(SEA_LEVEL, terrain.applyAsDouble(reach.xs()[index], reach.zs()[index]));
                assertTrue(reach + " at " + index + " grade " + reach.grade()[index] + " natural " + natural, reach.grade()[index] <= natural);
            }
            float[] distance = ReachShaper.distances(reach.xs(), reach.zs());
            if (distance[distance.length - 1] < 64f) {
                continue;
            }
            measured++;
            double[] turns = turnsPerStation(reach, distance, 2 * STATION);
            double run = 0D;
            for (double turn : turns) {
                sharpest = Math.max(sharpest, turn);
                run = turn < 1.5D ? run + STATION : 0D;
                longestRun = Math.max(longestRun, run);
            }
        }
        String metric = "reaches " + measured + " longest straight run " + longestRun + " sharpest turn " + sharpest;
        assertTrue(metric, measured >= 5);
        assertTrue(metric, longestRun <= 40D);
        assertTrue(metric, sharpest <= 30D);
    }

    private static double[] turnsPerStation(Reach reach, float[] distance, float excluded) {
        double length = distance[distance.length - 1] - 2D * excluded;
        int stations = (int) Math.floor(length / STATION) + 1;
        double[] x = new double[stations];
        double[] z = new double[stations];
        int segment = 0;
        for (int station = 0; station < stations; station++) {
            double along = excluded + station * (double) STATION;
            while (segment < distance.length - 2 && distance[segment + 1] < along) {
                segment++;
            }
            double t = (along - distance[segment]) / Math.max(1e-6D, distance[segment + 1] - distance[segment]);
            x[station] = lerp(reach.xs()[segment], reach.xs()[segment + 1], t);
            z[station] = lerp(reach.zs()[segment], reach.zs()[segment + 1], t);
        }
        double[] turns = new double[Math.max(0, stations - 2)];
        for (int station = 0; station < turns.length; station++) {
            double first = Math.atan2(z[station + 1] - z[station], x[station + 1] - x[station]);
            double second = Math.atan2(z[station + 2] - z[station + 1], x[station + 2] - x[station + 1]);
            turns[station] = Math.abs(Math.toDegrees(Math.IEEEremainder(second - first, 2D * Math.PI)));
        }
        return turns;
    }

    @Test
    public void shapeIsTranslationInvariant() {
        HydrologySettings settings = settings(config -> {
        });
        int shift = 512;
        DoubleBinaryOperator eastward = (x, z) -> 240D - 0.3D * z + 16D * Math.abs(Math.sin(Math.PI * (x + 12D * Math.sin(z / 40D)) / 64D));
        DoubleBinaryOperator southward = (x, z) -> eastward.applyAsDouble(z, x);
        assertInteriorReachesIgnoreTheGridOrigin(shape(settings, network(settings, eastward, 0, 0, 128, 64, CELL, 1200f, false)),
                shape(settings, network(settings, eastward, shift, 0, 128, 64, CELL, 1200f, false)), true);
        assertInteriorReachesIgnoreTheGridOrigin(shape(settings, network(settings, southward, 0, 0, 64, 128, CELL, 1200f, false)),
                shape(settings, network(settings, southward, 0, shift, 64, 128, CELL, 1200f, false)), false);

        DoubleBinaryOperator moved = (x, z) -> eastward.applyAsDouble(x - shift, z - shift);
        List<Reach> here = shape(settings, network(settings, eastward, 0, 0, 64, 64, CELL, 1200f, false)).reaches();
        List<Reach> there = shape(settings, network(settings, moved, shift, shift, 64, 64, CELL, 1200f, false)).reaches();
        assertEquals(here.size(), there.size());
        assertEquals(reachEnds(here, 0), reachEnds(there, shift));
        int bends = 0;
        for (int index = 0; index < here.size(); index++) {
            bends += Arrays.equals(here.get(index).zs(), offset(there.get(index).zs(), -shift)) ? 0 : 1;
        }
        assertTrue("meander phases are keyed on world position, reaches that moved " + bends + " of " + here.size(), 2 * bends > here.size());
    }

    private static void assertInteriorReachesIgnoreTheGridOrigin(ShapedNetwork first, ShapedNetwork second, boolean acrossX) {
        Map<Long, Reach> others = byId(second.reaches());
        int compared = 0;
        for (Reach reach : first.reaches()) {
            float[] across = acrossX ? reach.xs() : reach.zs();
            if (minimum(across) >= 576f && maximum(across) <= 960f) {
                assertEquals(reach, others.get(reach.id()));
                compared++;
            }
        }
        assertTrue("reaches compared " + compared, compared >= 5);
    }

    private static List<String> reachEnds(List<Reach> reaches, int shift) {
        List<String> ends = new ArrayList<>();
        for (Reach reach : reaches) {
            int last = reach.xs().length - 1;
            ends.add((reach.xs()[0] - shift) + "," + (reach.zs()[0] - shift) + " to " + (reach.xs()[last] - shift) + "," + (reach.zs()[last] - shift));
        }
        return ends;
    }

    @Test
    public void gorgeCutWhenRidgeMissedByGrid() {
        HydrologySettings settings = settings(config -> {
        });
        int ridgeX = 196;
        DoubleBinaryOperator terrain = (x, z) -> 150D - 0.05D * x + 0.1D * Math.abs(z - VALLEY_Z) + (x >= ridgeX - 3 && x <= ridgeX + 3 ? 15D : 0D);
        Network network = network(settings, terrain, 64, 64, VALLEY_THRESHOLD, false);
        for (int i = ridgeX / CELL; i <= ridgeX / CELL + 1; i++) {
            assertTrue(network.grid().get(i, VALLEY_Z / CELL) < terrain.applyAsDouble(ridgeX, VALLEY_Z) - 10D);
        }
        ShapedNetwork shaped = shape(settings, network);
        int crossings = 0;
        for (Reach reach : shaped.reaches()) {
            int last = reach.xs().length - 1;
            assertFalse(reach + " ends at the ridge", Math.abs(reach.xs()[last] - ridgeX) < 2 * CELL && Math.abs(reach.zs()[last] - VALLEY_Z) < 2 * CELL);
            for (int index = 1; index <= last; index++) {
                if (reach.xs()[index - 1] < ridgeX && reach.xs()[index] >= ridgeX) {
                    crossings++;
                    float gap = (float) Math.hypot(reach.xs()[index] - reach.xs()[index - 1], reach.zs()[index] - reach.zs()[index - 1]);
                    assertTrue(reach + " gap " + gap, gap <= 2f);
                    double ridge = terrain.applyAsDouble(ridgeX, reach.zs()[index]);
                    assertTrue(reach + " grade " + reach.grade()[index] + " ridge " + ridge, reach.grade()[index] < ridge - 10D);
                    double upstream = terrain.applyAsDouble(ridgeX - 2 * CELL, VALLEY_Z);
                    assertTrue(reach + " grade " + reach.grade()[index] + " upstream ground " + upstream,
                            reach.grade()[index] >= upstream - reach.tier().inset() - 2D);
                }
            }
            for (int index = 1; index <= last; index++) {
                float gap = (float) Math.hypot(reach.xs()[index] - reach.xs()[index - 1], reach.zs()[index] - reach.zs()[index - 1]);
                assertTrue(reach + " gap " + gap + " at " + index, gap <= 3f);
            }
        }
        assertEquals(1, crossings);
    }

    @Test
    public void stationsDoNotDependOnWhereTheWalkStarts() {
        HydrologySettings settings = settings(config -> {
        });
        DoubleBinaryOperator terrain = (x, z) -> 150D - 0.04D * x + 0.1D * Math.abs(z - 128D);
        ShapedNetwork whole = shape(settings, network(settings, terrain, 0, 160, 32, CELL, VALLEY_THRESHOLD, false));
        ShapedNetwork clipped = shape(settings, network(settings, terrain, 296, 123, 32, CELL, VALLEY_THRESHOLD, false));
        List<Long> wholeIds = splitsBeyond(whole, 600f);
        List<Long> clippedIds = splitsBeyond(clipped, 600f);
        assertTrue("reaches beyond x=600 " + wholeIds.size(), wholeIds.size() >= 2);
        assertEquals(wholeIds, clippedIds);
    }

    @Test
    public void groundReadIsSymmetricAroundThePoint() {
        HydrologySettings settings = settings(config -> {
        });
        DoubleBinaryOperator forward = steppedValley(3);
        DoubleBinaryOperator mirrored = (x, z) -> forward.applyAsDouble(504D - x, z);
        float before = STEP_X - firstAtOrBelow(shape(settings, network(settings, forward, 64, 64, VALLEY_THRESHOLD, false)), 115, true);
        float mirroredBefore = firstAtOrBelow(shape(settings, network(settings, mirrored, 64, 64, VALLEY_THRESHOLD, false)), 115, false) - (504 - STEP_X);
        assertEquals(before, mirroredBefore, 1e-3f);
    }

    @Test
    public void shapeIsDeterministic() {
        HydrologySettings settings = settings(config -> {
        });
        ShapedNetwork first = shape(settings, network(settings, fractal(SEED + 5L), 64, 64, 2000f, true));
        ShapedNetwork second = shape(settings, network(settings, fractal(SEED + 5L), 64, 64, 2000f, true));
        assertTrue("reaches " + first.reaches().size(), first.reaches().size() > 20);
        assertEquals(first.reaches(), second.reaches());
        assertEquals(first.ponds(), second.ponds());
        assertEquals(first.reaches().hashCode(), second.reaches().hashCode());
    }

    @Test
    public void channelWaterStaysBelowNaturalGroundOnSmoothValleys() {
        HydrologySettings settings = settings(config -> {
        });
        DoubleBinaryOperator terrain = (x, z) -> 200D - 0.12D * x + 16D * Math.abs(Math.sin(Math.PI * (z + 20D * Math.sin(x / 50D)) / 64D));
        ShapedNetwork shaped = shape(settings, network(settings, terrain, 64, 64, 2000f, false));
        int points = 0;
        for (Reach reach : shaped.reaches()) {
            for (int index = 0; index < reach.xs().length; index++) {
                double natural = terrain.applyAsDouble(reach.xs()[index], reach.zs()[index]);
                assertTrue(reach + " at " + index + " grade " + reach.grade()[index] + " natural " + natural, reach.grade()[index] <= natural);
                points++;
            }
        }
        assertTrue("points " + points, points > 1000);
    }

    @Test
    public void coarsePathsFollowCellCentresWithCatchment() {
        HydrologySettings settings = settings(config -> {
        });
        int cell = 64;
        int size = 96;
        double centre = size * cell / 2D;
        DoubleBinaryOperator island = (x, z) -> 200D - 0.06D * Math.hypot(x - centre, z - centre) + 8D * valueNoise(SEED, x / 300D, z / 300D);
        Network network = network(settings, island, 0, size, size, cell, 50000f, false);
        float minCatchment = settings.majorTier().minCatchment();
        byte[] allowed = new byte[network.receivers().length];
        Arrays.fill(allowed, HydrologySampleBuffer.ALLOW_STREAMS);
        BitSet candidates = ChannelHeads.candidates(network.grid(), network.accumulation(), allowed, minCatchment, SEA_LEVEL);
        BitSet channels = ChannelHeads.keep(network.grid(), network.grid().values(), network.receivers(), candidates,
                settings.drainage().headRelief(), index -> false, index -> true);
        List<Reach> paths = new ReachShaper(settings).coarsePaths(network.grid(), network.receivers(), network.accumulation(), channels,
                SeaCells.atOrBelow(network.grid(), SEA_LEVEL), SEED);
        assertFalse(paths.isEmpty());
        Map<Long, Reach> byId = byId(paths);
        int mouths = 0;
        for (Reach path : paths) {
            assertTrue(path.catchment() >= minCatchment);
            assertEquals(settings.tierFor(path.catchment()), path.tier());
            for (int index = 0; index < path.xs().length; index++) {
                assertEquals(0, Math.floorMod((int) path.xs()[index], cell));
                assertEquals(0, Math.floorMod((int) path.zs()[index], cell));
                if (index > 0) {
                    assertTrue(path.grade()[index] <= path.grade()[index - 1]);
                    assertTrue(Math.abs(path.xs()[index] - path.xs()[index - 1]) <= cell && Math.abs(path.zs()[index] - path.zs()[index - 1]) <= cell);
                }
            }
            int last = path.xs().length - 1;
            if (path.style()[last] == ReachStyle.MOUTH) {
                mouths++;
                assertEquals(SEA_LEVEL, path.grade()[last]);
                assertEquals(0L, path.downstreamId());
            }
            if (path.downstreamId() != 0L) {
                Reach downstream = byId.get(path.downstreamId());
                assertNotNull(downstream);
                assertEquals(downstream.xs()[0], path.xs()[last], 0f);
                assertEquals(downstream.zs()[0], path.zs()[last], 0f);
            }
        }
        assertTrue("mouths " + mouths, mouths >= 4);
    }

    @Test
    public void channelsOverRoughGroundNeverFoldBackOnThemselves() {
        HydrologySettings settings = settings(config -> {
        });
        for (int trial = 0; trial < 12; trial++) {
            ShapedNetwork shaped = shape(settings, network(settings, rough(SEED + trial), 64, 64, 1200f, trial % 2 == 0));
            for (Reach reach : shaped.reaches()) {
                assertNoFold("trial " + trial, reach);
            }
        }
    }

    private static List<Long> splitsBeyond(ShapedNetwork shaped, float minX) {
        List<Long> ids = new ArrayList<>();
        for (Reach reach : shaped.reaches()) {
            if (reach.xs()[0] >= minX) {
                ids.add(reach.id());
            }
        }
        ids.sort(Long::compare);
        return ids;
    }

    private static DoubleBinaryOperator rough(long seed) {
        DoubleBinaryOperator coarse = fractal(seed);
        return (x, z) -> coarse.applyAsDouble(x, z) + 3D * valueNoise(seed * 31L, x / 6D, z / 6D)
                + 1.5D * valueNoise(seed * 37L, x / 3D, z / 3D);
    }
}
