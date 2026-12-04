package art.arcane.iris.world.pregen;

import art.arcane.volmlib.util.collection.KList;
import art.arcane.volmlib.util.math.PowerOfTwoCoordinates;
import art.arcane.volmlib.util.math.Position2;
import org.junit.Test;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

/**
 * The chunk order inside a region, checked on the order functions themselves: the order cache is static, so going
 * through it would test whatever an earlier caller left there.
 */
public class PregenTaskOrderTest {
    private static final int REGION_CHUNKS = 1024;
    private static final int REGION_WIDTH = 32;
    /** Pull keys no other test asks for, so a lookup is always a cache miss; it keeps counting across runs in one JVM. */
    private static final AtomicInteger UNCACHED_PULL = new AtomicInteger(5_000_000);

    @Test
    public void pullInsideTheRegionStartsThereAndSpiralsOutward() {
        int[][] pulls = {{0, 5}, {5, 0}, {31, 5}, {5, 31}, {13, 17}};
        for (int[] pull : pulls) {
            List<Position2> order = unpack(PregenTask.computeOrder(pull[0], pull[1]));

            assertCoversTheRegionOnce(order);
            assertEquals(new Position2(pull[0], pull[1]), order.getFirst());
            int previousRing = 0;
            for (Position2 position : order) {
                int ring = Math.max(Math.abs(position.getX() - pull[0]), Math.abs(position.getZ() - pull[1]));
                assertTrue("ring " + ring + " after " + previousRing, ring >= previousRing);
                previousRing = ring;
            }
        }
    }

    @Test
    public void pullOutsideTheRegionVisitsLatticesInTurnNearestFirst() {
        int[][] pulls = {{-32, 0}, {40, -7}, {-5, 100}};
        for (int[] pull : pulls) {
            Position2 target = new Position2(pull[0], pull[1]);
            List<Position2> order = unpack(PregenTask.computeOrder(pull[0], pull[1]));

            assertCoversTheRegionOnce(order);
            for (int index = 1; index < order.size(); index++) {
                Position2 previous = order.get(index - 1);
                Position2 current = order.get(index);
                int previousLattice = PregenTask.latticeClass(previous);
                int currentLattice = PregenTask.latticeClass(current);
                assertTrue(currentLattice >= previousLattice);
                if (currentLattice == previousLattice) {
                    assertTrue(current.distance(target) >= previous.distance(target));
                }
            }
        }
    }

    @Test
    public void latticesAreNumberedRowByRow() {
        assertEquals(0, PregenTask.latticeClass(new Position2(8, -4)));
        assertEquals(1, PregenTask.latticeClass(new Position2(0, 1)));
        assertEquals(PregenTask.CHUNK_LATTICE_STRIDE, PregenTask.latticeClass(new Position2(1, 0)));
        assertEquals(PregenTask.CHUNK_LATTICE_STRIDE * PregenTask.CHUNK_LATTICE_STRIDE - 1,
                PregenTask.latticeClass(new Position2(-1, -1)));
    }

    @Test
    public void orderCacheServesTheSameOrderAgain() {
        int pullX = UNCACHED_PULL.incrementAndGet();

        int[] first = PregenTask.orderForPull(pullX, 0);

        assertNotNull(first);
        assertArrayEquals(PregenTask.computeOrder(pullX, 0), first);
        assertSame(first, PregenTask.orderForPull(pullX, 0));
    }

    @Test
    public void orderCacheKeepsOnlyTheMostRecentOrders() {
        for (int index = 0; index < PregenTask.MAX_CACHED_ORDERS + 16; index++) {
            PregenTask.orderForPull(UNCACHED_PULL.incrementAndGet(), 0);
        }

        assertEquals(PregenTask.MAX_CACHED_ORDERS, PregenTask.cachedOrderCount());
    }

    @Test
    public void regionWithoutATaskPullsTowardTheWorldOrigin() {
        assertEquals(new Position2(32, 0), firstChunk((s) -> PregenTask.iterateRegion(1, 0, s)));
        assertEquals(new Position2(0, 32), firstChunk((s) -> PregenTask.iterateRegion(0, 1, s)));
        assertEquals(new Position2(-4, 0), firstChunk((s) -> PregenTask.iterateRegion(-1, 0, s)));
    }

    @Test
    public void neighbouringRegionsPullTowardTheTaskCenter() {
        PregenTask task = PregenTask.builder().radiusX(1000).radiusZ(1000).build();

        assertEquals(new Position2(32, 0), firstChunk((s) -> task.iterateChunks(1, 0, s)));
        assertEquals(new Position2(-4, 0), firstChunk((s) -> task.iterateChunks(-1, 0, s)));
        assertEquals(new Position2(0, 32), firstChunk((s) -> task.iterateChunks(0, 1, s)));
        assertEquals(new Position2(0, -4), firstChunk((s) -> task.iterateChunks(0, -1, s)));
    }

    @Test
    public void zeroRadiusIsRejected() {
        assertThrows(IllegalArgumentException.class, () -> PregenTask.builder().radiusX(0).radiusZ(1).build());
        assertThrows(IllegalArgumentException.class, () -> PregenTask.builder().radiusX(1).radiusZ(0).build());
    }

    @Test
    public void exhaustedRegionOrderRefusesAnotherRegion() {
        Iterator<long[]> order = PregenTask.builder().radiusX(1).radiusZ(1).build().regionOrder();
        while (order.hasNext()) {
            order.next();
        }

        assertThrows(NoSuchElementException.class, order::next);
    }

    @Test
    public void interleavedTraversalFlagsEachRegionsFirstAndLastChunk() {
        PregenTask task = PregenTask.builder().radiusX(1000).radiusZ(1000).build();
        Map<Long, List<boolean[]>> flagsByRegion = new HashMap<>();

        task.iterateAllChunksInterleaved((regionX, regionZ, chunkX, chunkZ, first, last) -> {
            flagsByRegion.computeIfAbsent(((long) regionX << 32) ^ (regionZ & 0xffffffffL), ignored -> new ArrayList<>())
                    .add(new boolean[]{first, last});
            return true;
        });

        assertEquals(16, flagsByRegion.size());
        for (List<boolean[]> flags : flagsByRegion.values()) {
            for (int index = 0; index < flags.size(); index++) {
                assertEquals(index == 0, flags.get(index)[0]);
                assertEquals(index == flags.size() - 1, flags.get(index)[1]);
            }
        }
    }

    @Test
    public void interleavedTraversalStopsWhenTheConsumerSaysSo() {
        PregenTask task = PregenTask.builder().radiusX(1000).radiusZ(1000).build();
        AtomicInteger visited = new AtomicInteger();

        task.iterateAllChunksInterleaved((regionX, regionZ, chunkX, chunkZ, first, last) -> visited.incrementAndGet() < 5);

        assertEquals(5, visited.get());
    }

    private interface Traversal {
        void run(art.arcane.volmlib.util.math.Spiraled consumer);
    }

    private static Position2 firstChunk(Traversal traversal) {
        KList<Position2> order = new KList<>();
        traversal.run((x, z) -> order.add(new Position2(x, z)));
        assertFalse(order.isEmpty());
        return order.getFirst();
    }

    private static List<Position2> unpack(int[] packed) {
        List<Position2> positions = new ArrayList<>(packed.length);
        for (int value : packed) {
            positions.add(new Position2(PowerOfTwoCoordinates.unpackLocal32X(value), PowerOfTwoCoordinates.unpackLocal32Z(value)));
        }
        return positions;
    }

    private static void assertCoversTheRegionOnce(List<Position2> order) {
        assertEquals(REGION_CHUNKS, order.size());
        Set<Position2> unique = new HashSet<>();
        for (Position2 position : order) {
            assertTrue(position.getX() >= 0 && position.getX() < REGION_WIDTH);
            assertTrue(position.getZ() >= 0 && position.getZ() < REGION_WIDTH);
            assertTrue(unique.add(position));
        }
    }
}
