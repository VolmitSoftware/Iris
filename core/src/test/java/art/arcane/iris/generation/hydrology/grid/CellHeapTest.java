package art.arcane.iris.generation.hydrology.grid;

import org.junit.Test;

import java.util.Comparator;
import java.util.PriorityQueue;
import java.util.SplittableRandom;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class CellHeapTest {
    @Test
    public void cellsComeOutByPriorityAndThenByNumber() {
        SplittableRandom random = new SplittableRandom(5L);
        for (int round = 0; round < 200; round++) {
            CellHeap heap = new CellHeap(1 + random.nextInt(8));
            PriorityQueue<Entry> expected = new PriorityQueue<>(Comparator.comparingDouble(Entry::priority).thenComparingInt(Entry::cell));
            int pushes = random.nextInt(1, 6);
            for (int step = 0; step < 500; step++) {
                if (expected.isEmpty() || random.nextInt(6) < pushes) {
                    Entry entry = new Entry(random.nextInt(-40, 40) / 4f, step);
                    heap.push(entry.priority(), entry.cell());
                    expected.add(entry);
                } else {
                    assertEquals(expected.remove().cell(), heap.pop());
                }
                assertEquals(expected.isEmpty(), heap.isEmpty());
            }
            while (!expected.isEmpty()) {
                assertEquals(expected.remove().cell(), heap.pop());
            }
            assertTrue(heap.isEmpty());
        }
    }

    private record Entry(float priority, int cell) {
    }
}
