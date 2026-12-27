package art.arcane.iris.generation.memory;

/**
 * The chunks the generator works on at one time. A cache that keeps fewer of them gains nothing: every question about a
 * chunk that is not finished yet builds the same answer again.
 */
public final class ChunksInFlight {
    /** Every thread reads its chunk and the eight around it. */
    public static final int COUNT = 9 * Math.max(1, Runtime.getRuntime().availableProcessors());

    private ChunksInFlight() {
    }

    /**
     * The room for them in a cache whose {@code entries} weigh {@code bytes} together.
     */
    public static long bytes(long bytes, long entries) {
        return entries <= 0L ? 0L : Math.ceilDiv(bytes, entries) * COUNT;
    }
}
