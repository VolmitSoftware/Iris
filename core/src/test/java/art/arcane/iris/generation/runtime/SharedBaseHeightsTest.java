package art.arcane.iris.generation.runtime;

import art.arcane.iris.generation.memory.ChunksInFlight;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class SharedBaseHeightsTest {
    @Test
    public void storedColumnsComeBackWithTheirExactBits() {
        SharedBaseHeights cache = new SharedBaseHeights();
        double height = Math.nextUp(71.25D);

        assertTrue(Double.isNaN(cache.get(12, -40)));
        cache.put(12, -40, height);

        assertEquals(Double.doubleToRawLongBits(height), Double.doubleToRawLongBits(cache.get(12, -40)));
        assertTrue(Double.isNaN(cache.get(-40, 12)));
    }

    @Test
    public void originMissesUntilItIsStored() {
        SharedBaseHeights cache = new SharedBaseHeights();

        assertTrue(Double.isNaN(cache.get(0, 0)));
        cache.put(0, 0, -0D);
        assertEquals(Double.doubleToRawLongBits(-0D), Double.doubleToRawLongBits(cache.get(0, 0)));
    }

    @Test
    public void nonFiniteHeightsAreNeverStored() {
        SharedBaseHeights cache = new SharedBaseHeights();
        cache.put(3, 4, 64D);
        cache.put(3, 4, Double.NaN);
        cache.put(3, 4, Double.POSITIVE_INFINITY);

        assertEquals(64D, cache.get(3, 4), 0D);
    }

    @Test
    public void fullCoordinateDomainKeepsDistinctColumns() {
        int[] coordinates = {0, 1, -1, 1 << 21, -(1 << 21), 30_000_000, -30_000_000,
                Integer.MIN_VALUE, Integer.MAX_VALUE};
        for (int x : coordinates) {
            for (int z : coordinates) {
                SharedBaseHeights cache = new SharedBaseHeights();
                cache.put(x, z, 12D);
                for (int otherX : coordinates) {
                    for (int otherZ : coordinates) {
                        if (x == otherX && z == otherZ) {
                            assertEquals(12D, cache.get(otherX, otherZ), 0D);
                        } else {
                            assertTrue(Double.isNaN(cache.get(otherX, otherZ)));
                        }
                    }
                }
            }
        }
    }

    @Test
    public void aCollidingColumnReplacesTheOldOne() {
        SharedBaseHeights cache = new SharedBaseHeights();
        cache.put(5, 9, 40D);
        cache.put(6, 9, 41D);
        cache.put(7, 9, 42D);

        int stored = 0;
        for (int x = 5; x <= 7; x++) {
            double value = cache.get(x, 9);
            if (!Double.isNaN(value)) {
                assertEquals(35D + x, value, 0D);
                stored++;
            }
        }
        assertTrue(stored >= 1 && stored <= 2);
    }

    @Test
    public void displacedColumnsGrowTheTableOnlyWithinTheLimit() {
        SharedBaseHeights unbudgeted = new SharedBaseHeights();
        SharedBaseHeights budgeted = new SharedBaseHeights();
        budgeted.limit(1L << 22);
        for (int x = 0; x < 1_000; x++) {
            unbudgeted.put(x, 0, x);
            budgeted.put(x, 0, x);
        }

        assertEquals(1, unbudgeted.capacity());
        assertTrue(budgeted.capacity() >= 1_024);
        assertTrue(budgeted.weightBytes() >= 1_024L * (2L * Long.BYTES + Integer.BYTES));
        assertTrue(budgeted.weightBytes() <= 1L << 22);
    }

    @Test
    public void aLowerLimitShrinksTheTableUnderIt() {
        SharedBaseHeights cache = new SharedBaseHeights();
        cache.limit(1L << 22);
        for (int x = 0; x < 1_000; x++) {
            cache.put(x, 0, x);
        }
        long grown = cache.weightBytes();
        int capacity = cache.capacity();

        cache.limit(grown / 4L);

        assertTrue(cache.weightBytes() > 0L);
        assertTrue(cache.weightBytes() <= grown / 4L);
        assertTrue(cache.capacity() < capacity);
    }

    @Test
    public void writersNeverWaitForAFullTable() throws Exception {
        SharedBaseHeights cache = new SharedBaseHeights();
        try (ExecutorService other = Executors.newSingleThreadExecutor()) {
            synchronized (cache) {
                other.submit(() -> {
                    for (int x = 0; x < 100; x++) {
                        cache.put(x, 0, x);
                    }
                }).get(10L, TimeUnit.SECONDS);
            }
        }
    }

    @Test
    public void aTableThatGrowsUnderManyThreadsNeverMixesColumnsUp() throws Exception {
        SharedBaseHeights cache = new SharedBaseHeights();
        cache.limit(1L << 20);
        try (ExecutorService threads = Executors.newFixedThreadPool(4)) {
            List<Future<?>> running = new ArrayList<>();
            for (int thread = 0; thread < 4; thread++) {
                running.add(threads.submit(() -> {
                    ThreadLocalRandom random = ThreadLocalRandom.current();
                    for (int write = 0; write < 50_000; write++) {
                        int x = random.nextInt(-200, 200);
                        int z = random.nextInt(-200, 200);
                        double known = cache.get(x, z);
                        assertTrue(Double.isNaN(known) || known == x * 1_000D + z);
                        cache.put(x, z, x * 1_000D + z);
                    }
                }));
            }
            for (Future<?> each : running) {
                each.get(30L, TimeUnit.SECONDS);
            }
        }

        assertTrue(cache.capacity() > 1_024);
        assertTrue(cache.weightBytes() <= 1L << 20);
    }

    @Test
    public void theNeededBytesHoldTheColumnsOfTheChunksInFlight() {
        SharedBaseHeights cache = new SharedBaseHeights();
        cache.limit(cache.neededBytes());
        for (int column = 0; column < 1 << 21; column++) {
            cache.put(column, column >> 4, column);
        }

        assertTrue(cache.capacity() >= ChunksInFlight.COUNT * 256);
        assertTrue(cache.capacity() < ChunksInFlight.COUNT * 1_024);
    }

    @Test
    public void readsCountAsHitsAndCallerReportedRebuildsAsMisses() {
        SharedBaseHeights cache = new SharedBaseHeights();
        cache.put(1, 2, 3D);
        cache.get(1, 2);
        cache.get(9, 9);
        cache.missed(1L, 500L);

        assertEquals(1L, cache.meter().hits());
        assertEquals(1L, cache.meter().misses());
        assertEquals(500L, cache.meter().rebuildNanos());
    }
}
