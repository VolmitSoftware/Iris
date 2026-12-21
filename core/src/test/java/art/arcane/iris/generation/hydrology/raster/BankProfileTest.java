package art.arcane.iris.generation.hydrology.raster;

import art.arcane.iris.generation.hydrology.config.IrisBankStyle;
import org.junit.Test;

import static org.junit.Assert.assertEquals;

public class BankProfileTest {
    private static final int SURFACE = 62;

    @Test
    public void lowBanksDoNotGainAnExtraLipFromRoundingOrNoise() {
        for (IrisBankStyle style : IrisBankStyle.values()) {
            assertEquals(SURFACE, BankProfile.levee(style, SURFACE, SURFACE - 3, 0, 0.2, 6));
            assertEquals(SURFACE - 1, BankProfile.levee(style, SURFACE, SURFACE - 3, 0, 0.2, 2));
        }
    }

    @Test
    public void exactCutFloorsToTheBlockCut() {
        for (IrisBankStyle style : IrisBankStyle.values()) {
            for (int ground = SURFACE; ground <= SURFACE + 20; ground += 4) {
                for (double u = 0D; u <= 1D; u += 0.05D) {
                    double cone = 0.4D * u * 24D;
                    int cut = BankProfile.cut(style, SURFACE, ground, u, cone, 0.3D);
                    double exact = BankProfile.exactCut(style, SURFACE, ground, u, cone, 0.3D);
                    assertEquals(style + " u=" + u, cut, (int) Math.floor(exact));
                }
            }
        }
    }

    @Test
    public void exactCutMeetsTheUnroundedGroundAtTheBandEdge() {
        double exactGround = 71.37D;
        for (IrisBankStyle style : IrisBankStyle.values()) {
            assertEquals(style.name(), exactGround, BankProfile.exactCut(style, SURFACE, exactGround, 1D, 8D, 0D), 1e-9D);
        }
    }
}
