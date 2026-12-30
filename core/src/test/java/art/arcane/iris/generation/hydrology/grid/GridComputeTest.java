package art.arcane.iris.generation.hydrology.grid;

import art.arcane.iris.generation.cave.field.TunnelProgram;
import art.arcane.iris.generation.terrain.AppleMetal;
import art.arcane.iris.generation.cave.field.TunnelProgramTest;
import org.junit.Test;

import java.util.Arrays;
import java.util.Random;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.junit.Assume.assumeTrue;
import static org.junit.Assume.assumeNotNull;

public class GridComputeTest {
    @Test
    public void invalidRiverOffsetsAndCoordinatesStayOnTheCpu() {
        float[] banks = {0, 0, 0, 1, 0, 0, 1, 0, 1, 0, 1, 0, 16};
        assertEquals(1, GridCompute.riverPairs(false, 1, 1, banks, 1));
        banks[3] = 2;
        assertEquals(0, GridCompute.riverPairs(false, 1, 1, banks, 1));
        banks[3] = 1;
        banks[4] = Float.NaN;
        assertEquals(0, GridCompute.riverPairs(false, 1, 1, banks, 1));
        float[] halo = {2, 3, 0, 0, 0, 1, 0, 1, 0, 1, 0, 0};
        assertEquals(16, GridCompute.riverPairs(true, 1, 3, halo, 16));
        assertEquals(0, GridCompute.riverPairs(true, 1, 3, halo, 32));
        assertEquals(0, GridCompute.riverPairs(true, 1, 4, halo, 16));
        halo[2] = -1;
        assertEquals(0, GridCompute.riverPairs(true, 1, 3, halo, 16));
        halo[2] = 0.5f;
        assertEquals(0, GridCompute.riverPairs(true, 1, 3, halo, 16));
        halo[2] = 0;
        halo[3] = 1025;
        assertEquals(0, GridCompute.riverPairs(true, 1, 3, halo, 16));
    }

    @Test
    public void blockSurfacesRespectPartialSectionsAndSpikes() {
        try (GridCompute.Device device = OpenClGrid.open()) {
            assumeNotNull(device);
            checkSurfaces(device);
        }
    }

    @Test
    public void metalSurfacesAndTerrainMatchJava() throws Exception {
        assumeTrue(System.getProperty("os.name", "").startsWith("Mac")
                && "aarch64".equals(System.getProperty("os.arch"))
                && Runtime.version().feature() >= 25 && GridCompute.enabled());
        try (GridCompute.TerrainDevice device = AppleMetal.openTerrain()) {
            org.junit.Assert.assertNotNull("Metal failed to initialize", device);
            checkSurfaces(device);
            checkProjection(device);
        }
    }

    private static void checkSurfaces(GridCompute.TerrainDevice device) {
        assertTrue(GridCompute.verifySurfaces(device));
        Random random = new Random(496325);
        short[] palette = {0, 1, 3, 5, 4, 1, 1, 1};
        for (int height : new int[]{128, 183, 384, 768, 1025}) {
            short[][] sections = new short[(height + 15) / 16][];
            for (int s = 0; s < sections.length; s++) {
                if (s % 5 == 2) continue;
                sections[s] = new short[4096];
                for (int i = 0; i < 4096; i++) sections[s][i] = (short) random.nextInt(palette.length);
            }
            int[] expected = new int[sections.length * 256];
            for (int column = 0; column < 256; column++) {
                int above = 0;
                for (int y = height - 1; y >= 0; y--) {
                    short[] blocks = sections[y >> 4];
                    int state = blocks == null ? 0 : palette[blocks[(y & 15) * 256 + column]];
                    int result = (y >> 4) * 256 + column;
                    if (state == 3 || y == 0 && (state & 4) != 0) expected[result] |= 65536;
                    else if (state == 5 && (above & 1) == 0) expected[result] |= 1 << (y & 15);
                    above = state;
                }
            }
            int[] actual = new int[expected.length];
            device.surfaces(palette, sections, height, actual);
            assertArrayEquals(expected, actual);
        }
    }

    @Test
    public void terrainProjectionAcceptsDifferentHeightsAndWeightsAndDefersTies() throws Exception {
        try (GridCompute.Device device = OpenClGrid.open()) {
            assumeNotNull(device);
            assumeTrue(device.supportsTerrain());
            checkProjection(device);
        }
    }

    private static void checkProjection(GridCompute.TerrainDevice device) throws Exception {
        int count = 256;
        int words = 13;
        int levels = 99;
        double[] data = new double[10 * count + 4 * levels * 3];
        for (int i = 0; i < count; i++) {
            int row = i * 10;
            data[row] = 1 + i % 4;
            data[row + 1] = 385;
            data[row + 2] = 192 + (i == 0 ? -0.5 : 0.125);
            data[row + 3] = i % 2 == 0 ? 0 : 4;
            data[row + 4] = i % 4 * 0.25;
            data[row + 5] = (i / 4) % 4 * 0.25;
            for (int corner = 0; corner < 4; corner++) {
                data[row + 6 + corner] = 10 * count + 3 * (levels * corner + (int)data[row] / 4);
            }
        }
        for (int corner = 0; corner < 4; corner++) {
            for (int y = 0; y < levels; y++) {
                int offset = 10 * count + 3 * (levels * corner + y);
                data[offset] = 8 * corner + y - 48;
                data[offset + 1] = 2;
                data[offset + 2] = 32;
            }
        }
        int[] actual = new int[2 * words * count];
        long deadline = System.nanoTime() + 30_000_000_000L;
        while (!device.project(data, data.length, words, actual)) {
            assertTrue("OpenCL volume kernel did not become ready", System.nanoTime() < deadline);
            Thread.sleep(10);
        }
        assertEquals(1, actual[words * count + 6]);
        for (int i = 1; i < count; i++) {
            int row = i * 10;
            int lo = (int)data[row];
            for (int y = lo; y <= 385; y++) {
                int relative = y - (lo & ~3);
                int word = words * i + relative / 32;
                double shift = 8 * data[row + 4] + 16 * data[row + 5] + y * 0.25 - 48;
                assertEquals(0, actual[words * count + word]);
                assertEquals(192.625 - y + shift - (i % 2 == 0 ? 0 : 8) >= 0,
                        (actual[word] & (1 << (relative & 31))) != 0);
            }
        }
    }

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
    public void openClCavernsMatchJavaAcrossWholeBands() {
        try (GridCompute.Device device = OpenClGrid.open()) {
            assumeNotNull(device);
            assumeTrue(device.supportsTunnels());
            TunnelProgramTest.checkRoomBands(device);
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
                var cached = masks.compact();
                var devicePacked = device.compactTunnels(program, x, y, z, region);
                assertNotNull(devicePacked);
                assertEquals(cached.bytes(), devicePacked.bytes());
                int last = masks.side() * 4 - 16;
                for (int offset : new int[]{0, 16, last - 16, last}) {
                    assertTrue(program.matches(x + offset, y, z + last - offset, masks));
                    assertTrue(program.matches(x + offset, y, z + last - offset, cached));
                    assertTrue(program.matches(x + offset, y, z + last - offset, devicePacked));
                }
            }
        }
    }

    @Test
    public void simultaneousCaveBandsRetainTheirOwnCoordinatesAndBuffers() throws Exception {
        try (GridCompute.Device device = OpenClGrid.open()) {
            assumeNotNull(device);
            checkCaveBands(device);
        }
    }

    @Test
    public void metalSimultaneousCaveBandsUseDifferentBuffers() throws Exception {
        assumeTrue(System.getProperty("os.name", "").startsWith("Mac") && "aarch64".equals(System.getProperty("os.arch")));
        try (var device = AppleMetal.openTerrain()) {
            org.junit.Assert.assertNotNull(device);
            checkCaveBands(device);
        }
    }

    private static void checkCaveBands(GridCompute.TerrainDevice device) throws Exception {
        assumeTrue(device.tunnelStreams() >= 2);
        TunnelProgram program = TunnelProgramTest.sampleProgram();
        try (var workers = java.util.concurrent.Executors.newFixedThreadPool(2)) {
            for (int pass = 0; pass < 8; ++pass) {
                int x = (pass - 3) * 512;
                boolean secondRegion = (pass & 1) != 0;
                var barrier = new java.util.concurrent.CyclicBarrier(2);
                var a = workers.submit(() -> {
                    barrier.await(10, java.util.concurrent.TimeUnit.SECONDS);
                    return device.compactTunnels(program, x, 128, -512, true);
                });
                var b = workers.submit(() -> {
                    barrier.await(10, java.util.concurrent.TimeUnit.SECONDS);
                    return device.compactTunnels(program, -x, 0, 512, secondRegion);
                });
                checkSurfaces(device);
                var left = a.get(30, java.util.concurrent.TimeUnit.SECONDS);
                var right = b.get(30, java.util.concurrent.TimeUnit.SECONDS);
                assertNotNull(left);
                assertNotNull(right);
                assertTrue(program.matches(x + 496, 128, -16, left));
                assertTrue(program.matches(-x, 0, 512, right));
            }
        }
    }

    @Test
    public void caveDownloadsCanOverlapBlockSurfaceChecks() throws Exception {
        try (GridCompute.Device device = OpenClGrid.open()) {
            assumeNotNull(device);
            assumeTrue(device.supportsTunnels());
            TunnelProgram program = TunnelProgramTest.sampleProgram();
            var masks = new TunnelProgram.Masks(true, device.exactTunnels());
            try (var worker = java.util.concurrent.Executors.newSingleThreadExecutor()) {
                for (int x = -1024; x <= 1024; x += 512) {
                    int origin = x;
                    var completed = worker.submit(() -> device.tunnels(program, origin, 128, -512, masks));
                    checkSurfaces(device);
                    assertTrue(completed.get(30, java.util.concurrent.TimeUnit.SECONDS));
                    assertTrue(program.matches(origin, 128, -512, masks));
                    assertTrue(program.matches(origin + 496, 128, -16, masks));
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
