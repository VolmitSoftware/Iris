package art.arcane.iris.world.pregen;

/**
 * Heap bytes one retained chunk costs, measured as the least-squares slope of the post-collection live set against
 * the retained chunk count over a pregen run.
 */
final class RetainedChunkBytes {
    private long samples;
    private double sumCount;
    private double sumBytes;
    private double sumCountSquared;
    private double sumCountBytes;
    private double measured = Double.NaN;

    synchronized void sample(int retainedChunks, long liveBytes) {
        double count = retainedChunks;
        double bytes = liveBytes;
        samples++;
        sumCount += count;
        sumBytes += bytes;
        sumCountSquared += count * count;
        sumCountBytes += count * bytes;
        double spread = samples * sumCountSquared - sumCount * sumCount;
        if (samples >= 2L && spread > 0D) {
            double slope = (samples * sumCountBytes - sumCount * sumBytes) / spread;
            if (slope > 0D) {
                measured = slope;
            }
        }
    }

    /**
     * Bytes per retained chunk at the last sample that showed the live set growing with the retained count, or NaN
     * until one has.
     */
    synchronized double perChunk() {
        return measured;
    }
}
