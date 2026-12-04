package art.arcane.iris.generation.runtime;

import art.arcane.iris.generation.noise.IrisGenerator;
import art.arcane.iris.generation.noise.IrisInterpolator;
import art.arcane.volmlib.util.interpolation.NoiseBounds;
import art.arcane.volmlib.util.interpolation.NoiseBoundsProvider;
import org.junit.Test;
import org.junit.experimental.runners.Enclosed;
import org.junit.runner.RunWith;
import org.junit.runners.Parameterized;
import org.junit.runners.Parameterized.Parameters;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertSame;

@RunWith(Enclosed.class)
public class IrisComplexGridBoundsCacheTest {
    public static class CornerCache {
        @Test(timeout = 10_000L)
        public void concurrentFirstSamplesShareOneCornerTable() throws Exception {
            NoiseBoundsGrid grid = createGrid(4, new CountingInterpolator(1D, 2D));
            CountDownLatch entered = new CountDownLatch(4);
            CountDownLatch release = new CountDownLatch(1);
            try (ExecutorService readers = Executors.newFixedThreadPool(4)) {
                List<Future<SharedCornerBounds>> results = new ArrayList<>();
                for (int index = 0; index < 4; index++) {
                    results.add(readers.submit(() -> {
                        entered.countDown();
                        assertTrue(release.await(5L, TimeUnit.SECONDS));
                        return grid.sharedCornerBounds();
                    }));
                }
                assertTrue(entered.await(5L, TimeUnit.SECONDS));
                release.countDown();
                SharedCornerBounds expected = results.getFirst().get(5L, TimeUnit.SECONDS);
                for (Future<SharedCornerBounds> result : results) {
                    assertSame(expected, result.get(5L, TimeUnit.SECONDS));
                }
            }
        }

        @Test
        public void gridBoundsCacheIsIsolatedPerGrid() {
            long firstPacked = cornerBounds(createGrid(4, new CountingInterpolator(1.25D, 2.5D)), 64, -32);
            long secondPacked = cornerBounds(createGrid(4, new CountingInterpolator(10.25D, 20.5D)), 64, -32);

            assertNotEquals(firstPacked, secondPacked);
            assertEquals(1.25F, unpackLow(firstPacked), 0D);
            assertEquals(2.5F, unpackHigh(firstPacked), 0D);
            assertEquals(10.25F, unpackLow(secondPacked), 0D);
            assertEquals(20.5F, unpackHigh(secondPacked), 0D);
        }

        @Test
        public void gridBoundsCacheReusesCornersWithinSameGrid() {
            CountingInterpolator interpolator = new CountingInterpolator(3.5D, 7.25D);
            NoiseBoundsGrid grid = createGrid(4, interpolator);

            long firstPacked = cornerBounds(grid, 128, 96);
            long secondPacked = cornerBounds(grid, 128, 96);

            assertEquals(firstPacked, secondPacked);
            assertEquals(1, interpolator.getInvocations());
        }

        @Test
        public void distantCornersKeepTheirOwnBounds() {
            CoordinateInterpolator interpolator = new CoordinateInterpolator();
            NoiseBoundsGrid grid = createGrid(4, interpolator);
            int[][] coordinates = {{64, -32}, {64 + (1 << 21), -32}, {64 - (1 << 21), -32},
                    {64, -32 + (1 << 21)}, {64, -32 - (1 << 21)}};

            for (int[] coordinate : coordinates) {
                long packed = cornerBounds(grid, coordinate[0], coordinate[1]);
                assertBoundsBitsEqual(packedCoordinateBounds(coordinate[0], coordinate[1]),
                        new NoiseBounds(unpackLow(packed), unpackHigh(packed)));
            }
            assertEquals(coordinates.length, interpolator.getInvocations());
        }

        @Test
        public void nonFiniteCornerBoundsAreNeverCached() {
            CountingInterpolator interpolator = new CountingInterpolator(Double.NaN, 7.25D);
            NoiseBoundsGrid grid = createGrid(4, interpolator);

            long firstPacked = cornerBounds(grid, 128, 96);
            long secondPacked = cornerBounds(grid, 128, 96);

            assertTrue(Double.isNaN(unpackLow(firstPacked)));
            assertTrue(Double.isNaN(unpackLow(secondPacked)));
            assertEquals(2, interpolator.getInvocations());
        }

        @Test
        public void alignedGridSampleUsesOnlyTheContributingCorner() {
            CountingInterpolator interpolator = new CountingInterpolator(3.5D, 7.25D);
            NoiseBoundsGrid grid = createGrid(4, interpolator);

            NoiseBounds bounds = grid.sampleBounds(0, 64D, -32D);

            assertEquals(3.5F, bounds.min(), 0D);
            assertEquals(7.25F, bounds.max(), 0D);
            assertEquals(1, interpolator.getInvocations());
        }
    }

    public static class CoarseBounds {
        @Test
        public void coarseBoundsUseGlobalCornersAcrossNegativeChunkSeams() {
            for (int step : new int[]{8, 16, 32}) {
                NoiseBoundsGrid grid = createGrid(step, new CoordinateInterpolator());
                for (double x : new double[]{-33D, -32D, -17D, -16D, -1D, 0D, 15D, 16D, 31D, 32D}) {
                    for (double z : new double[]{-17D, -0.25D, 0D, 15.5D, 16D}) {
                        assertBoundsBitsEqual(expectedGridSampleBounds(x, z, step), grid.sampleBounds(0, x, z));
                    }
                }
            }
        }

        @Test
        public void coarseGridReducesDistinctEnvelopeEvaluationsForDenseTerrainNodes() {
            for (int step : new int[]{4, 8, 16, 32}) {
                CountingInterpolator interpolator = new CountingInterpolator(1D, 9D);
                NoiseBoundsGrid grid = createGrid(step, interpolator);
                for (int x = 0; x < 32; x += 4) {
                    for (int z = 0; z < 32; z += 4) {
                        NoiseBounds actual = grid.sampleBounds(0, x, z);
                        assertEquals(1D, actual.min(), 0D);
                        assertEquals(9D, actual.max(), 0D);
                    }
                }
                int side = step == 4 ? 8 : 32 / step + 1;
                assertEquals(side * side, interpolator.getInvocations());
            }
        }

        @Test
        public void everyInterpolatorGroupKeepsItsOwnEnvelopeAndGenerators() {
            CountingInterpolator first = new CountingInterpolator(1D, 2D);
            CountingInterpolator second = new CountingInterpolator(10D, 20D);
            SampleGenerator firstGenerator = new SampleGenerator(0.25D);
            SampleGenerator secondGenerator = new SampleGenerator(0.75D);
            NoiseBoundsGrid grid = createGrid(16, new GeneratorGroup(first, new IrisGenerator[]{firstGenerator}),
                    new GeneratorGroup(second, new IrisGenerator[]{secondGenerator}));
            NoiseBoundsGrid.GroupHeight scalar = (group, low, high, x, z, seed) ->
                    TerrainGenerators.averageHeight(null, grid.generators().generators(group), low, high, x, z, seed);
            assertEquals(18.75D, grid.sumGroupHeights(-1D, 17D, 31L + 239945L, scalar), 0D);
            assertEquals(4, first.getInvocations());
            assertEquals(4, second.getInvocations());
            assertEquals(1, firstGenerator.invocations);
            assertEquals(1, secondGenerator.invocations);
        }
    }

    @RunWith(Parameterized.class)
    public static class LegacyBilerpParity {
        @Parameters(name = "x={0} z={1}")
        public static Collection<Object[]> samples() {
            return List.of(
                    new Object[]{67D, -32D, 2},
                    new Object[]{-32D, -29D, 2},
                    new Object[]{-29D, 67D, 4}
            );
        }

        private final double x;
        private final double z;
        private final int expectedInvocations;

        public LegacyBilerpParity(double x, double z, int expectedInvocations) {
            this.x = x;
            this.z = z;
            this.expectedInvocations = expectedInvocations;
        }

        @Test
        public void gridSampleMatchesLegacyBilerpBitForBit() {
            CoordinateInterpolator interpolator = new CoordinateInterpolator();
            NoiseBoundsGrid grid = createGrid(4, interpolator);

            NoiseBounds actual = grid.sampleBounds(0, x, z);
            NoiseBounds expected = legacyGridSampleBounds(x, z);

            assertBoundsBitsEqual(expected, actual);
            assertEquals(expectedInvocations, interpolator.getInvocations());
        }
    }

    private static NoiseBoundsGrid createGrid(int step, IrisInterpolator interpolator) {
        return createGrid(step, new GeneratorGroup(interpolator, new IrisGenerator[0]));
    }

    private static NoiseBoundsGrid createGrid(int step, GeneratorGroup... groups) {
        return new NoiseBoundsGrid(new TerrainGenerators(groups, new HashMap<>()), new StubTerrainBiomes(null), null, step, false);
    }

    /** The packed corner bounds, read back through an aligned sample that touches only that corner. */
    private static long cornerBounds(NoiseBoundsGrid grid, int x, int z) {
        NoiseBounds bounds = grid.sampleBounds(0, x, z);
        return ((long) Float.floatToRawIntBits((float) bounds.min()) << 32) | (Float.floatToRawIntBits((float) bounds.max()) & 0xFFFFFFFFL);
    }

    private static NoiseBounds legacyGridSampleBounds(double x, double z) {
        return expectedGridSampleBounds(x, z, 4);
    }

    private static NoiseBounds expectedGridSampleBounds(double x, double z, int grid) {
        int xi = (int) Math.floor(x);
        int zi = (int) Math.floor(z);
        int mask = grid - 1;
        int gx = xi & ~mask;
        int gz = zi & ~mask;
        double fx = (x - gx) / grid;
        double fz = (z - gz) / grid;
        NoiseBounds b00 = packedCoordinateBounds(gx, gz);
        NoiseBounds b10 = packedCoordinateBounds(gx + grid, gz);
        NoiseBounds b01 = packedCoordinateBounds(gx, gz + grid);
        NoiseBounds b11 = packedCoordinateBounds(gx + grid, gz + grid);
        return new NoiseBounds(
                legacyBiLerp(b00.min(), b10.min(), b01.min(), b11.min(), fx, fz),
                legacyBiLerp(b00.max(), b10.max(), b01.max(), b11.max(), fx, fz)
        );
    }

    private static NoiseBounds packedCoordinateBounds(int x, int z) {
        return new NoiseBounds(
                (float) CoordinateInterpolator.low(x, z),
                (float) CoordinateInterpolator.high(x, z)
        );
    }

    private static double legacyBiLerp(
            double v00,
            double v10,
            double v01,
            double v11,
            double fx,
            double fz
    ) {
        double a = v00 + ((v10 - v00) * fx);
        double b = v01 + ((v11 - v01) * fx);
        return a + ((b - a) * fz);
    }

    private static void assertBoundsBitsEqual(NoiseBounds expected, NoiseBounds actual) {
        assertEquals(Double.doubleToRawLongBits(expected.min()), Double.doubleToRawLongBits(actual.min()));
        assertEquals(Double.doubleToRawLongBits(expected.max()), Double.doubleToRawLongBits(actual.max()));
    }

    private static float unpackLow(long packed) {
        return Float.intBitsToFloat((int) (packed >>> 32));
    }

    private static float unpackHigh(long packed) {
        return Float.intBitsToFloat((int) packed);
    }

    private static final class CountingInterpolator extends IrisInterpolator {
        private final NoiseBounds bounds;
        private final AtomicInteger invocations = new AtomicInteger();

        private CountingInterpolator(double low, double high) {
            bounds = new NoiseBounds(low, high);
        }

        @Override
        public NoiseBounds interpolateBounds(double x, double z, NoiseBoundsProvider provider) {
            invocations.incrementAndGet();
            return bounds;
        }

        private int getInvocations() {
            return invocations.get();
        }
    }

    private static final class SampleGenerator extends IrisGenerator {
        private final double value;
        private int invocations;

        private SampleGenerator(double value) {
            this.value = value;
        }

        @Override
        public double getHeight(PackRuntime runtime, double x, double z, long seed) {
            invocations++;
            return value;
        }
    }

    private static final class CoordinateInterpolator extends IrisInterpolator {
        private final AtomicInteger invocations = new AtomicInteger();

        @Override
        public NoiseBounds interpolateBounds(double x, double z, NoiseBoundsProvider provider) {
            invocations.incrementAndGet();
            return new NoiseBounds(low(x, z), high(x, z));
        }

        private static double low(double x, double z) {
            return x * 0.125D - z * 0.0625D - 7.75D + x * x * 0.000125D;
        }

        private static double high(double x, double z) {
            return x * -0.03125D + z * 0.1875D + 12.5D + z * z * 0.00015625D;
        }

        private int getInvocations() {
            return invocations.get();
        }
    }
}
