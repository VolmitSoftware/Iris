package art.arcane.iris.probe.cave;

import java.util.Arrays;
import java.util.Map;
import java.util.TreeMap;

/** Counts of block state ids. */
public final class CaveCounter {
    private long[] counts = new long[64];

    void add(int id, long times) {
        if (id >= counts.length) {
            counts = Arrays.copyOf(counts, Math.max(id + 1, counts.length * 2));
        }
        counts[id] += times;
    }

    void merge(CaveCounter other) {
        for (int id = 0; id < other.counts.length; id++) {
            if (other.counts[id] != 0L) {
                add(id, other.counts[id]);
            }
        }
    }

    public Map<String, Long> byName(CaveBlocks blocks) {
        Map<String, Long> names = new TreeMap<>();
        for (int id = 0; id < counts.length; id++) {
            if (counts[id] != 0L) {
                names.merge(blocks.block(id).name(), counts[id], Long::sum);
            }
        }
        return names;
    }
}
