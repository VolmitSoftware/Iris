package art.arcane.iris.studio.map;

import art.arcane.iris.studio.map.components.TileType;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class MapHoverCardTest {
    @Test public void teleportHintFollowsOverlayAvailabilityInBothHoverModes() {
        var teleport = new MapHoverCard.Hint("Ctrl+Click", "Teleport");
        for (boolean detailed : new boolean[]{false, true}) {
            for (boolean overlay : new boolean[]{false, true}) {
                var hints = MapHoverCard.of(null, null, null, TileType.BIOME, detailed, overlay, 0, 0).hints();
                assertEquals(overlay, hints.contains(teleport));
                assertEquals(!detailed, hints.contains(new MapHoverCard.Hint("Shift", "More")));
                assertTrue(hints.contains(new MapHoverCard.Hint("Alt+Click", "Open file")));
            }
        }
    }
}
