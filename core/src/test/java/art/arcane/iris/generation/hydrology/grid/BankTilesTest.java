package art.arcane.iris.generation.hydrology.grid;

import org.junit.Test;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.*;

public class BankTilesTest {
    @Test
    public void simultaneousChunksUseLocalIndicesAndSeparateRows() throws Exception {
        CountDownLatch started = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        CountDownLatch finished = new CountDownLatch(1);
        AtomicInteger calls = new AtomicInteger();
        try (BankTiles tiles = new BankTiles((runs, data) -> {
            int call = calls.incrementAndGet();
            if (call == 1) {
                started.countDown();
                try {
                    if (!release.await(5, TimeUnit.SECONDS)) return null;
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    return null;
                }
            }
            if (call == 3) finished.countDown();
            if (GridCompute.riverPairs(false, 256, runs, data, runs * 256) == 0) return null;
            int[] masks = new int[256 * runs];
            for (int run = 0; run < runs; run++) {
                int first = (int) data[512 + 2 * run];
                int id = (int) data[512 + 2 * runs + first * 9];
                for (int cell = 0; cell < 256; cell++) {
                    masks[cell * runs + run] = id * 256 + (int) (data[2 * cell] + data[2 * cell + 1] * 16);
                }
            }
            return masks;
        })) {
            assertNull(tiles.submit(new int[]{17}, 1, new float[17 * 9]));
            assertNull(tiles.submit(new int[]{3, 3}, 2, new float[27]));
            assertNull(tiles.submit(new int[]{3}, 1, new float[26]));
            var initial = tiles.submit(new int[]{1}, 1, new float[9]);
            assertTrue(started.await(5, TimeUnit.SECONDS));
            assertNull(initial.finish());
            var one = tiles.submit(new int[]{1}, 1, new float[]{7, 0, 0, 0, 0, 0, 0, 0, 0});
            var geometry = new float[9 * 3];
            geometry[0] = 12;
            geometry[18] = 17;
            int[] ends = {2, 3};
            var two = tiles.submit(ends, 2, geometry);
            ends[0] = 1;
            for (int i = 0; i < 7; i++) assertNotNull(tiles.submit(new int[]{1}, 1, new float[9]));
            release.countDown();
            assertTrue(finished.await(5, TimeUnit.SECONDS));
            int[] a = one.finish(), b = two.finish();
            assertEquals(256, a.length);
            assertEquals(512, b.length);
            for (int i = 0; i < 256; i++) {
                assertEquals(7 * 256 + i, a[i]);
                assertEquals(12 * 256 + i, b[2 * i]);
                assertEquals(17 * 256 + i, b[2 * i + 1]);
            }
            assertEquals(3, calls.get());
        } finally {
            release.countDown();
        }
    }
}
