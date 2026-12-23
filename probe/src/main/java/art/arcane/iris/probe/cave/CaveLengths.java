package art.arcane.iris.probe.cave;

import java.util.Map;
import java.util.TreeMap;

/** A sample of run lengths in blocks. */
public final class CaveLengths {
    private final TreeMap<Integer, Long> counts = new TreeMap<>();
    private long count;
    private long total;

    public void add(int length) {
        add(length, 1L);
    }

    private void add(int length, long times) {
        counts.merge(length, times, Long::sum);
        count += times;
        total += length * times;
    }

    public void merge(CaveLengths other) {
        other.counts.forEach(this::add);
    }

    public long count() {
        return count;
    }

    public int max() {
        return counts.isEmpty() ? 0 : counts.lastKey();
    }

    public double mean() {
        return count == 0L ? 0D : total / (double) count;
    }

    /** The shortest length that at least this fraction of the runs do not exceed. */
    public int percentile(double fraction) {
        long rank = (long) Math.ceil(fraction * count);
        long seen = 0L;
        for (Map.Entry<Integer, Long> entry : counts.entrySet()) {
            seen += entry.getValue();
            if (seen >= rank) {
                return entry.getKey();
            }
        }
        return 0;
    }

    /** The same over cells, so a run counts as often as it is long. */
    public int cellPercentile(double fraction) {
        double rank = fraction * total;
        long seen = 0L;
        for (Map.Entry<Integer, Long> entry : counts.entrySet()) {
            seen += entry.getKey() * entry.getValue();
            if (seen >= rank) {
                return entry.getKey();
            }
        }
        return 0;
    }
}
