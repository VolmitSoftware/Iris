package art.arcane.iris.generation.hydrology.water;

import art.arcane.iris.generation.hydrology.config.IrisHydrology;
import art.arcane.iris.generation.hydrology.config.IrisHydrologyTier;
import art.arcane.iris.generation.hydrology.grid.Basin;
import art.arcane.iris.generation.hydrology.grid.BasinExtractor;
import art.arcane.iris.generation.hydrology.grid.CellHash;
import art.arcane.iris.generation.hydrology.grid.D8Router;
import art.arcane.iris.generation.hydrology.grid.DemGrid;
import art.arcane.iris.generation.hydrology.grid.FlowAccumulator;
import art.arcane.iris.generation.hydrology.grid.HeightLattice;
import art.arcane.iris.generation.hydrology.grid.HydrologySampleBuffer;
import art.arcane.iris.generation.hydrology.grid.HydrologyTerrainSource;
import art.arcane.iris.generation.hydrology.grid.PriorityFlood;
import art.arcane.iris.generation.hydrology.plan.HydrologySettings;
import art.arcane.iris.generation.hydrology.plan.WindowKey;
import art.arcane.iris.testsupport.SeaCells;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.BitSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.DoubleBinaryOperator;

import static org.junit.Assert.assertTrue;

final class ReachShaperFixtures {
    static final long SEED = 1337L;
    static final WindowKey WINDOW = new WindowKey(0, 0);
    static final int SEA_LEVEL = 40;
    static final int MIN_Y = -64;
    static final int MAX_Y = 320;
    static final int CELL = 8;
    static final int FINE = 4;
    static final int STATION = 4;
    static final int VALLEY_Z = 256;
    static final float VALLEY_THRESHOLD = 5000f;
    static final int STEP_X = 196;
    static final int WINDOW_MIN_X = 140;
    static final int WINDOW_MAX_X = 250;
    static final byte ALLOW_ALL = HydrologySampleBuffer.ALLOW_STREAMS | HydrologySampleBuffer.ALLOW_PONDS;

    private ReachShaperFixtures() {
    }

    static float[] offset(float[] values, float by) {
        float[] moved = values.clone();
        for (int index = 0; index < moved.length; index++) {
            moved[index] += by;
        }
        return moved;
    }

    static void assertNoFold(String label, Reach reach) {
        assertNoFold(label + " " + reach, reach.xs(), reach.zs(), 2f * (reach.tier().minHalfWidth() + 1f), 2f * (maximum(reach.halfWidth()) + 1f));
    }

    static void assertNoFold(String label, float[] xs, float[] zs, float near, float gap) {
        for (int first = 0; first < xs.length; first++) {
            float along = 0f;
            for (int second = first + 1; second < xs.length; second++) {
                along += (float) Math.hypot(xs[second] - xs[second - 1], zs[second] - zs[second - 1]);
                float apart = (float) Math.hypot(xs[second] - xs[first], zs[second] - zs[first]);
                assertTrue(label + " folds back from point " + first + " to " + second + ": " + apart + " apart after "
                        + along + " along", apart >= near || along < apart + gap);
            }
        }
    }

    static float firstAtOrBelow(ShapedNetwork shaped, int grade, boolean eastward) {
        float best = eastward ? Float.MAX_VALUE : -Float.MAX_VALUE;
        for (Reach reach : shaped.reaches()) {
            for (int index = 0; index < reach.xs().length; index++) {
                if (Math.abs(reach.zs()[index] - VALLEY_Z) <= 12f && reach.grade()[index] <= grade) {
                    best = eastward ? Math.min(best, reach.xs()[index]) : Math.max(best, reach.xs()[index]);
                }
            }
        }
        assertTrue("no point reaches grade " + grade, Math.abs(best) < Float.MAX_VALUE);
        return best;
    }

    static void flow(DemGrid grid, int[] receivers, float[] accumulation, BitSet channels, int i, int j, int toI, int toJ,
                             float catchment) {
        int cell = grid.index(i, j);
        receivers[cell] = toI < 0 ? -1 : grid.index(toI, toJ);
        accumulation[cell] = catchment;
        channels.set(cell);
    }

    static DemGrid outletGrid() {
        DemGrid flat = new DemGrid(0, 0, CELL, 32, 16);
        Arrays.fill(flat.values(), 100f);
        return flat;
    }

    static int coveringPoint(Reach reach, int x, int z) {
        double nearest = Double.POSITIVE_INFINITY;
        int point = -1;
        for (int segment = 0; segment + 1 < reach.xs().length; segment++) {
            double ax = reach.xs()[segment];
            double az = reach.zs()[segment];
            double dx = reach.xs()[segment + 1] - ax;
            double dz = reach.zs()[segment + 1] - az;
            double length = dx * dx + dz * dz;
            double t = length == 0D ? 0D : Math.clamp(((x - ax) * dx + (z - az) * dz) / length, 0D, 1D);
            double distance = Math.hypot(x - (ax + t * dx), z - (az + t * dz));
            double width = reach.halfWidth()[segment] + t * (reach.halfWidth()[segment + 1] - reach.halfWidth()[segment]);
            if (distance <= width && distance < nearest) {
                nearest = distance;
                point = t < 0.5D ? segment : segment + 1;
            }
        }
        return point;
    }

    static PondMask disk(int centreX, int centreZ, int radius) {
        int originX = centreX - radius - 1;
        int originZ = centreZ - radius - 1;
        int size = 2 * radius + 3;
        long[] bits = new long[(size * size + 63) >>> 6];
        for (int j = 0; j < size; j++) {
            for (int i = 0; i < size; i++) {
                if (Math.hypot(originX + i - centreX, originZ + j - centreZ) <= radius) {
                    int index = j * size + i;
                    bits[index >>> 6] |= 1L << index;
                }
            }
        }
        return new PondMask(originX, originZ, 1, size, size, bits);
    }

    static PondMask rectangle(int originX, int originZ, int width, int depth) {
        long[] bits = new long[(width * depth + 63) >>> 6];
        for (int index = 0; index < width * depth; index++) {
            bits[index >>> 6] |= 1L << index;
        }
        return new PondMask(originX, originZ, FINE, width, depth, bits);
    }

    static float minimum(float[] values) {
        float minimum = Float.POSITIVE_INFINITY;
        for (float value : values) {
            minimum = Math.min(minimum, value);
        }
        return minimum;
    }

    static float maximum(float[] values) {
        float maximum = 0f;
        for (float value : values) {
            maximum = Math.max(maximum, value);
        }
        return maximum;
    }

    static ReachDraft draft(HydrologyTier tier, float... ground) {
        int points = ground.length;
        float[] xs = new float[points];
        for (int point = 0; point < points; point++) {
            xs[point] = STATION * point;
        }
        ReachFitter.Fitted fitted = new ReachFitter.Fitted(xs, new float[points], new float[points], ground.clone(),
                new boolean[points], ground.clone());
        return new ReachDraft(new ReachTracer.Chain(new int[]{0, 1}, ReachTracer.End.EDGE, -1), 1L, tier, 0f, Integer.MIN_VALUE, fitted);
    }

    static List<Drop> drops(HydrologySettings settings, DoubleBinaryOperator terrain) {
        Network network = network(settings, terrain, 64, 64, VALLEY_THRESHOLD, false);
        ShapedNetwork shaped = shape(settings, network);
        List<Drop> drops = new ArrayList<>();
        int covered = 0;
        for (Reach reach : shaped.reaches()) {
            for (int index = 1; index < reach.xs().length; index++) {
                if (reach.xs()[index] < WINDOW_MIN_X || reach.xs()[index] > WINDOW_MAX_X) {
                    continue;
                }
                covered++;
                int size = reach.grade()[index - 1] - reach.grade()[index];
                if (size > 0) {
                    drops.add(new Drop(size, reach.style()[index], reach.xs()[index]));
                }
            }
        }
        assertTrue("points in the step window " + covered, covered > 50);
        return drops;
    }

    static DoubleBinaryOperator steppedValley(int drop) {
        return (x, z) -> {
            double base = x < 2 * CELL ? 140D : x < STEP_X ? 120D : 120D - drop;
            return base + 0.1D * Math.abs(z - VALLEY_Z);
        };
    }

    static DoubleBinaryOperator fractal(long seed) {
        return (x, z) -> {
            double height = 120D - 0.08D * x;
            double amplitude = 40D;
            double wavelength = 160D;
            for (int octave = 0; octave < 4; octave++) {
                height += amplitude * valueNoise(seed + octave, x / wavelength, z / wavelength);
                amplitude *= 0.5D;
                wavelength *= 0.5D;
            }
            return height;
        };
    }

    static double valueNoise(long seed, double x, double z) {
        int x0 = (int) Math.floor(x);
        int z0 = (int) Math.floor(z);
        double fx = smooth(x - x0);
        double fz = smooth(z - z0);
        double top = lerp(corner(seed, x0, z0), corner(seed, x0 + 1, z0), fx);
        double bottom = lerp(corner(seed, x0, z0 + 1), corner(seed, x0 + 1, z0 + 1), fx);
        return lerp(top, bottom, fz);
    }

    static double corner(long seed, int x, int z) {
        return 2D * CellHash.unit(CellHash.mix(seed, 0x4e4f495345L, x, z)) - 1D;
    }

    static double smooth(double t) {
        return t * t * (3D - 2D * t);
    }

    static double lerp(double a, double b, double t) {
        return a + (b - a) * t;
    }

    static ReachGrader.PondChain noPonds(int drafts) {
        int[] inflowPond = new int[drafts];
        Arrays.fill(inflowPond, -1);
        return new ReachGrader.PondChain(new int[0], new boolean[0], inflowPond, new int[0]);
    }

    static void assertWaterNeverFlowsUphillIntoAPond(String label, ShapedNetwork shaped) {
        Map<Long, Reach> byId = byId(shaped.reaches());
        for (Pond pond : shaped.ponds()) {
            for (Reach reach : shaped.reaches()) {
                int last = reach.grade().length - 1;
                if (reach.downstreamId() == 0L && endsIn(reach, pond)) {
                    assertTrue(label + " " + reach + " enters pond " + pond.id() + " at " + reach.grade()[last] + " below its level "
                            + pond.level(), reach.grade()[last] >= pond.level());
                }
            }
            Reach outlet = byId.get(pond.outletReachId());
            while (outlet != null && outlet.downstreamId() != 0L) {
                outlet = byId.get(outlet.downstreamId());
            }
            for (Pond next : shaped.ponds()) {
                if (outlet != null && next != pond && endsIn(outlet, next)) {
                    assertTrue(label + " pond " + pond.id() + " at " + pond.level() + " feeds pond " + next.id() + " at " + next.level(),
                            next.level() < pond.level() || next.level() == SEA_LEVEL && pond.level() == SEA_LEVEL);
                }
            }
        }
    }

    static boolean endsIn(Reach reach, Pond pond) {
        int last = reach.xs().length - 1;
        return pond.mask().contains(Math.round(reach.xs()[last]), Math.round(reach.zs()[last]));
    }

    static double turn(double ax, double az, double bx, double bz, double px, double pz) {
        return (bx - ax) * (pz - az) - (bz - az) * (px - ax);
    }

    static List<String> ends(List<Reach> fan) {
        List<String> ends = new ArrayList<>();
        for (Reach channel : fan) {
            int last = channel.xs().length - 1;
            ends.add(channel.xs()[last] + "," + channel.zs()[last]);
        }
        return ends;
    }

    static int trailingMouth(Reach reach) {
        int start = reach.style().length;
        while (start > 0 && reach.style()[start - 1] == ReachStyle.MOUTH) {
            start--;
        }
        assertTrue(reach + " ends in a mouth", start < reach.style().length);
        return start;
    }

    static Map<Long, Reach> byId(List<Reach> reaches) {
        Map<Long, Reach> byId = new HashMap<>();
        for (Reach reach : reaches) {
            assertTrue("duplicate id " + reach, byId.put(reach.id(), reach) == null);
        }
        return byId;
    }

    static Map<Long, Integer> incoming(List<Reach> reaches) {
        Map<Long, Integer> incoming = new HashMap<>();
        for (Reach reach : reaches) {
            if (reach.downstreamId() != 0L) {
                incoming.merge(reach.downstreamId(), 1, Integer::sum);
            }
        }
        return incoming;
    }

    static Map<Long, List<Reach>> feeders(List<Reach> reaches) {
        Map<Long, List<Reach>> feeders = new HashMap<>();
        for (Reach reach : reaches) {
            if (reach.downstreamId() != 0L) {
                feeders.computeIfAbsent(reach.downstreamId(), id -> new ArrayList<>()).add(reach);
            }
        }
        return feeders;
    }

    static void noCascades(IrisHydrology config) {
        for (IrisHydrologyTier tier : config.getTiers()) {
            tier.setCascades(false);
        }
    }

    static void ungrouped(IrisHydrology config) {
        for (IrisHydrologyTier tier : config.getTiers()) {
            tier.setCascades(false);
            tier.setWaterfallMinDrop(2);
        }
    }

    static int[] graded(HydrologyTier tier, float[] ground) {
        ReachDraft draft = draft(tier, ground);
        ReachGrader.grade(List.of(draft), new int[]{0}, 0, 6, noPonds(1), SEED);
        return draft.grade;
    }

    static HydrologySettings settings(Consumer<IrisHydrology> edit) {
        IrisHydrology config = new IrisHydrology();
        edit.accept(config);
        return HydrologySettings.compile(config, SEED, SEA_LEVEL, MIN_Y, MAX_Y);
    }

    static ShapedNetwork shape(HydrologySettings settings, Network network) {
        return shape(settings, network, SEED);
    }

    static ShapedNetwork shape(HydrologySettings settings, Network network, long seed) {
        return new ReachShaper(settings).shape(WINDOW, network.grid(), network.receivers(), network.accumulation(), network.channels(),
                SeaCells.atOrBelow(network.grid(), SEA_LEVEL), network.ponds(), network.fine(), seed);
    }

    static Network network(HydrologySettings settings, DoubleBinaryOperator height, int width, int depth, float threshold,
                                   boolean withPonds) {
        return network(settings, height, 0, width, depth, CELL, threshold, withPonds);
    }

    static Network network(HydrologySettings settings, DoubleBinaryOperator height, int originX, int width, int depth,
                                   int cell, float threshold, boolean withPonds) {
        return network(settings, height, originX, 0, width, depth, cell, threshold, withPonds);
    }

    static Network network(HydrologySettings settings, DoubleBinaryOperator height, int originX, int originZ, int width, int depth,
                                   int cell, float threshold, boolean withPonds) {
        Terrain terrain = new Terrain(height);
        int count = width * depth;
        HydrologySampleBuffer samples = new HydrologySampleBuffer(count);
        new HeightLattice(terrain, cell, false, 1 << 20).fill(Math.floorDiv(originX, cell), Math.floorDiv(originZ, cell), width, depth, samples);
        DemGrid raw = new DemGrid(originX, originZ, cell, width, depth);
        System.arraycopy(samples.height(), 0, raw.values(), 0, count);
        BitSet seeds = new BitSet(count);
        for (int j = 0; j < depth; j++) {
            for (int i = 0; i < width; i++) {
                int index = raw.index(i, j);
                if (i == 0 || j == 0 || i == width - 1 || j == depth - 1 || samples.ocean()[index]) {
                    seeds.set(index);
                }
            }
        }
        float[] filled = PriorityFlood.fill(raw, seeds, settings.drainage().fillEpsilon());
        HeightLattice fine = new HeightLattice(terrain, FINE, false, 1 << 20);
        List<Pond> ponds = List.of();
        if (withPonds) {
            List<Basin> basins = BasinExtractor.basins(raw, filled, 0.5f, SEA_LEVEL);
            ponds = new PondPlanner(settings).ponds(raw, filled, basins, List.of(), fine, CupSet.EMPTY);
        }
        DemGrid surface = new DemGrid(originX, originZ, cell, width, depth);
        System.arraycopy(filled, 0, surface.values(), 0, count);
        int[] receivers = D8Router.receivers(surface, filled, settings.seed());
        for (int index = 0; index < count; index++) {
            if (samples.ocean()[index]) {
                receivers[index] = -1;
            }
        }
        float[] weights = new float[count];
        Arrays.fill(weights, (float) cell * cell);
        float[] accumulation = FlowAccumulator.accumulate(receivers, filled, weights, settings.drainage().saturationCatchment());
        BitSet channels = new BitSet(count);
        for (int index = 0; index < count; index++) {
            if (accumulation[index] >= threshold && filled[index] > SEA_LEVEL) {
                channels.set(index);
            }
        }
        return new Network(surface, receivers, accumulation, channels, ponds, fine);
    }

    record Network(DemGrid grid, int[] receivers, float[] accumulation, BitSet channels, List<Pond> ponds, HeightLattice fine) {
    }

    record Drop(int size, ReachStyle style, float x) {
    }

    static final class Terrain implements HydrologyTerrainSource {
        private final DoubleBinaryOperator height;

        Terrain(DoubleBinaryOperator height) {
            this.height = height;
        }

        @Override
        public void sample(int[] xs, int[] zs, HydrologySampleBuffer out, boolean baseOnly) {
            for (int index = 0; index < xs.length; index++) {
                float value = (float) height.applyAsDouble(xs[index], zs[index]);
                out.height()[index] = value;
                out.ocean()[index] = value <= SEA_LEVEL;
                out.rainfall()[index] = 1f;
                out.pondDensity()[index] = 1f;
                out.permission()[index] = ALLOW_ALL;
                out.fluidProfile()[index] = null;
            }
        }

        @Override
        public int seaLevel() {
            return SEA_LEVEL;
        }

        @Override
        public int minY() {
            return MIN_Y;
        }

        @Override
        public int maxY() {
            return MAX_Y;
        }
    }
}
