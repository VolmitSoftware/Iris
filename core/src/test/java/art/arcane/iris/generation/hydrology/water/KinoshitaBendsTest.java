package art.arcane.iris.generation.hydrology.water;

import art.arcane.iris.generation.hydrology.config.IrisMeanderShape;
import org.junit.Test;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class KinoshitaBendsTest {
    private static final double LENGTH = 800D;
    private static final double HALF_WIDTH = 4D;
    private static final HydrologyTier.Meander BENDS = new HydrologyTier.Meander(IrisMeanderShape.KINOSHITA, 72f, 11f, 0.45f, 0.03f, 0.06f, 0.08f,
            0.22f, 38f, 230f);

    @Test
    public void theSameSeedBendsTheSameWay() {
        assertArrayEquals(KinoshitaBends.offsets(LENGTH, BENDS, HALF_WIDTH, 1D, 7L), KinoshitaBends.offsets(LENGTH, BENDS, HALF_WIDTH, 1D, 7L), 0D);
    }

    @Test
    public void aLongerReachSharesItsStart() {
        double[] shorter = KinoshitaBends.offsets(LENGTH / 2D, BENDS, HALF_WIDTH, 1D, 7L);
        double[] longer = KinoshitaBends.offsets(LENGTH, BENDS, HALF_WIDTH, 1D, 7L);
        for (int block = 0; block < shorter.length; block++) {
            assertEquals("block " + block, shorter[block], longer[block], 1e-9);
        }
    }

    @Test
    public void anotherSeedBendsDifferently() {
        double[] first = KinoshitaBends.offsets(LENGTH, BENDS, HALF_WIDTH, 1D, 7L);
        double[] second = KinoshitaBends.offsets(LENGTH, BENDS, HALF_WIDTH, 1D, 8L);
        assertFalse(java.util.Arrays.equals(first, second));
    }

    @Test
    public void theBendsStartOnTheValleyLine() {
        assertEquals(0D, KinoshitaBends.offsets(LENGTH, BENDS, HALF_WIDTH, 1D, 7L)[0], 0D);
    }

    @Test
    public void lowlandBendsWindAndStayInsideTheValley() {
        double[] offsets = KinoshitaBends.offsets(LENGTH, BENDS, HALF_WIDTH, 1D, 7L);
        double wavelength = KinoshitaBends.wavelength(BENDS, HALF_WIDTH);
        assertTrue("sinuosity " + sinuosity(offsets), sinuosity(offsets) > 1.15D);
        assertTrue("drift " + widest(offsets), widest(offsets) < wavelength);
    }

    @Test
    public void smallerBendsWindLess() {
        double full = sinuosity(KinoshitaBends.offsets(LENGTH, BENDS, HALF_WIDTH, 1D, 7L));
        double damped = sinuosity(KinoshitaBends.offsets(LENGTH, BENDS, HALF_WIDTH, 0.3D, 7L));
        assertTrue("full " + full + " damped " + damped, damped < 1.05D && full > damped);
    }

    private static double sinuosity(double[] offsets) {
        double length = 0D;
        for (int block = 1; block < offsets.length; block++) {
            length += Math.hypot(1D, offsets[block] - offsets[block - 1]);
        }
        return length / (offsets.length - 1);
    }

    private static double widest(double[] offsets) {
        double widest = 0D;
        for (double offset : offsets) {
            widest = Math.max(widest, Math.abs(offset));
        }
        return widest;
    }
}
