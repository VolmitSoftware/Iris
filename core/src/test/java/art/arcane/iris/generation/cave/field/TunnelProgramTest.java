package art.arcane.iris.generation.cave.field;

import art.arcane.iris.generation.cave.CaveCavern;
import art.arcane.iris.generation.cave.CavePillarForm;
import art.arcane.iris.generation.cave.CavePillars;
import art.arcane.iris.generation.cave.CaveTunnel;
import art.arcane.iris.generation.hydrology.underground.WaterCaveCorridor;
import art.arcane.volmlib.util.collection.KList;
import art.arcane.iris.generation.cave.CaveTunnelCoverage;
import art.arcane.iris.generation.cave.CaveValue;
import art.arcane.iris.generation.noise.IrisGeneratorStyle;
import art.arcane.iris.generation.noise.NoiseStyle;
import art.arcane.iris.generation.hydrology.grid.GridCompute;
import art.arcane.iris.generation.terrain.AppleMetal;
import org.junit.Test;

import static org.junit.Assert.*;

public class TunnelProgramTest {
    public static TunnelProgram sampleProgram() {
        CaveTunnel tunnel = new CaveTunnel();
        tunnel.setCoverage(CaveTunnelCoverage.of(0.85));
        IrisGeneratorStyle warp = new IrisGeneratorStyle(NoiseStyle.SIMPLEX);
        warp.setZoom(0.68);
        warp.setMultiplier(18);
        tunnel.setWarp(warp);
        tunnel.setHeight(CaveValue.between(3, 9, new IrisGeneratorStyle(NoiseStyle.SIMPLEX)));
        tunnel.setWidth(CaveValue.between(3, 5, new IrisGeneratorStyle(NoiseStyle.SIMPLEX)));
        return new TunnelShape(new CaveNoise(CngNoiseFactory.standalone(), -3371L), tunnel).tunnelProgram();
    }

    @Test
    public void distinctWorldsNeverShareCachedDecisions() {
        TunnelProgram first = sampleProgram();
        TunnelProgram second = sampleProgram();
        assertNotNull(first);
        assertNotSame(first.identity(), second.identity());
        assertArrayEquals(first.parameters(), second.parameters(), 0D);
    }

    @Test
    public void blockMasksAndGatesAddressTheLastCellOfANegativeRegion() {
        for (boolean region : new boolean[]{false, true}) {
            var masks = new TunnelProgram.Masks(region, true);
            int side = masks.side();
            int cells = side * side * TunnelProgram.CELLS;
            int last = masks.index(-1, TunnelProgram.CELLS - 1, -1);
            assertEquals(cells - 1, last);
            assertEquals(0, masks.index(-side, 0, -side));
            assertFalse(masks.possible(last));
            masks.words()[masks.words().length - 1] = 1L << 56;
            assertTrue(masks.possible(last));
            assertFalse(masks.possible(last - 1));
            assertEquals(0L, masks.words()[last]);
        }
    }

    @Test
    public void conservativeMasksKeepOneBitPerGateAcrossRegionAndWordBoundaries() {
        for (boolean region : new boolean[]{false, true}) {
            var raw = new TunnelProgram.Masks(region, false);
            int cells = raw.side() * raw.side() * TunnelProgram.CELLS;
            for (int i = 0; i < cells; i++) {
                if (i % 11 == 0 || (i & 63) == 63 || i == cells - 1) {
                    raw.words()[i >>> 3] |= 1L << ((i & 7) * 8);
                }
            }
            var compact = raw.compact();
            assertFalse(compact.exact());
            assertSame(compact, compact.compact());
            assertEquals(cells / 8, compact.bytes());
            for (int i = 0; i < cells; i++) {
                assertEquals(raw.possible(i), compact.possible(i));
            }
            java.util.Arrays.fill(raw.words(), 0);
            assertTrue(compact.possible(cells - 1));
            assertFalse(compact.possible(1));
        }
    }

    @Test
    public void compactTilesKeepEveryMaskAndEveryGateAfterTransferBufferReuse() {
        var raw = new TunnelProgram.Masks(false, true);
        int cells = raw.side() * raw.side() * TunnelProgram.CELLS;
        for (int i = 0; i < cells; i++) {
            if (i < 256 || i % 3 != 0) {
                raw.words()[cells + (i >>> 3)] |= 1L << ((i & 7) * 8);
                if (i < 256 || i % 7 == 1) {
                    raw.words()[i] = ~(long) i;
                }
            }
        }
        var compact = raw.compact();
        assertTrue(compact.exact());
        assertSame(compact, compact.compact());
        assertTrue(compact.bytes() < raw.bytes());
        for (int i = 0; i < cells; i++) {
            assertEquals(raw.mask(i), compact.mask(i));
            assertEquals(raw.possible(i), compact.possible(i));
        }
        java.util.Arrays.fill(raw.words(), 0);
        assertEquals(-128L, compact.mask(127));
        assertEquals(-129L, compact.mask(128));
    }

    @Test
    public void deferredCellsStayOnCpuAcrossGroupsAndTransferBufferReuse() {
        var raw = new TunnelProgram.Masks(false, true);
        int count = raw.side() * raw.side() * TunnelProgram.CELLS;
        for (int i : new int[]{0, 7, 8, 63, 64, 130, count - 1}) {
            raw.words()[count + (i >>> 3)] |= 3L << ((i & 7) * 8);
        }
        var compact = raw.compact();
        for (int i = 0; i < count; i++) {
            assertEquals(raw.decided(i), compact.decided(i));
            assertEquals(raw.possible(i), compact.possible(i));
            assertEquals(!raw.possible(i), compact.decided(i));
        }
        java.util.Arrays.fill(raw.words(), 0);
        assertFalse(compact.decided(63));
        assertTrue(compact.decided(62));
        assertTrue(compact.possible(count - 1));
    }

    @Test
    public void packetAcceptsOutOfOrderGroupsAndRejectsImpossibleMasks() {
        int side = TunnelProgram.CELLS;
        int groups = side * side * side / 64;
        int[] offsets = new int[groups];
        java.util.Arrays.fill(offsets, 2 * groups);
        offsets[0]++;
        long[] retry = new long[groups];
        long[] words = new long[2 * groups + 2];
        words[0] = words[groups] = Long.MIN_VALUE;
        words[1] = 3;
        words[1 + groups] = 1;
        retry[1] = 2;
        words[2 * groups] = 17;
        words[2 * groups + 1] = 42;
        var result = TunnelProgram.Masks.packed(side, words, offsets, retry);
        assertEquals(42L, result.mask(63));
        assertEquals(17L, result.mask(64));
        assertFalse(result.decided(65));
        retry[1] = 1;
        assertThrows(IllegalArgumentException.class, () -> TunnelProgram.Masks.packed(side, words, offsets, retry));
        retry[1] = 4;
        assertThrows(IllegalArgumentException.class, () -> TunnelProgram.Masks.packed(side, words, offsets, retry));
        words[2 * groups] = 0;
        assertThrows(IllegalArgumentException.class, () -> TunnelProgram.Masks.packed(side, words, offsets, null));
        words[2 * groups] = 17;
        offsets[0] = words.length;
        assertThrows(IllegalArgumentException.class, () -> TunnelProgram.Masks.packed(side, words, offsets, null));
        offsets[0] = 0;
        assertThrows(IllegalArgumentException.class, () -> TunnelProgram.Masks.packed(side, words, offsets, null));
    }

    @Test
    public void metalTunnelDecisionsMatchScalarAcrossTilesAndRegions() {
        try (var device = AppleMetal.openTerrain()) {
            org.junit.Assume.assumeNotNull(device);
            assertTrue(device.supportsTunnels());
            for (var program : new TunnelProgram[]{sampleProgram(),
                    new TunnelShape(new CaveNoise(CngNoiseFactory.standalone(), 1337L), new CaveTunnel()).tunnelProgram()}) {
                checkBand(device, program, -1024, 128, 29000192, false);
                checkBand(device, program, -512, -128, -512, true);
            }
        }
    }

    @Test
    public void metalCavernsKeepTheOrderOfOpenBlocksTerracesAndPillars() throws InterruptedException {
        org.junit.Assume.assumeTrue(System.getProperty("os.name", "").startsWith("Mac")
                && "aarch64".equals(System.getProperty("os.arch")) && Runtime.version().feature() >= 25 && GridCompute.enabled());
        PillarStands.Heights heights = new PillarStands.Heights() {
            public int lowest(double x, double z) { return 0; }
            public int highest(double x, double z) { return 127; }
            public double openness(double x, int y, double z) { return y >= 0 && y <= 127 ? 1 : 0; }
        };
        try (GridCompute.Lease ignored = GridCompute.acquire()) {
            for (int kind = 0; kind < 4; kind++) {
                CaveCavern settings = new CaveCavern();
                settings.setCoverage(CaveValue.of(0.33));
                settings.setHeight(CaveValue.of(kind == 0 ? 12 : 32));
                if (kind == 2) settings.setTerraces(7);
                if (kind > 0) {
                    CavePillars pillars = new CavePillars();
                    pillars.setSpacing(CaveValue.of(14));
                    pillars.setBiome("test");
                    if (kind < 3) {
                        KList<CavePillarForm> forms = new KList<>();
                        forms.add(new CavePillarForm());
                        pillars.setForms(forms);
                    }
                    settings.setPillars(pillars);
                }
                var shape = new CavernShape(new CaveNoise(CngNoiseFactory.standalone(), 9917L), settings, heights);
                TunnelProgram program = shape.tunnelProgram();
                assertNotNull(program);
                assertTrue(program.room());
                if (kind == 1) {
                    try (var device = AppleMetal.openTerrain()) {
                        assertNotNull(device);
                        checkBand(device, program, -512, 0, 29000192, true);
                    }
                }
                long deadline = System.nanoTime() + 10_000_000_000L;
                while (GridCompute.tunnels(program, -128, 0, 0) == null) {
                    assertTrue("No verified room tile", System.nanoTime() < deadline);
                    Thread.sleep(5);
                }
                int cuts = 0;
                for (int x = -128; x < 0; x += 16) {
                    for (int z = 0; z < 128; z += 16) {
                        var weights = new double[256];
                        java.util.Arrays.fill(weights, 1D);
                        if (z == 16) java.util.Arrays.fill(weights, 0, 96, 0.7D);
                        var columns = CaveLimits.Columns.of(weights);
                        java.util.Arrays.fill(columns.depthMaxY(), 127);
                        java.util.Arrays.fill(columns.topY(), 122);
                        java.util.Arrays.fill(columns.fadeBlocks(), 6D);
                        var limits = new CaveLimits(columns, new HeightBand(0, 127), null, WaterCaveCorridor.NONE, x, z);
                        var lattice = ChunkLattice.covering(x, z, -shape.readsBelow(), 127);
                        Trace expected = new Trace(), actual = new Trace();
                        shape.carveOnCpu(lattice, limits, expected);
                        shape.carve(lattice, limits, actual);
                        assertEquals("Room " + kind + " at " + x + "," + z, expected.events, actual.events);
                        cuts += actual.events.size();
                    }
                }
                assertTrue(cuts > 1000);
            }
        }
    }

    private static final class Trace implements CarveSink {
        private final java.util.ArrayList<Integer> events = new java.util.ArrayList<>();
        public void carve(int x, int y, int z) { events.add((y << 8) | (x << 4) | z); }
        public void carveByPillar(int x, int y, int z) { events.add((1 << 20) | (y << 8) | (x << 4) | z); }
        public void stand(int x, int y, int z, boolean bears) {
            events.add(((bears ? 2 : 3) << 20) | (y << 8) | (x << 4) | z);
        }
    }

    public static void checkRoomBands(GridCompute.TerrainDevice device) {
        // Exercise both a sparse first transfer and a dense packet requiring a continuation.
        checkRoomBands(device, 0.01);
        checkRoomBands(device, 0.33);
    }

    private static void checkRoomBands(GridCompute.TerrainDevice device, double coverage) {
        CaveCavern settings = new CaveCavern();
        settings.setCoverage(CaveValue.of(coverage));
        settings.setHeight(CaveValue.of(32));
        var shape = new CavernShape(new CaveNoise(CngNoiseFactory.standalone(), 9917L), settings, new PillarStands.Heights() {
            public int lowest(double x, double z) { return 0; }
            public int highest(double x, double z) { return 127; }
            public double openness(double x, int y, double z) { return 1; }
        });
        TunnelProgram room = shape.tunnelProgram();
        assertNotNull(room);
        assertTrue(room.room());
        checkBand(device, room, 128, -128, -256, false);
        checkBand(device, room, -512, 0, 29000192, true);
    }

    private static void checkBand(GridCompute.TerrainDevice device, TunnelProgram program,
                                  int x, int y, int z, boolean region) {
        var raw = new TunnelProgram.Masks(region, true);
        assertTrue(device.tunnels(program, x, y, z, raw));
        var packed = raw.compact();
        var accelerated = device.compactTunnels(program, x, y, z, region);
        assertNotNull(accelerated);
        assertEquals(packed.bytes(), accelerated.bytes());
        int count = raw.side() * raw.side() * TunnelProgram.CELLS;
        int deferred = 0, carved = 0, decided = 0;
        for (int i = 0; i < count; i++) {
            assertEquals(raw.possible(i), packed.possible(i));
            assertEquals(raw.decided(i), packed.decided(i));
            assertEquals(raw.mask(i), packed.mask(i));
            assertEquals(raw.possible(i), accelerated.possible(i));
            assertEquals(raw.decided(i), accelerated.decided(i));
            assertEquals(raw.mask(i), accelerated.mask(i));
            if (!packed.decided(i)) deferred++;
            else if (packed.possible(i)) {
                decided++;
                carved += Long.bitCount(packed.mask(i));
            }
        }
        System.out.println(device.api() + (program.room() ? " cavern" : " tunnel") + " cells=" + count + " deferred=" + deferred
                + " decided candidates=" + decided + " carved=" + carved);
        assertTrue(deferred < count / 2);
        if ("Metal".equals(device.api())) assertTrue(deferred > 0);
        if (region) assertTrue(carved > 0);
        for (int dx = 0; dx < raw.side() * 4; dx += 16) {
            for (int dz = 0; dz < raw.side() * 4; dz += 16) {
                assertTrue("chunk " + dx + "," + dz, program.matches(x + dx, y, z + dz, packed));
            }
        }
    }

    @Test
    public void corruptMaskIsRejectedBeforeUse() {
        TunnelProgram program = sampleProgram();
        var masks = new TunnelProgram.Masks(false, true);
        masks.words()[0] = -1L;
        assertFalse(program.verify(-128, 0, 128, masks));
    }

    @Test
    public void aTileWithoutCarvedCellsLeavesTheCheckToTheNextTile() {
        TunnelProgram program = sampleProgram();
        var masks = new TunnelProgram.Masks(false, true);
        int gates = TunnelProgram.CELLS * TunnelProgram.CELLS * TunnelProgram.CELLS;
        // Every cell is left to the CPU, so nothing on this tile can disagree with it.
        java.util.Arrays.fill(masks.words(), gates, masks.words().length, 0x0303030303030303L);
        assertTrue(program.verify(-128, 0, 128, masks.compact()));
        int last = masks.index(-1, 0, -1);
        masks.words()[last] = 1L;
        masks.words()[gates + (last >>> 3)] = 0x0103030303030303L;
        assertTrue(program.matches(-128, 0, 128, masks));
        assertFalse(program.verify(-128, 0, 128, masks.compact()));
        assertFalse(program.verify(-128, 0, 128, masks));
    }
}
