package art.arcane.iris.probe.cave;

/** Splits a line of samples into runs of one key. */
public final class CaveRuns {
    private CaveRuns() {
    }

    @FunctionalInterface
    public interface Sink {
        /** {@code cut} marks a run that touches an end of the line, so its true length is at least {@code length}. */
        void run(int key, int start, int length, boolean cut);
    }

    public static void scan(int[] keys, int count, Sink sink) {
        int start = 0;
        for (int index = 1; index <= count; index++) {
            if (index < count && keys[index] == keys[start]) {
                continue;
            }
            sink.run(keys[start], start, index - start, start == 0 || index == count);
            start = index;
        }
    }
}
