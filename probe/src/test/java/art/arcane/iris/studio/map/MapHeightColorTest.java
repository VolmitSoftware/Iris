package art.arcane.iris.studio.map;

import art.arcane.iris.studio.map.components.MapStyle;
import art.arcane.iris.studio.map.components.MapTileRenderer;
import org.junit.Test;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class MapHeightColorTest {
    private static final MapStyle.HeightRange RANGE = new MapStyle.HeightRange(0D, 63D, 160D);

    /** Blocks lie at whole heights, and the highest water block lies at the sea level. */
    @Test
    public void groundThatReachesTheSeaLevelIsDry() {
        assertTrue(isWater(MapTileRenderer.heightColor(62.4D, RANGE)));
        assertFalse(isWater(MapTileRenderer.heightColor(62.6D, RANGE)));
        assertFalse(isWater(MapTileRenderer.heightColor(63D, RANGE)));
    }

    private static boolean isWater(int color) {
        return (color & 255) > (color >> 8 & 255);
    }
}
