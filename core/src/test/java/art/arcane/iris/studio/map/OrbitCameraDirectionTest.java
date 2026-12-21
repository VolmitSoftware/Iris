package art.arcane.iris.studio.map;

import org.junit.Test;
import static org.junit.Assert.*;

public class OrbitCameraDirectionTest {
    @Test
    public void horizontalOrbitFollowsDragWithoutChangingPitchPivotOrZoom() {
        var start = OrbitCamera.START;
        var right = start.orbitedBy(25, 0, OrbitLimits.DEFAULT);
        var left = start.orbitedBy(-25, 0, OrbitLimits.DEFAULT);
        assertTrue(right.yaw() < start.yaw());
        assertTrue(left.yaw() > start.yaw());
        assertEquals(start.yaw(), right.orbitedBy(-25, 0, OrbitLimits.DEFAULT).yaw(), 1e-12);
        assertEquals(start.pitch(), right.pitch(), 0);
        assertEquals(start.zoom(), right.zoom(), 0);
        assertEquals(start.pivot(), right.pivot());
        assertTrue(start.orbitedBy(0, 25, OrbitLimits.DEFAULT).pitch() > start.pitch());
    }
}
