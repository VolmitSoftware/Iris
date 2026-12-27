package art.arcane.iris.generation.bake;

import art.arcane.iris.generation.memory.CacheMeter;
import art.arcane.iris.generation.memory.MemoryBudget;
import art.arcane.iris.generation.stream.ProvisionalSampling;
import art.arcane.volmlib.util.stream.ProceduralStream;
import org.junit.Test;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

public class ChunkBakeCacheTest {
    private static final long ROOM = 1L << 24;

    @Test
    public void participantWeighsResidentPlanesAndShrinksUnderALowerLimit() {
        ChunkBakeCache cache = budgeted(new ConstantSource());
        MemoryBudget.Participant participant = cache.participant();
        for (int chunk = 0; chunk < 64; chunk++) {
            cache.complete(BakePlane.HEIGHT, chunk, -chunk);
            cache.complete(BakePlane.REGION, chunk, -chunk);
        }
        long full = participant.weightBytes();
        assertTrue(full > 64L * (256L * Double.BYTES + 256L * Integer.BYTES));

        participant.limit(full / 8L);

        assertTrue(participant.weightBytes() <= full / 8L);
        assertTrue(cache.census()[BakePlane.PLANES.length] < 64L);
    }

    @Test
    public void bakedColumnsCountAsHitsAndFilledColumnsAsTimedMisses() {
        ChunkBakeCache cache = budgeted(new ConstantSource());
        long[] strip = columns(0, 0, 16, 1);

        cache.fillColumns(BakePlane.NATURAL_HEIGHT, 0, 0, strip, new double[256]);
        cache.fillColumns(BakePlane.NATURAL_HEIGHT, 0, 0, strip, new double[256]);
        cache.complete(BakePlane.NATURAL_HEIGHT, 0, 0);
        cache.complete(BakePlane.NATURAL_HEIGHT, 0, 0);

        CacheMeter meter = cache.participant().meter();
        assertEquals(256L, meter.misses());
        assertEquals(16L + 16L + 256L, meter.hits());
        assertTrue(meter.rebuildNanos() > 0L);
        assertNotNull(cache.readyPlane(BakePlane.NATURAL_HEIGHT, 0, 0, 3));
        assertNull(cache.readyPlane(BakePlane.HEIGHT, 0, 0, 3));
        assertEquals(16L + 16L + 256L + 1L, meter.hits());
    }

    @Test
    public void clearRetiresPlanesThatThreadsStillRemember() {
        ChunkBakeCache cache = budgeted(new ConstantSource());
        double[] before = (double[]) cache.complete(BakePlane.BASE_HEIGHT, 3, -5);
        ChunkPlanes.Plane remembered = cache.planeIfPresent(BakePlane.BASE_HEIGHT, 3, -5);
        assertNotNull(remembered);
        assertSame(before, cache.complete(BakePlane.BASE_HEIGHT, 3, -5));

        cache.clear();

        assertNull(cache.planeIfPresent(BakePlane.BASE_HEIGHT, 3, -5));
        double[] after = (double[]) cache.complete(BakePlane.BASE_HEIGHT, 3, -5);
        assertNotSame(before, after);
        assertEquals(before[17], after[17], 0D);
        assertNotSame(remembered, cache.planeIfPresent(BakePlane.BASE_HEIGHT, 3, -5));
    }

    @Test
    public void passingColumnsAreKeptByTheThreadAndFillNoPlane() {
        ChunkBakeCache cache = budgeted(new ConstantSource());
        int[] lookups = new int[1];
        ProceduralStream<String> scalar = ProceduralStream.of((x, z) -> {
            lookups[0]++;
            return x + " " + z;
        }, (ProceduralStream<String>) null);

        assertEquals("70.0 -9.0", cache.passing(BakePlane.REGION, 70, -9, scalar));
        assertEquals("70.0 -9.0", cache.passing(BakePlane.REGION, 70, -9, scalar));
        assertEquals("-9.0 70.0", cache.passing(BakePlane.REGION, -9, 70, scalar));
        assertEquals("70.0 -9.0", cache.passing(BakePlane.BASE_BIOME, 70, -9, scalar));
        assertEquals(3, lookups[0]);
        assertNull(cache.planeIfPresent(BakePlane.REGION, 4, -1));

        cache.clear();
        cache.passing(BakePlane.REGION, 70, -9, scalar);
        assertEquals(4, lookups[0]);
    }

    @Test
    public void provisionalPassingColumnsAreAskedAgain() {
        ChunkBakeCache cache = budgeted(new ConstantSource());
        int[] lookups = new int[1];
        ProceduralStream<Integer> scalar = ProceduralStream.of((x, z) -> {
            ProvisionalSampling.mark();
            return ++lookups[0];
        }, (ProceduralStream<Integer>) null);

        assertEquals(1, cache.passing(BakePlane.REGION, 1, 2, scalar));
        assertEquals(2, cache.passing(BakePlane.REGION, 1, 2, scalar));
    }

    @Test
    public void aThreadKeepsThePlanesAroundItWhenTheBudgetDropsThem() throws InterruptedException {
        RecordingSource source = new RecordingSource();
        ChunkBakeCache cache = budgeted(source);
        cache.complete(BakePlane.NATURAL_HEIGHT, 0, 0);
        cache.complete(BakePlane.NATURAL_HEIGHT, 1, 0);
        cache.participant().limit(0L);
        Thread elsewhere = new Thread(() -> {
            for (int chunk = 100; chunk < 164; chunk++) {
                cache.complete(BakePlane.NATURAL_HEIGHT, chunk, chunk);
            }
        });
        elsewhere.start();
        elsewhere.join();
        int calls = source.calls;

        cache.complete(BakePlane.NATURAL_HEIGHT, 0, 0);
        cache.complete(BakePlane.NATURAL_HEIGHT, 1, 0);
        cache.complete(BakePlane.HEIGHT, 0, 0);

        assertEquals(calls + 1, source.calls);
        assertNotNull(cache.readyPlane(BakePlane.NATURAL_HEIGHT, 0, 0, 3));
    }

    @Test
    public void releasedEntriesHoldNoPlanes() {
        ChunkPlanes planes = new ChunkPlanes(1, 1);
        ConstantSource source = new ConstantSource();
        for (BakePlane kind : BakePlane.PLANES) {
            planes.complete(kind, source, new CacheMeter());
            assertNotNull(planes.planeIfPresent(kind));
        }

        planes.release();

        for (BakePlane kind : BakePlane.PLANES) {
            assertNull(planes.planeIfPresent(kind));
        }
    }

    @Test
    public void clearLeavesAnEmptyCacheOfTheSameCapacity() {
        ChunkBakeCache cache = budgeted(new ConstantSource());
        int capacity = cache.capacity();
        for (int chunk = 0; chunk < 8; chunk++) {
            cache.complete(BakePlane.HEIGHT, chunk, -chunk);
        }
        assertEquals(8L, cache.census()[BakePlane.PLANES.length]);

        cache.clear();

        assertEquals(0L, cache.census()[BakePlane.PLANES.length]);
        assertEquals(capacity, cache.capacity());
    }

    @Test
    public void rememberedPlanesAnswerOnlyForTheirOwnChunkAndOnlyUntilClear() {
        ChunkBakeCache cache = budgeted(new ConstantSource());
        int[][] chunks = {{0, 0}, {1, 0}, {0, 1}, {4, 0}, {0, 4}, {-4, -4}, {3, 3}, {7, 7}};
        for (int[] chunk : chunks) {
            cache.complete(BakePlane.BASE_HEIGHT, chunk[0], chunk[1]);
        }
        for (int round = 0; round < 2; round++) {
            for (int[] chunk : chunks) {
                ChunkPlanes.Plane plane = cache.planeIfPresent(BakePlane.BASE_HEIGHT, chunk[0], chunk[1]);
                assertEquals(chunk[0] * 1_000D + chunk[1] + 5D, plane.doubleAt(5), 0D);
            }
        }
        assertNull(cache.planeIfPresent(BakePlane.BASE_HEIGHT, 8, 8));

        cache.clear();

        for (int[] chunk : chunks) {
            assertNull(cache.planeIfPresent(BakePlane.BASE_HEIGHT, chunk[0], chunk[1]));
        }
    }

    @Test
    public void fillColumnsComputesOnlyTheMissingRequestedColumnsAndPublishesThem() {
        RecordingSource source = new RecordingSource();
        ChunkBakeCache cache = budgeted(source);
        long[] strip = columns(13, 0, 3, 16);
        double[] target = new double[256];

        cache.fillColumns(BakePlane.NATURAL_HEIGHT, 2, -1, strip, target);

        assertEquals(1, source.calls);
        assertArrayEquals(strip, source.lastMissing);
        ChunkPlanes.Plane plane = cache.planeIfPresent(BakePlane.NATURAL_HEIGHT, 2, -1);
        for (int index = 0; index < 256; index++) {
            boolean requested = (strip[index >>> 6] & (1L << (index & 63))) != 0L;
            assertEquals(requested, plane.ready(index));
            if (requested) {
                assertEquals(RecordingSource.value(2, -1, index), target[index], 0D);
            }
        }

        long[] corner = columns(13, 13, 3, 3);
        long[] wider = columns(10, 13, 6, 3);
        double[] second = new double[256];
        cache.fillColumns(BakePlane.NATURAL_HEIGHT, 2, -1, wider, second);

        assertEquals(2, source.calls);
        long[] expected = new long[4];
        for (int word = 0; word < 4; word++) {
            expected[word] = wider[word] & ~corner[word];
        }
        assertArrayEquals(expected, source.lastMissing);
        for (int index = 0; index < 256; index++) {
            if ((wider[index >>> 6] & (1L << (index & 63))) != 0L) {
                assertEquals(RecordingSource.value(2, -1, index), second[index], 0D);
            }
        }

        cache.fillColumns(BakePlane.NATURAL_HEIGHT, 2, -1, corner, new double[256]);
        assertEquals(2, source.calls);
        assertArrayEquals(columns(13, 0, 3, 16), strip);
        assertArrayEquals(columns(10, 13, 6, 3), wider);
    }

    @Test
    public void fillColumnsReadsCompletedPlanesWithoutRecomputing() {
        RecordingSource source = new RecordingSource();
        ChunkBakeCache cache = budgeted(source);
        cache.complete(BakePlane.REGION, -4, 7);
        Object[] target = new Object[256];

        cache.fillColumns(BakePlane.REGION, -4, 7, columns(0, 0, 16, 3), target);

        assertEquals(1, source.calls);
        assertEquals(RecordingSource.label(-4, 7, 37), target[37]);
        assertNull(target[3 * 16]);
    }

    @Test
    public void fillColumnsHandsBackProvisionalValuesWithoutPublishingThem() {
        RecordingSource source = new RecordingSource();
        source.provisional = true;
        ChunkBakeCache cache = budgeted(source);
        long[] block = columns(4, 4, 2, 2);
        double[] target = new double[256];

        cache.fillColumns(BakePlane.NATURAL_HEIGHT, 0, 0, block, target);

        int index = (4 << 4) | 4;
        assertEquals(RecordingSource.value(0, 0, index), target[index], 0D);
        assertTrue(cache.planeIfPresent(BakePlane.NATURAL_HEIGHT, 0, 0) == null
                || !cache.planeIfPresent(BakePlane.NATURAL_HEIGHT, 0, 0).ready(index));

        source.provisional = false;
        cache.fillColumns(BakePlane.NATURAL_HEIGHT, 0, 0, block, new double[256]);
        assertEquals(2, source.calls);
        assertTrue(cache.planeIfPresent(BakePlane.NATURAL_HEIGHT, 0, 0).ready(index));
    }

    private static ChunkBakeCache budgeted(PlaneSource source) {
        ChunkBakeCache cache = new ChunkBakeCache(source);
        cache.participant().limit(ROOM);
        return cache;
    }

    private static long[] columns(int x0, int z0, int width, int depth) {
        long[] mask = new long[4];
        for (int x = x0; x < x0 + width; x++) {
            for (int z = z0; z < z0 + depth; z++) {
                int index = (z << 4) | x;
                mask[index >>> 6] |= 1L << (index & 63);
            }
        }
        return mask;
    }

    private static final class RecordingSource implements PlaneSource {
        private int calls;
        private long[] lastMissing;
        private boolean provisional;

        private static double value(int chunkX, int chunkZ, int index) {
            return chunkX * 10_000D + chunkZ * 1_000D + index + 0.25D;
        }

        private static String label(int chunkX, int chunkZ, int index) {
            return chunkX + ":" + chunkZ + ":" + index;
        }

        @Override
        public void fill(BakePlane plane, int chunkX, int chunkZ, long[] missing, Object values) {
            calls++;
            lastMissing = missing.clone();
            if (provisional) {
                ProvisionalSampling.mark();
            }
            for (int index = 0; index < 256; index++) {
                if ((missing[index >>> 6] & (1L << (index & 63))) == 0L) {
                    continue;
                }
                if (values instanceof double[] doubles) {
                    doubles[index] = value(chunkX, chunkZ, index);
                } else {
                    ((Object[]) values)[index] = label(chunkX, chunkZ, index);
                }
            }
        }

        @Override
        public boolean mainThread() {
            return false;
        }
    }

    private static final class ConstantSource implements PlaneSource {
        @Override
        public void fill(BakePlane plane, int chunkX, int chunkZ, long[] missing, Object values) {
            if (values instanceof double[] doubles) {
                for (int index = 0; index < 256; index++) {
                    doubles[index] = chunkX * 1_000D + chunkZ + index;
                }
            }
        }

        @Override
        public boolean mainThread() {
            return false;
        }
    }
}
