package art.arcane.iris.world.history;

import org.junit.Test;

import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

public class FloatingBiomeOverlayTest {
    @Test
    public void volumeFollowsTheQuartAnchorAndLastWriterWhileSurfaceUsesTheHighestWrite() {
        FloatingBiomeOverlay overlay = new FloatingBiomeOverlay(16);
        FloatingBiomeOverlay.Identity first = new FloatingBiomeOverlay.Identity("first", "region");
        FloatingBiomeOverlay.Identity second = new FloatingBiomeOverlay.Identity("second", "region");
        overlay.record(0, 8, 0, first);
        overlay.record(0, 9, 0, second);
        overlay.record(1, 8, 1, second);
        assertEquals(first, overlay.volumeAt(3, 11, 3));
        overlay.record(0, 8, 0, second);
        assertEquals(second, overlay.volumeAt(3, 11, 3));
        assertNull(overlay.volumeAt(4, 8, 0));
        overlay.retainHighestSurfaces((x, z) -> x == 0 ? 9 : 12);
        assertEquals(second, overlay.surfaceAt(0, 0));
        assertEquals(9, overlay.surfaceYAt(0, 0));
        assertNull(overlay.surfaceAt(1, 1));
        assertEquals(-1, overlay.surfaceYAt(1, 1));
        assertThrows(IllegalArgumentException.class, () -> overlay.record(16, 8, 0, first));
        assertThrows(IllegalArgumentException.class, () -> overlay.volumeAt(0, 16, 0));
    }

    @Test
    public void aColumnHoldsAnIslandOnlyWhereAQuartAnchorWasWritten() {
        FloatingBiomeOverlay overlay = new FloatingBiomeOverlay(16);
        FloatingBiomeOverlay.Identity island = new FloatingBiomeOverlay.Identity("island", "region");
        overlay.record(12, 4, 8, island);
        overlay.record(5, 4, 4, island);
        for (FloatingBiomeOverlay read : List.of(overlay, overlay.copy())) {
            for (int x = 0; x < 16; x++) {
                for (int z = 0; z < 16; z++) {
                    boolean any = false;
                    for (int y = 0; y < 16; y++) {
                        any |= read.volumeAt(x, y, z) != null;
                    }
                    assertEquals(x + ", " + z, any, read.hasVolumeAt(x, z));
                }
            }
            assertTrue(read.hasVolumeAt(15, 11));
        }
    }
}
