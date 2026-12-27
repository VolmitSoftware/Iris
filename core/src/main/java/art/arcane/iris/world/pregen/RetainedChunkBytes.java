package art.arcane.iris.world.pregen;

/**
 * Heap bytes one retained chunk costs, measured as the least-squares slope of the post-collection live set against
 * the retained chunk count over a pregen run. Other things grow along with that count, so the live set spread over the
 * retained chunks bounds it.
 */
final class RetainedChunkBytes {
    private long samples;
    private double sumCount;
    private double sumBytes;
    private double sumCountSquared;
    private double sumCountBytes;
    private double measured = Double.NaN;
    private double most = Double.POSITIVE_INFINITY;

    synchronized void sample(int retainedChunks, long liveBytes) {
        double count = retainedChunks;
        double bytes = Math.max(0L, liveBytes);
        samples++;
        if (retainedChunks > 0 && bytes > 0D) {
            most = Math.min(most, bytes / count);
        }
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
        return Math.min(measured, most);
    }
}
