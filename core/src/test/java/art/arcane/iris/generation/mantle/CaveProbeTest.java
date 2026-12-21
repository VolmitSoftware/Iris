package art.arcane.iris.generation.mantle;

import art.arcane.iris.generation.subterrain.SubterrainPosition;
import org.junit.Test;

import java.util.BitSet;

import static org.junit.Assert.*;

public class CaveProbeTest {
    @Test
    public void openingsAreLocalToOneChunkAndUseWorldHeight() {
        BitSet cells = new BitSet();
        cells.set((12 << 8) | (15 << 4) | 3);
        var match = new CaveProbe.Match(new SubterrainPosition(-1, -244, 19), cells, -256);
        assertTrue(match.contains(-1, -244, 19));
        assertFalse(match.contains(-1, -243, 19));
        assertFalse(match.contains(-1, -244, 3));
        assertFalse(match.contains(15, -244, 19));
        assertFalse(match.contains(-1, -257, 19));
    }
}
