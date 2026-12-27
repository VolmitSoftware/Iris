package art.arcane.iris.generation.hydrology.grid;

import java.util.Arrays;

public final class CellHeap {
    private long[] keys;
    private int size;
    /** Whether the top was taken and its place is still free. The next cell mostly belongs near the top, so it goes in there. */
    private boolean taken;

    public CellHeap(int capacity) {
        keys = new long[Math.max(1, capacity)];
    }

    public static int sortable(float value) {
        int bits = Float.floatToIntBits(value);
        return bits ^ ((bits >> 31) & 0x7fffffff);
    }

    public boolean isEmpty() {
        return size == (taken ? 1 : 0);
    }

    public void push(float priority, int cell) {
        long key = ((long) sortable(priority) << 32) | (cell & 0xffffffffL);
        if (taken) {
            taken = false;
            sink(key);
            return;
        }
        if (size == keys.length) {
            keys = Arrays.copyOf(keys, size * 2);
        }
        int index = size++;
        while (index > 0) {
            int parent = (index - 1) >>> 1;
            if (keys[parent] <= key) {
                break;
            }
            keys[index] = keys[parent];
            index = parent;
        }
        keys[index] = key;
    }

    public int pop() {
        if (taken) {
            sink(keys[--size]);
        }
        taken = true;
        return (int) keys[0];
    }

    /** Puts a key in from the free place at the top. */
    private void sink(long key) {
        int index = 0;
        int half = size >>> 1;
        while (index < half) {
            int child = 2 * index + 1;
            if (child + 1 < size && keys[child + 1] < keys[child]) {
                child++;
            }
            if (key <= keys[child]) {
                break;
            }
            keys[index] = keys[child];
            index = child;
        }
        keys[index] = key;
    }
}
