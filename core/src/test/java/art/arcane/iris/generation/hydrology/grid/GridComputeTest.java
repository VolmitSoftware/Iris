package art.arcane.iris.generation.hydrology.grid;

import art.arcane.iris.generation.cave.field.TunnelProgram;
import art.arcane.iris.generation.cave.field.TunnelProgramTest;
import org.junit.Test;

import java.util.Arrays;
import java.util.Random;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.junit.Assume.assumeTrue;
import static org.junit.Assume.assumeNotNull;

public class GridComputeTest {
    @Test
    public void repeatedSlowTransfersBackOffUntilTheNextTrial() {
        GridCompute.Latency latency = new GridCompute.Latency();
        long now = System.nanoTime();
        for (int i = 0; i < 3; i++) {
            latency.record(now - 8_000_000L, now, 1_500_000L);
        }
        assertTrue(latency.ready());
        latency.record(now - 8_000_000L, now, 9_000_000L);
        for (int i = 0; i < 3; i++) {
            latency.record(now - 8_000_000L, now, 1_500_000L);
        }
        assertTrue(latency.ready());
        latency.record(now - 8_000_000L, now, 1_500_000L);
        assertFalse(latency.ready());
        latency.record(now - 12_000_000_000L, now - 11_000_000_000L, 1_500_000L);
        assertTrue(latency.ready());
        latency.record(now - 200_000L, now, 1_500_000L);
        assertTrue(latency.ready());
    }

    @Test
    public void rejectsAnInaccurateOrInactiveDevice() {
        for (int returned : new int[]{0, GridCompute.RECHECK}) {
            GridCompute.Device broken = new GridCompute.Device() {
                public String name() { return "test"; }

                public void route(DemGrid grid, float[] filled, long seed, int[] out) {
                    Arrays.fill(out, returned);
                }

                public boolean survey(ShoreNoise.Parameters parameters, int x, int z, int width, int step, float[] out) {
                    return false;
                }

                public void close() {}
            };
            assertThrows(IllegalStateException.class, () -> GridCompute.verify(broken));
        }
    }

    @Test
    public void surveysMatchIndividualSamplesIncludingNegativeCoordinates() {
        for (float roundness : new float[]{0f, 0.325f, 1f}) {
            ShoreNoise noise = new ShoreNoise(12345, roundness);
            float[] samples = noise.survey(-431, -18, 29, 11, 8);
            for (int i = 0; i < samples.length; i++) {
                assertEquals(noise.at(-431 + i % 29 * 8, -18 + i / 29 * 8), samples[i], 0f);
            }
        }
    }

    @Test
    public void tunnelBatchesMatchScalarAtInteriorAndEdges() {
        try (GridCompute.Device device = OpenClGrid.open()) {
            assumeNotNull(device);
            assumeTrue(device.supportsTunnels());
            TunnelProgram program = TunnelProgramTest.sampleProgram();
            for (boolean region : new boolean[]{false, true}) {
                var masks = new TunnelProgram.Masks(region, device.exactTunnels());
                int x = -1024, y = 128, z = 29000192;
                assertTrue(device.tunnels(program, x, y, z, masks));
                int last = masks.side() * 4 - 16;
                for (int offset : new int[]{0, 16, last - 16, last}) {
                    assertTrue(program.matches(x + offset, y, z + last - offset, masks));
                }
            }
        }
    }

    @Test
    public void driverMatchesJavaForTiesBordersAndIrregularSurveys() throws Exception {
        try (GridCompute.Device device = OpenClGrid.open()) {
            assumeNotNull(device);
            GridCompute.verify(device);
            assertTrue(GridCompute.verifyBanks(device));
            boolean surveys = GridCompute.verifySurvey(device);
            if (surveys) {
                assertTrue(GridCompute.verifyChannels(device));
                checkChannelFallbacks(device);
            }
            Random random = new Random(2344);
            for (int round = 0; round < 12; round++) {
                long seed = random.nextLong();
                DemGrid grid = new DemGrid(random.nextInt(-29_000_000, 29_000_000),
                        random.nextInt(-29_000_000, 29_000_000), 4 << (round % 3), 171, 136);
                float[] filled = grid.values();
                int[] cpu = new int[filled.length];
                int[] gpu = new int[filled.length];
                for (int i = 0; i < filled.length; i++) {
                    filled[i] = round % 2 == 0 ? random.nextInt(-4, 4) : random.nextFloat(-64, 512);
                }
                D8Router.routeOnCpu(grid, filled, seed, cpu);
                device.route(grid, filled, seed, gpu);
                assertArrayEquals(cpu, gpu);
                filled[1] = Float.MIN_VALUE;
                filled[filled.length - 1] = Float.POSITIVE_INFINITY;
                device.route(grid, filled, seed, gpu);
                assertEquals(GridCompute.RECHECK, gpu[0]);
                assertEquals(GridCompute.RECHECK, gpu[gpu.length - 2]);
                if (surveys) {
                    ShoreNoise noise = new ShoreNoise(seed, random.nextFloat());
                    device.survey(noise.parameters, grid.originX(), grid.originZ(), grid.width(), grid.cell(), filled);
                    for (int cell = 0; cell < filled.length; cell++) {
                        float expected = noise.at(grid.blockX(cell), grid.blockZ(cell));
                        assertEquals(Float.floatToRawIntBits(expected), Float.floatToRawIntBits(filled[cell]));
                    }
                }
            }
        }
    }

    private static void checkChannelFallbacks(GridCompute.Device device) {
        // Four distinct reaches overlap at the origin. The row exactly at half-width
        // must also defer to Java, even for a single reach.
        int width = Float.floatToRawIntBits(2f);
        int three = Float.floatToRawIntBits(3f);
        int[] data = {2, 6, 0, 1, 2, 3, 0, 0, three, 0, width, 0, 0, 0,
                0, 0, three, 0, width, 0, 1, 0, 0, 0, three, 0, width, 0, 2, 0,
                0, 0, three, 0, width, 0, 3, 0};
        int[] result = new int[16];
        assertTrue(device.channels(data, 0, 0, 1, 6, result));
        assertEquals(-1, result[0]);
        data[1] = 3;
        assertTrue(device.channels(data, 0, 0, 1, 6, result));
        assertEquals(1, result[0]);
        assertEquals(-1, result[8]);
        assertEquals(0, result[12]);
    }
}
