package art.arcane.iris.generation.terrain;

import art.arcane.volmlib.util.noise.NoiseGenerator;
import art.arcane.volmlib.util.noise.NoiseType;
import org.junit.Test;

import java.util.Random;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class CarvingCeilingTest {
    private static final int LEVEL = 40;
    private static final int VARIATION = 26;
    private static final long SEED = 91L;

    @Test
    public void everyHeightLooksUpWhatTheFullNoiseWouldTellIt() {
        CarvingCeiling ceiling = new CarvingCeiling(LEVEL, VARIATION, SEED);
        NoiseGenerator noise = NoiseType.SIMPLEX.create(SEED ^ 0x632BE59BD9B4E019L);
        Random random = new Random(7L);
        int patches = 0;
        for (int column = 0; column < 4_000; column++) {
            int x = random.nextInt(200_001) - 100_000;
            int z = random.nextInt(200_001) - 100_000;
            boolean above = false;
            for (int y = LEVEL - VARIATION - 2; y <= LEVEL + VARIATION + 2; y++) {
                int expected = y;
                if (Math.abs(y - LEVEL) <= VARIATION) {
                    double edge = VARIATION * (0.76 * noise.noiseSigned(x * 1.1, z * 1.1) + 0.24 * noise.noiseSigned(x * 5.3, z * 5.3))
                            + VARIATION * 0.32 * noise.noiseSigned(x * 11.0, y * 16.0, z * 11.0);
                    expected = y <= LEVEL + Math.round(Math.clamp(edge, -VARIATION, VARIATION)) ? Math.min(y, LEVEL) : LEVEL + 1;
                    patches += above && expected <= LEVEL ? 1 : 0;
                    above = expected > LEVEL;
                }
                assertEquals("x=" + x + " y=" + y + " z=" + z, expected, ceiling.lookupY(x, y, z));
            }
        }
        assertTrue(patches + " patches of the lower side above the edge", patches > 100);
    }
}
