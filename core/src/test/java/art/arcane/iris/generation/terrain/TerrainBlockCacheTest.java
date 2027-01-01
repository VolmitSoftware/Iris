package art.arcane.iris.generation.terrain;

import art.arcane.iris.generation.cache.HeapBytes;
import art.arcane.iris.generation.memory.MemoryBudget;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

public class TerrainBlockCacheTest {
    private static final int CELLS = 256;

    @Test
    public void blocksKeepEveryCellAndCountTheirBytesWhileTheyGrow() {
        for (int seed = 0; seed < 24; seed++) {
            List<Integer> order = new ArrayList<>();
            for (int slot = 0; slot < CELLS; slot++) {
                order.add(slot);
            }
            Collections.shuffle(order, new Random(seed));
            Object[] expected = new Object[CELLS];
            int firstSlot = order.getFirst();
            expected[firstSlot] = new Object();
            TerrainBlockCache.Block<Object> block = new TerrainBlockCache.Block<>(firstSlot, expected[firstSlot]);
            for (int count = 1; count <= CELLS; count++) {
                int added = order.get(count - 1);
                if (count > 1) {
                    expected[added] = new Object();
                    assertSame(expected[added], block.putIfAbsent(added, expected[added], CELLS));
                }
                assertSame(expected[added], block.putIfAbsent(added, new Object(), CELLS));
                assertSame(expected[firstSlot], block.putIfAbsent(firstSlot, new Object(), CELLS));
                for (int slot = 0; slot < CELLS; slot++) {
                    assertSame(expected[slot], block.get(slot));
                }
                assertEquals(count, block.size());
                assertEquals(blockBytes(count) + count * 7L, block.weight(value -> 7L));
            }
        }
        assertTrue(blockBytes(48) < blockBytes(49));
    }

    @Test
    public void smallBlocksGetASlotForEveryCellAtOnce() {
        TerrainBlockCache.Block<Object> block = new TerrainBlockCache.Block<>(3, new Object());
        Object second = new Object();
        assertSame(second, block.putIfAbsent(9, second, 16));
        assertSame(second, block.get(9));
        assertEquals(2, block.size());
        assertEquals(shellBytes() + HeapBytes.object(HeapBytes.REFERENCE) + HeapBytes.array(16L, HeapBytes.REFERENCE),
                block.weight(value -> 0L));
    }

    @Test
    public void racingWritersAgreeOnOneValuePerCell() throws Exception {
        int writers = 8;
        try (ExecutorService workers = Executors.newFixedThreadPool(writers)) {
            for (int round = 0; round < 200; round++) {
                TerrainBlockCache.Block<Object> block = new TerrainBlockCache.Block<>(round, new Object());
                CountDownLatch start = new CountDownLatch(1);
                List<Future<Object[]>> pending = new ArrayList<>();
                for (int writer = 0; writer < writers; writer++) {
                    int shift = writer * 37;
                    pending.add(workers.submit(() -> {
                        start.await();
                        Object[] seen = new Object[CELLS];
                        for (int index = 0; index < CELLS; index++) {
                            int slot = index * 73 + shift & CELLS - 1;
                            seen[slot] = block.putIfAbsent(slot, new Object(), CELLS);
                            int earlier = (index >> 1) * 73 + shift & CELLS - 1;
                            assertNotNull(seen[earlier]);
                            assertSame(seen[earlier], block.get(earlier));
                        }
                        return seen;
                    }));
                }
                start.countDown();
                for (Future<Object[]> result : pending) {
                    Object[] seen = result.get(30, TimeUnit.SECONDS);
                    for (int slot = 0; slot < CELLS; slot++) {
                        assertSame(block.get(slot), seen[slot]);
                    }
                }
                assertEquals(CELLS, block.size());
            }
        }
    }

    @Test
    public void cellsAreFoundByTheirPositionOnBothSidesOfZero() {
        for (int shift : new int[]{0, 2}) {
            int step = 1 << shift;
            TerrainBlockCache<String> cache = new TerrainBlockCache<>("Test", shift, value -> 0L, 0L,
                    new MemoryBudget(() -> 1L << 20));
            for (int x = -32; x < 32; x += step) {
                for (int z = -32; z < 32; z += step) {
                    String value = x + "," + z;
                    assertNull(cache.get(x, z));
                    assertSame(value, cache.putIfAbsent(x, z, value));
                    assertSame(value, cache.putIfAbsent(x, z, "late"));
                }
            }
            for (int x = -32; x < 32; x += step) {
                for (int z = -32; z < 32; z += step) {
                    assertEquals(x + "," + z, cache.get(x, z));
                }
            }
            assertEquals((64 / step) * (64 / step), cache.size());
            cache.clear();
            assertEquals(0, cache.size());
            assertNull(cache.get(-32, -32));
        }
    }

    private static long shellBytes() {
        return HeapBytes.object(Integer.BYTES + HeapBytes.references(2L));
    }

    private static long blockBytes(int cells) {
        if (cells == 1) {
            return shellBytes();
        }
        if (cells > 48) {
            return shellBytes() + HeapBytes.object(HeapBytes.REFERENCE) + HeapBytes.array(CELLS, HeapBytes.REFERENCE);
        }
        int length = cells <= 12 ? 16 : cells <= 24 ? 32 : 64;
        return shellBytes() + HeapBytes.object(Integer.BYTES + HeapBytes.references(2L))
                + HeapBytes.array(length, HeapBytes.REFERENCE) + HeapBytes.bytes(length);
    }
}
