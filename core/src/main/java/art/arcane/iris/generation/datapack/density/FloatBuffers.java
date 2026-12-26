package art.arcane.iris.generation.datapack.density;

/** Arrays to borrow and give back, by powers of two, so that sampling allocates nothing once it is warm. One per thread. */
final class FloatBuffers {
    private final float[][][] free = new float[32][4][];
    private final int[] count = new int[32];
    private long bytes;

    /** An array of at least {@code size} values with any content. */
    float[] take(int size) {
        int level = level(size);
        if (count[level] == 0) {
            bytes += (long) Float.BYTES << level;
            return new float[1 << level];
        }
        int last = --count[level];
        float[] buffer = free[level][last];
        free[level][last] = null;
        return buffer;
    }

    void give(float[] buffer) {
        int level = level(buffer.length);
        int index = count[level]++;
        if (index == free[level].length) {
            float[][] grown = new float[index * 2][];
            System.arraycopy(free[level], 0, grown, 0, index);
            free[level] = grown;
        }
        free[level][index] = buffer;
    }

    /** The size of all arrays so far, also of those that are borrowed. */
    long bytes() {
        return bytes;
    }

    private static int level(int size) {
        return size <= 1 ? 0 : 32 - Integer.numberOfLeadingZeros(size - 1);
    }
}
