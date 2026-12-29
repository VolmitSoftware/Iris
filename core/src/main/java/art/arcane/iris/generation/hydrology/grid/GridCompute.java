package art.arcane.iris.generation.hydrology.grid;

import art.arcane.iris.generation.cave.field.TunnelProgram;

import java.util.SplittableRandom;
import java.util.concurrent.locks.ReentrantLock;

/** One optional compute queue shared by open worlds. A planner never waits for another grid or for driver startup. */
public final class GridCompute {
    static final int RECHECK = -2;
    static final int SURVEY_WORDS = 262144;
    static final int CAPACITY = 192 * 192;
    // The extra dispatch cost on Apple GPUs outweighs drainage on the smaller grids.
    private static final int MIN_DRAINAGE_CELLS = System.getProperty("os.name", "").startsWith("Mac") ? 16384 : 8192;
    private static final System.Logger LOG = System.getLogger(GridCompute.class.getName());
    private static volatile GridCompute current;
    private static int users;
    private final ReentrantLock queue = new ReentrantLock();
    private final Latency drainageLatency = new Latency();
    private final Latency shoreLatency = new Latency();
    private final Latency bankLatency = new Latency();
    private final Latency channelLatency = new Latency();
    private volatile Device device;
    private long grids;
    private long shoreSamples;
    private long surveyedPairs;
    private long channelSamples;
    private volatile boolean channels;
    private volatile boolean banks;
    private volatile boolean surveys;
    private volatile TunnelTiles tiles;

    /**
     * A display GPU may become busy or power limited while a world is open. Back off an
     * individual synchronous operation after four slow calls in a row, then try it again.
     * Budgets approximate the cost of the displaced CPU work and allow a millisecond of
     * scheduling noise. The asynchronous tunnel worker never holds up a chunk.
     */
    static final class Latency {
        private static final long RETRY_NANOS = 10_000_000_000L;
        private volatile long retryAt;
        private int slow;

        boolean ready() {
            long retry = retryAt;
            return retry == 0 || System.nanoTime() - retry >= 0;
        }

        // Only the thread holding the queue lock records a completed call.
        void record(long start, long end, long budget) {
            if (end - start <= Math.max(1_000_000L, budget)) {
                slow = 0;
                retryAt = 0;
            } else if (++slow >= 4) {
                retryAt = end + RETRY_NANOS;
            }
        }
    }

    private GridCompute() {
    }

    public static synchronized Lease acquire() {
        if (users++ == 0 && !off("iris.gpu") && !off("volmlib.gpu") && !off("volmlib.native")) {
            current = new GridCompute();
            Thread.ofPlatform().daemon().name("Iris OpenCL").start(current::start);
        }
        return new Lease();
    }

    private static boolean off(String key) {
        return "off".equalsIgnoreCase(System.getProperty(key, "auto").trim());
    }

    private void start() {
        Device candidate = null;
        try {
            if (this != current) {
                return;
            }
            candidate = OpenClGrid.open();
            if (candidate == null) {
                return;
            }
            verify(candidate);
            boolean precise = verifySurvey(candidate);
            boolean bankSurvey = verifyBanks(candidate);
            boolean channelSurvey = verifyChannels(candidate);
            // Driver discovery and compilation can outlive a short preview. Publish only a
            // verified queue, and never make the closing world wait for initialization.
            queue.lock();
            try {
                if (this == current) {
                    surveys = precise;
                    banks = bankSurvey;
                    channels = channelSurvey;
                    if (candidate.supportsTunnels()) {
                        tiles = new TunnelTiles(this, candidate.exactTunnels());
                    }
                    device = candidate;
                    candidate = null;
                    LOG.log(System.Logger.Level.INFO, "Iris using OpenCL on " + device.name()
                            + (surveys ? " for drainage and shoreline noise" : " for drainage")
                            + (channels ? ", river channels" : "")
                            + (banks ? ", river banks" : "")
                            + (tiles == null ? "" : device.exactTunnels() ? ", tunnel masks" : ", tunnel bounds"));
                }
            } finally {
                queue.unlock();
            }
        } catch (Exception | LinkageError failure) {
            LOG.log(System.Logger.Level.WARNING, "Iris using CPU for grid calculations (" + failure + ")");
        } finally {
            if (candidate != null) {
                candidate.close();
            }
        }
    }

    static void verify(Device device) throws Exception {
        DemGrid test = new DemGrid(-731, 499, 8, 192, 192);
        SplittableRandom random = new SplittableRandom(1234);
        float[] heights = test.values();
        for (int i = 0; i < heights.length; i++) {
            heights[i] = i < heights.length / 2 ? random.nextInt(-3, 4) : (float) random.nextDouble(-256, 512);
        }
        int[] expected = new int[heights.length];
        int[] actual = new int[heights.length];
        D8Router.routeOnCpu(test, heights, 42L, expected);
        device.route(test, heights, 42L, actual);
        int checked = 0;
        for (int i = 0; i < actual.length; i++) {
            if (actual[i] == RECHECK) {
                continue;
            }
            checked++;
            if (actual[i] != expected[i]) {
                throw new IllegalStateException("Drainage self-test failed at cell " + i);
            }
        }
        if (checked < actual.length / 2) {
            throw new IllegalStateException("Drainage self-test returned too few results");
        }
    }

    static boolean route(DemGrid grid, float[] filled, long seed, int[] out) {
        GridCompute compute = current;
        if (compute == null || compute.device == null || filled.length < MIN_DRAINAGE_CELLS || filled.length > CAPACITY
                || !compute.drainageLatency.ready() || !compute.queue.tryLock()) {
            return false;
        }
        try {
            if (compute.device == null) {
                return false;
            }
            long start = System.nanoTime();
            compute.device.route(grid, filled, seed, out);
            compute.drainageLatency.record(start, System.nanoTime(), 40L * filled.length);
            compute.grids++;
            return true;
        } catch (Exception | LinkageError e) {
            compute.disable(e);
            return false;
        } finally {
            compute.queue.unlock();
        }
    }

    static boolean verifySurvey(Device device) {
        ShoreNoise noise = new ShoreNoise(-19283746L, 0.53f);
        float[] values = new float[4096];
        if (noise.parameters == null || !device.survey(noise.parameters, -29875674, 12730, 64, 4, values)) {
            return false;
        }
        for (int i = 0; i < values.length; i++) {
            float expected = noise.at(-29875674 + (i % 64) * 4, 12730 + (i / 64) * 4);
            if (Float.floatToRawIntBits(values[i]) != Float.floatToRawIntBits(expected)) {
                LOG.log(System.Logger.Level.WARNING, "OpenCL shoreline noise failed its precision check. Using CPU for surveys.");
                return false;
            }
        }
        return true;
    }

    static boolean survey(ShoreNoise.Parameters parameters, int x, int z, int width, int step, float[] out) {
        GridCompute compute = current;
        if (compute == null || !compute.surveys || parameters == null || out.length < 4096 || out.length > CAPACITY
                || !compute.shoreLatency.ready() || !compute.queue.tryLock()) {
            return false;
        }
        try {
            long start = System.nanoTime();
            if (compute.device == null || !compute.device.survey(parameters, x, z, width, step, out)) {
                return false;
            }
            compute.shoreLatency.record(start, System.nanoTime(), 20L * out.length);
            compute.shoreSamples += out.length;
            return true;
        } catch (RuntimeException | LinkageError e) {
            compute.disable(e);
            return false;
        } finally {
            compute.queue.unlock();
        }
    }

    static boolean verifyBanks(Device device) {
        // A near wet segment, a dry bank, and a distant segment outside every band.
        float[] sample = {1, 0, 14, 0, 0, 3, 2, 16, 0, 0, 102, 0,
                0, 0, 2, 0, 2, 2, 1, 1, 16,
                8, 0, 10, 0, 2, 2, 1, 1, 16,
                100, 0, 102, 0, 2, 2, 1, 1, 16};
        int[] masks = new int[2];
        return device.banks(sample, 2, 1, 32, masks) && masks[0] == 3 && masks[1] == 2;
    }

    public static boolean canSurveyBanks(long pairs) {
        GridCompute compute = current;
        return pairs >= 60000 && compute != null && compute.banks && compute.bankLatency.ready() && !compute.queue.isLocked();
    }

    public static boolean fitsSurvey(long words, long masks) {
        return words > 0 && words <= SURVEY_WORDS && masks > 0 && masks <= SURVEY_WORDS;
    }

    public static int[] surveyBanks(float[] data, int samples, int runs, int shore) {
        GridCompute compute = current;
        if (compute == null || !compute.banks || !compute.bankLatency.ready() || samples <= 0 || runs <= 0 || shore < 0 || shore > 4096
                || !fitsSurvey(data.length, (long) samples * runs) || !compute.queue.tryLock()) {
            return null;
        }
        try {
            // The rounding allowance of the single-precision bounds applies only within these local coordinates.
            for (float word : data) {
                if (!(Math.abs(word) <= 4096f)) {
                    return null;
                }
            }
            int header = 2 * samples + 8 * runs;
            int segments = (data.length - header) / 9;
            if (segments < 1 || header + segments * 9 != data.length) {
                return null;
            }
            for (int at = 2 * samples; at < header; at += 8) {
                float first = data[at], end = data[at + 1];
                if (first < 0 || end > segments || end <= first || end - first > 16 || first != (int) first || end != (int) end) {
                    return null;
                }
            }
            long start = System.nanoTime();
            int[] result = new int[samples * runs];
            if (compute.device == null || !compute.device.banks(data, samples, runs, shore, result)) {
                return null;
            }
            compute.bankLatency.record(start, System.nanoTime(), (long) samples * segments);
            compute.surveyedPairs += (long) samples * segments;
            return result;
        } catch (RuntimeException | LinkageError e) {
            compute.disable(e);
            return null;
        } finally {
            compute.queue.unlock();
        }
    }

    static boolean verifyChannels(Device device) {
        int a = Float.floatToRawIntBits(-16f);
        int b = Float.floatToRawIntBits(-13f);
        int radius = Float.floatToRawIntBits(1.5f);
        int[] data = {2, 5, 0, 1, 2, a, a, b, a, radius, 0, 0, 1,
                a, a, b, a, radius, 0, 0, 0, a, a, a, b, radius, 0, 1, 0};
        int[] result = new int[16];
        return device.channels(data, -16, -16, 1, 5, result)
                && result[0] == (2 | (3 << 10)) && result[3] == 2 && result[12] == 3 && result[15] == 0;
    }

    public static boolean canSurveyChannels(int entries) {
        GridCompute compute = current;
        return entries >= 8192 && compute != null && compute.channels && compute.channelLatency.ready() && !compute.queue.isLocked();
    }

    /** Each grid cell covers 16 columns and holds a slice of the segment index array. */
    public static int[] surveyChannels(int x, int z, int width, int depth, int[] starts, int[] entries, int[] segments) {
        GridCompute compute = current;
        if (compute == null || !compute.channels || !compute.channelLatency.ready() || width < 1 || depth < 1 || width > 128 || depth > 128
                || starts.length != width * depth + 1 || starts[0] != 0 || starts[starts.length - 1] != entries.length
                || segments.length % 8 != 0 || segments.length > 1023 * 8
                || !fitsSurvey((long) starts.length + entries.length + segments.length, 16L * width * depth)
                || !compute.queue.tryLock()) {
            return null;
        }
        try {
            long start = System.nanoTime();
            int offset = starts.length + entries.length;
            int[] data = new int[offset + segments.length];
            for (int i = 0; i < starts.length; i++) {
                if (i > 0 && starts[i] < starts[i - 1]) {
                    return null;
                }
                data[i] = starts.length + starts[i];
            }
            int at = starts.length;
            for (int entry : entries) {
                if (entry < 0 || entry >= segments.length / 8) {
                    return null;
                }
                data[at++] = entry;
            }
            System.arraycopy(segments, 0, data, offset, segments.length);
            int[] result = new int[16 * width * depth];
            if (compute.device == null || !compute.device.channels(data, x, z, width, offset, result)) {
                return null;
            }
            compute.channelLatency.record(start, System.nanoTime(), 16L * 4 * entries.length);
            compute.channelSamples += result.length;
            return result;
        } catch (RuntimeException | LinkageError e) {
            compute.disable(e);
            return null;
        } finally {
            compute.queue.unlock();
        }
    }

    public static boolean hasTunnels() {
        GridCompute compute = current;
        return compute != null && compute.tiles != null;
    }

    public static void prepareRegion(int chunkX, int chunkZ) {
        GridCompute compute = current;
        TunnelTiles tiles = compute == null ? null : compute.tiles;
        if (tiles != null) {
            tiles.prepareRegion(chunkX, chunkZ);
        }
    }

    public static TunnelProgram.Masks tunnels(TunnelProgram program, int x, int y, int z) {
        GridCompute compute = current;
        TunnelTiles tiles = compute == null ? null : compute.tiles;
        return tiles == null ? null : tiles.lookup(program, x, y, z);
    }

    boolean computeTunnels(TunnelProgram program, int x, int y, int z, TunnelProgram.Masks result) {
        queue.lock();
        try {
            if (device == null || current != this) {
                return false;
            }
            return device.tunnels(program, x, y, z, result);
        } catch (RuntimeException | LinkageError e) {
            disable(e);
            return false;
        } finally {
            queue.unlock();
        }
    }

    private void disable(Throwable failure) {
        if (tiles != null) {
            tiles.close();
            tiles = null;
        }
        Device previous = device;
        device = null;
        surveys = false;
        banks = false;
        channels = false;
        if (previous != null) {
            previous.close();
        }
        if (failure != null) {
            LOG.log(System.Logger.Level.WARNING, "Iris using CPU for grid calculations (" + failure + ")");
        } else if ((grids > 0 || shoreSamples > 0 || surveyedPairs > 0 || channelSamples > 0) && Boolean.getBoolean("iris.generation.counters")) {
            LOG.log(System.Logger.Level.INFO, "Iris OpenCL drainage grids processed " + grids + ", shoreline samples " + shoreSamples
                    + ", river segment pairs " + surveyedPairs + ", channel samples " + channelSamples);
        }
    }

    public static final class Lease implements AutoCloseable {
        private boolean closed;

        private Lease() {
        }

        @Override
        public void close() {
            GridCompute last;
            synchronized (GridCompute.class) {
                if (closed) {
                    return;
                }
                closed = true;
                if (--users != 0 || current == null) {
                    return;
                }
                last = current;
                current = null;
            }
            last.queue.lock();
            try {
                last.disable(null);
            } finally {
                last.queue.unlock();
            }
        }
    }

    interface Device extends AutoCloseable {
        String name();

        default boolean banks(float[] data, int samples, int runs, int shore, int[] result) {
            return false;
        }

        default boolean channels(int[] data, int x, int z, int width, int offset, int[] result) {
            return false;
        }

        default boolean supportsTunnels() {
            return false;
        }

        default boolean exactTunnels() {
            return false;
        }

        default boolean tunnels(TunnelProgram program, int x, int y, int z, TunnelProgram.Masks result) {
            throw new UnsupportedOperationException();
        }

        void route(DemGrid grid, float[] filled, long seed, int[] out) throws Exception;

        boolean survey(ShoreNoise.Parameters parameters, int x, int z, int width, int step, float[] out);

        @Override
        void close();
    }
}
