package art.arcane.iris.world.history;

import java.util.concurrent.atomic.AtomicLongArray;

/** Which chunks of one region have a semantic record. It stays in memory when the records themselves are dropped. */
final class RecordedChunks {
    private static final int WORDS = 1_024 >> 6;

    private final AtomicLongArray recorded = new AtomicLongArray(WORDS);
    private final AtomicLongArray sealed = new AtomicLongArray(WORDS);

    boolean isRecorded(int index) {
        return has(recorded, index);
    }

    boolean isSealed(int index) {
        return has(sealed, index);
    }

    void add(int index, boolean isSealed) {
        recorded.getAndUpdate(index >> 6, word -> word | 1L << index);
        if (isSealed) {
            sealed.getAndUpdate(index >> 6, word -> word | 1L << index);
        }
    }

    private static boolean has(AtomicLongArray chunks, int index) {
        return (chunks.get(index >> 6) & 1L << index) != 0L;
    }
}
