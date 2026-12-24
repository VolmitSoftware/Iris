package art.arcane.iris.generation.runtime;

import art.arcane.volmlib.util.interpolation.NoiseBounds;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

public class SharedCornerBoundsTest {
    @Test
    public void storedCornersComeBackAndUnknownCornersMiss() {
        SharedCornerBounds cache = new SharedCornerBounds(1 << 10);
        GeneratorBounds bounds = bounds(12, -40);

        assertNull(cache.get(12, -40));
        assertNull(cache.get(0, 0));
        cache.put(12, -40, bounds);
        cache.put(0, 0, GeneratorBounds.NONE);

        assertSame(bounds, cache.get(12, -40));
        assertSame(GeneratorBounds.NONE, cache.get(0, 0));
    }

    @Test
    public void fullCoordinateDomainKeepsDistinctCorners() {
        int[] coordinates = {0, 1, -1, 1 << 21, -(1 << 21), 30_000_000, -30_000_000, Integer.MIN_VALUE, Integer.MAX_VALUE};
        for (int x : coordinates) {
            for (int z : coordinates) {
                SharedCornerBounds cache = new SharedCornerBounds(2);
                GeneratorBounds bounds = bounds(x, z);
                cache.put(x, z, bounds);
                for (int otherX : coordinates) {
                    for (int otherZ : coordinates) {
                        assertSame(x == otherX && z == otherZ ? bounds : null, cache.get(otherX, otherZ));
                    }
                }
            }
        }
    }

    @Test
    public void aCollidingCornerReplacesTheOldOne() {
        SharedCornerBounds cache = new SharedCornerBounds(2);
        int colliding = 1;
        while (cache.slot(colliding, 0) != cache.slot(0, 0)) {
            colliding++;
        }
        GeneratorBounds replacement = bounds(colliding, 0);

        cache.put(0, 0, bounds(0, 0));
        cache.put(colliding, 0, replacement);

        assertNull(cache.get(0, 0));
        assertSame(replacement, cache.get(colliding, 0));
    }

    @Test(timeout = 20_000L)
    public void concurrentReadersNeverSeeAnotherCornersValue() throws Exception {
        SharedCornerBounds cache = new SharedCornerBounds(8);
        int[] coordinates = {0, 1 << 21, -(1 << 21), 30_000_000, -30_000_000, Integer.MIN_VALUE, Integer.MAX_VALUE};
        CyclicBarrier start = new CyclicBarrier(4);
        List<Callable<Integer>> workers = new ArrayList<>();
        for (int worker = 0; worker < 4; worker++) {
            long seed = 0x9E3779B97F4A7C15L * (worker + 1);
            workers.add(() -> {
                start.await();
                int hits = 0;
                long state = seed;
                for (int step = 0; step < 200_000; step++) {
                    state ^= state << 13;
                    state ^= state >>> 7;
                    state ^= state << 17;
                    int x = coordinates[(int) ((state & Long.MAX_VALUE) % coordinates.length)];
                    int z = coordinates[(int) ((state >>> 10) % coordinates.length)];
                    cache.put(x, z, bounds(x, z));
                    GeneratorBounds known = cache.get(x, z);
                    if (known != null) {
                        hits++;
                        assertEquals(new NoiseBounds(x, z), known.of(0));
                    }
                }
                return hits;
            });
        }
        int hits = 0;
        try (ExecutorService threads = Executors.newFixedThreadPool(4)) {
            for (Future<Integer> result : threads.invokeAll(workers)) {
                hits += result.get();
            }
        }
        assertTrue(hits > 0);
    }

    private static GeneratorBounds bounds(int x, int z) {
        return new GeneratorBounds(new int[]{0}, new NoiseBounds[]{new NoiseBounds(x, z)});
    }
}
