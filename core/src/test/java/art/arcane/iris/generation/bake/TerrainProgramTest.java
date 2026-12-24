package art.arcane.iris.generation.bake;

import art.arcane.iris.generation.noise.IrisGenerator;
import art.arcane.iris.generation.noise.NoiseRuntime;
import art.arcane.iris.generation.noise.TerrainBatchScratch;
import art.arcane.iris.generation.runtime.PackRuntime;
import art.arcane.volmlib.util.math.M;
import org.junit.Test;

import java.util.Arrays;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

public class TerrainProgramTest {
    private static final double[] INVALID = {Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY};

    @Test
    public void aFlatRangeIsItsOwnHeightWithoutNoise() {
        for (double range : new double[]{0D, -0D, 0.1D, -0.1D, Double.MIN_VALUE, Double.MAX_VALUE, -Double.MAX_VALUE}) {
            for (double noise : new double[]{0D, 0.3D, Double.MAX_VALUE, Double.NaN, Double.POSITIVE_INFINITY}) {
                CountingGenerator generator = new CountingGenerator("flat", noise);
                assertBits(range, column(generator, range, range));
                assertBits(1D + range, batch(generator, range, range));
                assertEquals(0, generator.calls);
            }
        }
    }

    @Test
    public void anOpenRangeIsSampledOnce() {
        for (double[] range : new double[][]{{0D, 1D}, {-9D, 12D}, {12D, -9D}}) {
            for (double noise : new double[]{0.3D, -2D, 3D}) {
                CountingGenerator generator = new CountingGenerator("open", noise);
                assertBits(M.lerp(range[0], range[1], noise), column(generator, range[0], range[1]));
                assertEquals(1, generator.calls);
                assertBits(1D + M.lerp(range[0], range[1], noise), batch(generator, range[0], range[1]));
                assertEquals(2, generator.calls);
            }
        }
    }

    @Test
    public void aBatchOnlySamplesItsOpenColumns() {
        CountingGenerator generator = new CountingGenerator("mixed", 0.5D);
        double[] heights = {100D, 100D, 100D, 100D};

        long evaluations = program(generator).addHeights(0, new TerrainBatchScratch(), new double[]{1D, 2D, 3D, 4D}, new double[4],
                new int[]{0, 2, 3}, 3, new double[]{4D, 0D, -2D}, new double[]{4D, 10D, -4D}, heights);

        assertEquals(2L, evaluations);
        assertEquals(2, generator.calls);
        assertEquals("[104.0, 100.0, 105.0, 97.0]", Arrays.toString(heights));
    }

    @Test
    public void rangesThatAreNotFiniteFailBeforeSamplingAndNameTheColumn() {
        for (double invalid : INVALID) {
            for (double[] range : new double[][]{{invalid, 1D}, {0D, invalid}, {invalid, invalid}}) {
                CountingGenerator generator = new CountingGenerator("diagnostic/terrain", 0.3D);
                for (IllegalStateException failure : new IllegalStateException[]{
                        assertThrows(IllegalStateException.class, () -> column(generator, range[0], range[1])),
                        assertThrows(IllegalStateException.class, () -> batch(generator, range[0], range[1]))}) {
                    assertTrue(failure.getMessage(), failure.getMessage().contains("671.0,2437.0"));
                    assertTrue(failure.getMessage(), failure.getMessage().contains("generator=diagnostic/terrain"));
                    assertTrue(failure.getMessage(), failure.getMessage().contains("bounds=" + range[0] + ".." + range[1]));
                }
                assertEquals(0, generator.calls);
            }
        }
    }

    @Test
    public void noiseThatIsNotFiniteFailsWithTheObservedValue() {
        for (double invalid : INVALID) {
            CountingGenerator generator = new CountingGenerator("diagnostic/cliffs", invalid);
            for (IllegalStateException failure : new IllegalStateException[]{
                    assertThrows(IllegalStateException.class, () -> column(generator, 0D, 44D)),
                    assertThrows(IllegalStateException.class, () -> batch(generator, 0D, 44D))}) {
                assertTrue(failure.getMessage(), failure.getMessage().contains("671.0,2437.0"));
                assertTrue(failure.getMessage(), failure.getMessage().contains("generator=diagnostic/cliffs"));
                assertTrue(failure.getMessage(), failure.getMessage().contains("noise=" + invalid));
                assertTrue(failure.getMessage(), failure.getMessage().contains("bounds=0.0..44.0"));
            }
        }
    }

    private static double column(IrisGenerator generator, double low, double high) {
        return program(generator).height(0, new TerrainBatchScratch(), low, high, 671D, 2437D);
    }

    private static double batch(IrisGenerator generator, double low, double high) {
        double[] heights = {1D};
        program(generator).addHeights(0, new TerrainBatchScratch(), new double[]{671D}, new double[]{2437D}, new int[]{0}, 1,
                new double[]{low}, new double[]{high}, heights);
        return heights[0];
    }

    private static TerrainProgram program(IrisGenerator generator) {
        return TerrainProgram.compile(owned -> PackRuntime.standalone(null), new IrisGenerator[]{generator}, 7331L);
    }

    private static void assertBits(double expected, double actual) {
        assertEquals(Double.doubleToLongBits(expected), Double.doubleToLongBits(actual));
    }

    private static final class CountingGenerator extends IrisGenerator {
        private final double value;
        private int calls;

        private CountingGenerator(String key, double value) {
            this.value = value;
            setLoadKey(key);
        }

        @Override
        public double getHeight(NoiseRuntime runtime, double x, double z, long seed) {
            calls++;
            return value;
        }
    }
}
