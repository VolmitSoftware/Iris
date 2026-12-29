package art.arcane.iris.generation.hydrology.grid;

public final class FlowAccumulator {
    private FlowAccumulator() {
    }

    public static float[] accumulate(int[] receivers, float[] filled, float[] weights, float saturation) {
        int count = receivers.length;
        if (filled.length != count || weights.length != count) {
            throw new IllegalArgumentException("Accumulation inputs differ in size: receivers=" + count
                    + " filled=" + filled.length + " weights=" + weights.length);
        }
        int[] order = descending(filled);
        float[] accumulation = weights.clone();
        for (int cell : order) {
            float total = Math.min(accumulation[cell], saturation);
            accumulation[cell] = total;
            int receiver = receivers[cell];
            if (receiver < 0) {
                continue;
            }
            if (!(filled[receiver] < filled[cell])) {
                throw new IllegalArgumentException("Receiver " + receiver + " of cell " + cell + " is not strictly lower");
            }
            accumulation[receiver] += total;
        }
        return accumulation;
    }

    /**
     * Stable radix passes on the height alone preserve ascending cell order at equal heights.
     * The order matters even for unrelated branches that meet at the same receiver: adding their
     * fractional weights in a different order can round the sum across a channel threshold.
     */
    static int[] descending(float[] heights) {
        final int bits = 11;
        final int radix = 1 << bits;
        int[] order = new int[heights.length];
        int[] work = new int[heights.length];
        int[] counts = new int[3 * radix];
        for (int cell = 0; cell < heights.length; cell++) {
            int key = descendingKey(heights[cell]);
            counts[key & (radix - 1)]++;
            counts[radix + ((key >>> bits) & (radix - 1))]++;
            counts[2 * radix + (key >>> (2 * bits))]++;
        }
        for (int pass = 0; pass < 3; pass++) {
            int offset = pass * radix;
            int position = 0;
            for (int i = offset; i < offset + radix; i++) {
                int amount = counts[i];
                counts[i] = position;
                position += amount;
            }
            int shift = pass * bits;
            for (int i = 0; i < heights.length; i++) {
                int cell = pass == 0 ? i : work[i];
                int bucket = (descendingKey(heights[cell]) >>> shift) & (radix - 1);
                order[counts[offset + bucket]++] = cell;
            }
            int[] previous = work;
            work = order;
            order = previous;
        }
        return work;
    }

    private static int descendingKey(float height) {
        // Invert the signed ascending key, then bias the sign bit for unsigned digits.
        return CellHeap.sortable(height) ^ Integer.MAX_VALUE;
    }
}
