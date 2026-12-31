package art.arcane.iris.generation.noise;

import org.junit.Test;

import java.util.ArrayList;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.junit.Assert.*;

public class SurfaceCacheTest {
    @Test
    public void coordinatesAndSeedsAreExactAndSignedZeroSurvives() {
        var stripes = IrisGenerator.createSurfaceStripes();
        double[] out = {42, 42};
        assertFalse(IrisGenerator.cachedSurface(stripes, 0, 0, 0, out, 0));
        IrisGenerator.storeSurface(stripes, -12, 6, Long.MIN_VALUE, -0D);
        assertFalse(IrisGenerator.cachedSurface(stripes, -12, 6, 0, out, 0));
        assertFalse(IrisGenerator.cachedSurface(stripes, 12, 6, Long.MIN_VALUE, out, 0));
        assertTrue(IrisGenerator.cachedSurface(stripes, -12, 6, Long.MIN_VALUE, out, 1));
        assertEquals(42D, out[0], 0D);
        assertEquals(Long.MIN_VALUE, Double.doubleToRawLongBits(out[1]));
    }

    @Test
    public void concurrentWritersNeverPublishAnotherSeedsHeight() throws Exception {
        var stripes = IrisGenerator.createSurfaceStripes();
        var start = new CyclicBarrier(4);
        try (var pool = Executors.newFixedThreadPool(4)) {
            var jobs = new ArrayList<Future<Void>>();
            for (int i = 1; i <= 4; i++) {
                long seed = i * 0x100000001L;
                jobs.add(pool.submit(() -> {
                    double[] out = new double[1];
                    start.await();
                    for (int j = 0; j < 50_000; j++) {
                        IrisGenerator.storeSurface(stripes, -6, 12, seed, seed * 0.125);
                        if (IrisGenerator.cachedSurface(stripes, -6, 12, seed, out, 0)) {
                            assertEquals(seed * 0.125, out[0], 0D);
                        }
                    }
                    return null;
                }));
            }
            for (var job : jobs) job.get();
        }
    }
}
