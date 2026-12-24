package art.arcane.iris.generation.hydrology.underground;

import org.junit.Test;

import java.util.List;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class PassageWalkerTest {
    private static final PassageWalker.Bends STRAIGHT = new PassageWalker.Bends(0D, 100D, 0D, 0D, 40D, 0D, 20D);

    /** Leads east and refuses everything a test tells it to. */
    private static PassageWalker.Guide east(PassageGround ground) {
        return new PassageWalker.Guide() {
            @Override
            public double lead(float x, float z, double heading) {
                return 0D;
            }

            @Override
            public boolean enter(List<float[]> stations, float x, float z, float walked) {
                return ground.open(x, z);
            }
        };
    }

    @FunctionalInterface
    private interface PassageGround {
        boolean open(float x, float z);
    }

    @Test
    public void openGroundGivesTheWholeLength() {
        List<float[]> stations = PassageWalker.walk(0f, 0f, 0D, 100f, STRAIGHT, east((x, z) -> true));
        assertEquals(26, stations.size());
        assertEquals(100f, stations.getLast()[0], 0.01f);
        assertEquals(0f, stations.getLast()[1], 0.01f);
    }

    @Test
    public void walkTurnsAsideFromABlockedWay() {
        List<float[]> stations = PassageWalker.walk(0f, 0f, 0D, 120f, STRAIGHT, east((x, z) -> x < 40f || x > 60f || Math.abs(z) > 10f));
        assertTrue("reached " + stations.getLast()[0], stations.getLast()[0] > 60f);
        for (float[] station : stations) {
            assertTrue(station[0] < 40f || station[0] > 60f || Math.abs(station[1]) > 10f);
        }
    }

    @Test
    public void walkEndsWhereNothingIsOpen() {
        List<float[]> stations = PassageWalker.walk(0f, 0f, 0D, 120f, STRAIGHT, new PassageWalker.Guide() {
            @Override
            public double lead(float x, float z, double heading) {
                return 0D;
            }

            @Override
            public boolean enter(List<float[]> walked, float x, float z, float length) {
                return x < 41f && PassageWalker.apart(walked, 0, x, z, 3f) && Math.abs(z) < 3f;
            }
        });
        assertEquals(40f, stations.getLast()[0], 1f);
        assertEquals(11, stations.size());
    }

    @Test
    public void bendsWindTheWay() {
        PassageWalker.Bends bends = new PassageWalker.Bends(Math.toRadians(50D), 80D, 0D, 0D, 40D, 0D, 10D);
        float widest = 0f;
        for (float[] station : PassageWalker.walk(0f, 0f, 0D, 200f, bends, east((x, z) -> true))) {
            widest = Math.max(widest, Math.abs(station[1]));
        }
        assertTrue("widest " + widest, widest > 6f);
    }

    @Test
    public void smoothingKeepsTheEnds() {
        float[] smooth = PassageWalker.smoothed(new float[]{0f, 8f, 0f, 8f, 4f}, 2);
        assertEquals(0f, smooth[0], 0f);
        assertEquals(4f, smooth[4], 0f);
        assertTrue(smooth[1] < 8f && smooth[2] > 0f);
        float[] line = {0f, 1f, 2f, 3f};
        assertArrayEquals(line, PassageWalker.smoothed(line, 3), 1.0E-6f);
    }

    @Test
    public void apartIgnoresTheLastStations() {
        List<float[]> stations = List.of(new float[]{0f, 0f}, new float[]{4f, 0f}, new float[]{8f, 0f});
        assertTrue(PassageWalker.apart(stations, 1, 9f, 0f, 4.5f));
        assertFalse(PassageWalker.apart(stations, 0, 9f, 0f, 4.5f));
    }
}
