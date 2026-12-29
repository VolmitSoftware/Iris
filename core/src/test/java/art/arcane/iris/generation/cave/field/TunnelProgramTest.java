package art.arcane.iris.generation.cave.field;

import art.arcane.iris.generation.cave.CaveTunnel;
import art.arcane.iris.generation.cave.CaveTunnelCoverage;
import art.arcane.iris.generation.cave.CaveValue;
import art.arcane.iris.generation.noise.IrisGeneratorStyle;
import art.arcane.iris.generation.noise.NoiseStyle;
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
    public void corruptMaskIsRejectedBeforeUse() {
        TunnelProgram program = sampleProgram();
        var masks = new TunnelProgram.Masks(false, true);
        masks.words()[0] = -1L;
        assertFalse(program.verify(-128, 0, 128, masks));
    }
}
