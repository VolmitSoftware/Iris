package art.arcane.iris.generation.hydrology.grid;

import art.arcane.iris.generation.cave.field.TunnelProgram;
import art.arcane.iris.generation.context.IrisContext;
import art.arcane.iris.generation.runtime.IrisComplex;
import art.arcane.iris.generation.terrain.AppleMetal;

import java.util.SplittableRandom;
import java.util.concurrent.locks.ReentrantLock;

/** Shared device queues for open worlds. Planners can use Java while the driver starts. */
public final class GridCompute {
    static final int RECHECK = -2;
    // Four words hold up to twelve 10-bit candidates for an overlapping column.
    public static final int CHANNEL_WORDS = 4;
    // Smaller searches rarely recover the cost of packing and submitting a command.
    private static final int MIN_RIVER_PAIRS = 160_000;
    static final int SURVEY_WORDS = 262144;
    static final int CAPACITY = 192 * 192;
    // The extra dispatch cost on Apple GPUs outweighs drainage on the smaller grids.
    private static final int MIN_DRAINAGE_CELLS = System.getProperty("os.name", "").startsWith("Mac") ? 16384 : 8192;
    private static final System.Logger LOG = System.getLogger(GridCompute.class.getName());
    private static volatile GridCompute current;
    private static int users;
    private final ReentrantLock queue = new ReentrantLock();
    // The tunnel thread owns its own command queue. Only shutdown needs to wait for both.
    private final Object tunnelQueue = new Object();
    private final Latency drainageLatency = new Latency();
    private final Latency shoreLatency = new Latency();
    private final Latency bankLatency = new Latency();
    private final Latency channelLatency = new Latency();
    private volatile Device device;
    private final ReentrantLock metalQueue = new ReentrantLock();
    private volatile TerrainDevice metal;
    private volatile BankTiles bankTiles;
    private volatile TerrainDevice biomeDevice;
    private final java.util.concurrent.atomic.LongAdder biomeCells = new java.util.concurrent.atomic.LongAdder();
    private final java.util.concurrent.atomic.AtomicLong biomeChunks = new java.util.concurrent.atomic.AtomicLong();
    private static final boolean COUNTERS = Boolean.getBoolean("iris.generation.counters");
    private long projectedPairs;
    private long projectedChannels;
    private long riverDispatches;
    private String riverApi;
    private volatile boolean riverFailure;
    private final Latency riverLatency = new Latency();
    private long lastRiverCompletion;
    private long grids;
    private long surfaceChunks;
    private volatile boolean surfaces;
    private final Latency surfaceLatency = new Latency();
    private final Latency volumeLatency = new Latency();
    private volatile boolean volumeFailed;
    private long shoreSamples;
    private long surveyedPairs;
    private long channelSamples;
    private volatile boolean channels;
    private volatile boolean banks;
    private volatile boolean surveys;
    private volatile TunnelTiles tiles;
    private volatile TunnelTiles metalTiles;

    private TunnelTiles activeTiles() {
        TunnelTiles preferred = metalTiles;
        return preferred != null ? preferred : tiles;
    }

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

    public static boolean enabled() {
        return !off("iris.gpu") && !off("volmlib.gpu") && !off("volmlib.native");
    }

    public static synchronized Lease acquire() {
        if (users++ == 0 && enabled()) {
            current = new GridCompute();
            Thread.ofPlatform().daemon().name("Iris GPU").start(current::start);
        }
        return new Lease();
    }

    private static boolean off(String key) {
        return "off".equalsIgnoreCase(System.getProperty(key, "auto").trim());
    }

    private void startMetal() {
        TerrainDevice candidate = null;
        try {
            candidate = AppleMetal.openTerrain();
            if (candidate == null) return;
            if (!verifySurfaces(candidate)) {
                LOG.log(System.Logger.Level.WARNING, "Metal surface self-check failed");
                return;
            }
            metalQueue.lock();
            try {
                if (current == this) {
                    metal = candidate;
                    if (BiomeCorners.verify(candidate)) biomeDevice = candidate;
                    if (candidate.supportsRivers()) {
                        bankTiles = new BankTiles((runs, data) -> projectRiversOn(false, 256, runs, data, 256 * runs));
                    }
                    if (candidate.supportsTunnels()) {
                        metalTiles = new TunnelTiles(this, candidate.tunnelStreams());
                    }
                    candidate = null;
                }
            } finally {
                metalQueue.unlock();
            }
        } catch (Exception | LinkageError failure) {
            LOG.log(System.Logger.Level.WARNING, "Iris could not use Metal (" + failure + ")");
        } finally {
            if (candidate != null) candidate.close();
        }
    }

    private void start() {
        if (this == current) startMetal();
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
            boolean surfaceCheck = verifySurfaces(candidate);
            boolean precise = verifySurvey(candidate);
            boolean bankSurvey = verifyBanks(candidate);
            boolean channelSurvey = verifyChannels(candidate);
            // Driver discovery and compilation can outlive a short preview. Publish only a
            // verified queue, and never make the closing world wait for initialization.
            queue.lock();
            try {
                if (this == current) {
                    if (biomeDevice == null && BiomeCorners.verify(candidate)) biomeDevice = candidate;
                    surfaces = surfaceCheck;
                    surveys = precise;
                    banks = bankSurvey;
                    channels = channelSurvey;
                    if (metalTiles == null && candidate.supportsTunnels()) {
                        tiles = new TunnelTiles(this, candidate.tunnelStreams());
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

    static boolean verifySurfaces(TerrainDevice device) {
        short[][] sections = {new short[4096], new short[4096], null};
        sections[0][15 * 256] = 2;
        sections[1][0] = 1;
        sections[0][15 * 256 + 1] = 2;
        sections[1][256 + 2] = 3;
        sections[1][15 * 256 + 3] = 2;
        sections[0][4] = 4;
        int[] result = new int[768];
        device.surfaces(new short[]{0, 1, 5, 3, 4}, sections, 48, result);
        for (int i = 0; i < result.length; i++) {
            int expected = switch (i) {
                case 1, 259 -> 32768;
                case 258 -> 65536;
                case 4 -> 65536;
                default -> 0;
            };
            if (result[i] != expected) return false;
        }
        return true;
    }

    /** No waiting behind a region batch. CPU finishing remains available to every worker. */
    public static int[] surfaces(short[] codes, short[][] sections, int height) {
        GridCompute compute = current;
        if (compute == null || (compute.metal == null && !compute.surfaces) || !compute.surfaceLatency.ready()
                || height < 128 || height > 2048 || sections.length != (height + 15) / 16
                || codes.length < 1 || codes.length > 65536
                || codes.length + sections.length * 4096 > SURVEY_WORDS * 2) return null;
        for (short[] section : sections) {
            if (section != null && section.length != 4096) return null;
        }
        TerrainDevice metal = compute.metal;
        ReentrantLock lock = metal == null ? compute.queue : compute.metalQueue;
        if (!lock.tryLock()) return null;
        try {
            TerrainDevice target = metal == null ? compute.device : metal;
            if (target == null || (metal == null ? !compute.surfaces : compute.metal != metal)) return null;
            long start = System.nanoTime();
            int[] result = new int[sections.length * 256];
            target.surfaces(codes, sections, height, result);
            compute.surfaceLatency.record(start, System.nanoTime(), 256L * height);
            if (++compute.surfaceChunks == 1) {
                LOG.log(System.Logger.Level.INFO, "Iris using " + target.api() + " for block surface checks on " + target.name());
            }
            return result;
        } catch (RuntimeException | LinkageError e) {
            if (metal == null) compute.disable(e);
            else compute.closeMetal(e);
            return null;
        } finally {
            lock.unlock();
        }
    }

    private void closeMetal(Throwable failure) {
        TunnelTiles worker = metalTiles;
        metalTiles = null;
        if (worker != null) worker.close();
        BankTiles banks = bankTiles;
        bankTiles = null;
        if (banks != null) banks.close();
        TerrainDevice previous = metal;
        metal = null;
        if (biomeDevice == previous) biomeDevice = null;
        if (previous != null) previous.close();
        synchronized (riverLatency) {
            if (COUNTERS && previous != null && riverDispatches > 0) reportRivers(previous);
        }
        if (failure != null) LOG.log(System.Logger.Level.WARNING, "Iris stopped Metal calculations (" + failure + ")");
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

    @FunctionalInterface
    public interface RiverProjector {
        boolean rivers(boolean halo, int width, int offset, float[] data, int[] result);
    }

    public static boolean verifyRivers(RiverProjector projector) {
        // The first run contains a wet segment, a dry bank and a more distant bank.
        float[] banks = {1, 0, 14, 0, 0, 3,
                0, 0, 2, 0, 2, 0, 1, 0, 16,
                8, 0, 2, 0, 2, 0, 1, 0, 16,
                100, 0, 2, 0, 2, 0, 1, 0, 16};
        int[] masks = new int[2];
        if (!projector.rivers(false, 2, 1, banks, masks)) return false;
        float[] channels = {2, 4, 0, 1,
                0, 0, 3, 0, 1.5f, 0, 0, 0, 0,
                0, 0, 0, 3, 1.5f, 0, 0, 0, 1};
        int[] choices = new int[64];
        if (!projector.rivers(true, 1, 4, channels, choices)) return false;
        return masks[0] == 3 && masks[1] == 2 && choices[0] == (1 | 2 << 10)
                && choices[12] == 1 && choices[48] == 2 && choices[60] == 0;
    }

    private TerrainDevice riverDevice() {
        TerrainDevice preferred = metal;
        return preferred != null ? preferred : device;
    }

    private volatile boolean densityFailure;
    private final java.util.concurrent.atomic.LongAdder densitySamples = new java.util.concurrent.atomic.LongAdder();

    static boolean canSampleDensity() {
        GridCompute compute = current;
        if (compute == null || compute.densityFailure) return false;
        Device target = compute.device;
        return target != null && target.supportsDensity();
    }

    static boolean sampleDensity(long[] graph, double[] x, double[] y, double[] z, int count, double[] out) {
        GridCompute compute = current;
        if (compute == null || compute.densityFailure || count > out.length || count > x.length || count > y.length
                || count > z.length || count < 1 || graph.length + 3L * count > SURVEY_WORDS / 2) return false;
        Device target = compute.device;
        if (target == null || !target.supportsDensity()) return false;
        try {
            if (!target.density(graph, x, y, z, count, out)) return false;
            if (COUNTERS) compute.densitySamples.add(count);
            return true;
        } catch (RuntimeException | LinkageError failure) {
            compute.densityFailure = true;
            LOG.log(System.Logger.Level.WARNING, "Iris stopped OpenCL cave noise (" + failure + ")");
            return false;
        }
    }

    public static boolean biomeCorners(long seed, int[] cells, int count, byte[] choices) {
        GridCompute compute = current;
        TerrainDevice target = compute == null ? null : compute.biomeDevice;
        if (target == null || count < 1 || count > SURVEY_WORDS / 16 || cells.length < count * 3
                || choices.length < count * 64) return false;
        try {
            if (!target.biomeCorners(seed, cells, count, choices)) return false;
            if (COUNTERS) {
                compute.biomeCells.add(count);
                long chunks = compute.biomeChunks.incrementAndGet();
                if (chunks == 1 || (chunks & 8191) == 0) {
                    LOG.log(System.Logger.Level.INFO, "Iris " + target.api() + " biome chunks " + chunks
                            + ", mixed cells " + compute.biomeCells.sum());
                }
            }
            return true;
        } catch (RuntimeException | LinkageError failure) {
            compute.biomeDevice = null;
            LOG.log(System.Logger.Level.WARNING, "Iris stopped GPU biome selection (" + failure + ")");
            return false;
        }
    }

    public static BankTiles bankTiles() {
        GridCompute compute = current;
        return compute == null || compute.riverFailure || !compute.riverLatency.ready() ? null : compute.bankTiles;
    }

    public static boolean canProjectChannels(long pairs) {
        return pairs >= 16_384 && (bankTiles() != null || canProjectRivers(pairs));
    }

    public static boolean canProjectRivers(long pairs) {
        GridCompute compute = current;
        if (pairs < MIN_RIVER_PAIRS || compute == null || compute.riverFailure || !compute.riverLatency.ready()) return false;
        TerrainDevice device = compute.riverDevice();
        return device != null && device.supportsRivers();
    }

    /** The two layouts share nine words per segment. All device indices are checked before dispatch. */
    public static int[] projectRivers(boolean halo, int width, int offset, float[] data, int count) {
        GridCompute compute = current;
        return compute == null ? null : compute.projectRiversOn(halo, width, offset, data, count);
    }

    private int[] projectRiversOn(boolean halo, int width, int offset, float[] data, int count) {
        if (current != this || riverFailure || !riverLatency.ready()) return null;
        try {
            TerrainDevice target = riverDevice();
            if (target == null || !target.supportsRivers()) return null;
            long pairs = riverPairs(halo, width, offset, data, count);
            if (pairs == 0) return null;
            long began = System.nanoTime();
            int[] result = new int[halo ? count * CHANNEL_WORDS : count];
            if (!target.rivers(halo, width, offset, data, result)) return null;
            synchronized (riverLatency) {
                // A single pause can delay all slots. Count it only once.
                if (lastRiverCompletion == 0 || began - lastRiverCompletion >= 0) {
                    lastRiverCompletion = System.nanoTime();
                    riverLatency.record(began, lastRiverCompletion, Math.max(2_000_000, 8 * pairs));
                }
                if (COUNTERS) {
                    riverApi = target.api();
                    if (halo) projectedChannels += count;
                    else projectedPairs += pairs;
                    if (++riverDispatches % 2048 == 0) reportRivers(target);
                }
            }
            return result;
        } catch (RuntimeException | LinkageError failure) {
            riverFailure = true;
            LOG.log(System.Logger.Level.WARNING, "Iris stopped GPU river projections (" + failure + ")");
            return null;
        }
    }

    private void reportRivers(TerrainDevice device) {
        LOG.log(System.Logger.Level.INFO, "Iris " + device.api() + " river segment pairs " + projectedPairs + ", channel samples " + projectedChannels);
    }

    /**
     * Returns zero for an unsupported survey. Halo headers contain cell starts followed by segment
     * indices. Bank headers contain sample positions followed by pairs of segment bounds.
     * The local coordinate limits bound the projection error in rivers.metal.
     */
    static long riverPairs(boolean halo, int width, int offset, float[] data, int count) {
        if (width <= 0 || offset <= 0 || !fitsSurvey(data.length, count)) return 0;
        int start;
        long pairs;
        if (halo) {
            int cells = count / 16;
            if (count > SURVEY_WORDS / CHANNEL_WORDS || width > 128 || cells / width > 128
                    || count % 16 != 0 || cells % width != 0 || offset < cells + 1 || offset >= data.length
                    || data[0] != cells + 1 || data[cells] != offset) return 0;
            for (int i = 1; i <= cells; i++) {
                if (data[i] != (int) data[i] || data[i] < data[i - 1]) return 0;
            }
            int size = (data.length - offset) / 9;
            if (size > 1023) return 0;
            for (int i = cells + 1; i < offset; i++) {
                if (data[i] < 0 || data[i] >= size || data[i] != (int) data[i]) return 0;
            }
            start = offset;
            pairs = (offset - cells - 1L) * 16;
        } else {
            if ((long) width * offset != count || 2L * (width + offset) >= data.length) return 0;
            start = 2 * (width + offset);
            int size = (data.length - start) / 9;
            for (int i = 0; i < 2 * width; i++) {
                if (!(Math.abs(data[i]) <= 1024)) return 0;
            }
            for (int i = 2 * width; i < start; i += 2) {
                float first = data[i], end = data[i + 1];
                if (first != (int) first || end != (int) end || first < 0 || end > size
                        || end <= first || end - first > 16) return 0;
            }
            pairs = (long) size * width;
        }
        if ((data.length - start) % 9 != 0) return 0;
        for (int i = start; i < data.length; i += 9) {
            if (!(Math.abs(data[i]) <= 1024 && Math.abs(data[i + 1]) <= 1024
                    && data[i + 8] >= 0 && data[i + 8] <= 4096)) return 0;
            for (int j = 2; j < 8; j++) {
                if (!(Math.abs(data[i + j]) <= 512)) return 0;
            }
        }
        return pairs;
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
        return compute != null && compute.activeTiles() != null;
    }

    public static void prepareRegion(int chunkX, int chunkZ) {
        if (hasTunnels()) {
            prepareRegion(activeRuntime(), chunkX, chunkZ);
        }
    }

    public static void prepareRegion(IrisComplex runtime, int chunkX, int chunkZ) {
        GridCompute compute = current;
        TunnelTiles tiles = compute == null ? null : compute.activeTiles();
        if (tiles != null && runtime != null) {
            tiles.prepareRegion(runtime, chunkX, chunkZ);
        }
    }

    public static void forgetRegions(IrisComplex runtime) {
        GridCompute compute = current;
        TunnelTiles tiles = compute == null ? null : compute.activeTiles();
        if (tiles != null && runtime != null) {
            tiles.forgetRegions(runtime);
        }
    }

    private static IrisComplex activeRuntime() {
        IrisContext context = IrisContext.get();
        return context == null ? null : context.getComplex();
    }

    public static TunnelProgram.Masks tunnels(TunnelProgram program, int x, int y, int z) {
        GridCompute compute = current;
        TunnelTiles tiles = compute == null ? null : compute.activeTiles();
        return tiles == null ? null : tiles.lookup(tiles.hasRegions() ? activeRuntime() : null, program, x, y, z);
    }

    boolean usesMetalTunnels() {
        return metalTiles != null;
    }

    TunnelProgram.Masks computeTunnels(TunnelProgram program, int x, int y, int z, boolean region) {
        TerrainDevice target = metal;
        if (target != null && metalTiles != null && current == this) {
            try {
                // The asynchronous carver owns its own Metal command queue and buffers.
                return target.compactTunnels(program, x, y, z, region);
            } catch (RuntimeException | LinkageError error) {
                TunnelTiles worker = metalTiles;
                metalTiles = null;
                if (worker != null) worker.close();
                LOG.log(System.Logger.Level.WARNING, "Iris using CPU tunnels (" + error + ")");
                return null;
            }
        }
        Device gpu = device;
        if (gpu == null) {
            return null;
        }
        try {
            synchronized (tunnelQueue) {
                return current == this && device == gpu
                        ? gpu.compactTunnels(program, x, y, z, region) : null;
            }
        } catch (RuntimeException | LinkageError e) {
            // Outside the tunnel monitor, because shutdown takes the grid lock first.
            queue.lock();
            try {
                if (device == gpu) disable(e);
            } finally {
                queue.unlock();
            }
            return null;
        }
    }

    public static boolean canProject() {
        GridCompute compute = current;
        return compute != null && !compute.volumeFailed && compute.volumeLatency.ready()
                && (compute.metal != null ? !compute.metalQueue.isLocked() : !compute.queue.isLocked() && terrainAvailable());
    }

    public static int[] project(double[] data, int length, int columns, int words) {
        GridCompute compute = current;
        if (compute == null || compute.volumeFailed || columns < 1 || columns > 256
                || words < 1 || words > 13 || length < columns * 10 || length > data.length
                || length > SURVEY_WORDS / 2) return null;
        TerrainDevice metal = compute.metal;
        ReentrantLock lock = metal == null ? compute.queue : compute.metalQueue;
        if (!lock.tryLock()) return null;
        try {
            TerrainDevice target = metal == null ? compute.device : metal;
            if (target == null || (metal == null ? !compute.device.supportsTerrain() : compute.metal != metal)) return null;
            long start = System.nanoTime();
            int[] result = new int[2 * columns * words];
            if (!target.project(data, length, words, result)) return null;
            compute.volumeLatency.record(start, System.nanoTime(), (long) columns * words * 512);
            return result;
        } catch (RuntimeException | LinkageError e) {
            compute.volumeFailed = true;
            if (metal == null) compute.disable(e);
            else compute.closeMetal(e);
            return null;
        } finally {
            lock.unlock();
        }
    }

    public static String projectionApi() {
        GridCompute compute = current;
        return compute != null && compute.metal != null ? "Metal" : "OpenCL";
    }

    public static boolean terrainAvailable() {
        GridCompute compute = current;
        Device device = compute == null ? null : compute.device;
        return device != null && device.supportsTerrain();
    }

    public static boolean terrain(String key, double[] params, int x, int z, int side, long[] result) {
        GridCompute compute = current;
        if (compute == null || compute.device == null) return false;
        compute.queue.lock();
        try {
            return compute == current && compute.device != null
                    && compute.device.terrain(key, params, x, z, side, result);
        } finally {
            compute.queue.unlock();
        }
    }

    private void disable(Throwable failure) {
        if (tiles != null) {
            tiles.close();
            tiles = null;
        }
        Device previous = device;
        device = null;
        if (biomeDevice == previous) biomeDevice = null;
        surfaces = false;
        surveys = false;
        banks = false;
        channels = false;
        if (previous != null) {
            synchronized (tunnelQueue) {
                previous.close();
            }
            if (COUNTERS && densitySamples.sum() > 0) {
                LOG.log(System.Logger.Level.INFO, "Iris OpenCL cave noise samples " + densitySamples.sum());
            }
            synchronized (riverLatency) {
                if (COUNTERS && riverDispatches > 0 && previous.api().equals(riverApi)) reportRivers(previous);
            }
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
            last.metalQueue.lock();
            try {
                last.closeMetal(null);
            } finally {
                last.metalQueue.unlock();
            }
            last.queue.lock();
            try {
                last.disable(null);
                if (last.surfaceChunks != 0 && Boolean.getBoolean("iris.generation.counters")) {
                    LOG.log(System.Logger.Level.INFO, "Iris GPU surface chunks " + last.surfaceChunks);
                }
            } finally {
                last.queue.unlock();
            }
        }
    }

    public interface TerrainDevice extends AutoCloseable, RiverProjector {
        String name();
        String api();
        void surfaces(short[] codes, short[][] sections, int height, int[] out);
        boolean project(double[] data, int length, int words, int[] result);
        default boolean biomeCorners(long seed, int[] cells, int count, byte[] choices) {
            return false;
        }
        default boolean supportsRivers() {
            return false;
        }

        default boolean rivers(boolean halo, int width, int offset, float[] data, int[] result) {
            throw new UnsupportedOperationException();
        }

        default int tunnelStreams() { return 1; }

        default boolean supportsTunnels() {
            return false;
        }

        default boolean exactTunnels() {
            return false;
        }

        /** Return cache-owned masks. The worker can release its queue as soon as the call returns. */
        default TunnelProgram.Masks compactTunnels(TunnelProgram program, int x, int y, int z, boolean region) {
            throw new UnsupportedOperationException();
        }

        default boolean tunnels(TunnelProgram program, int x, int y, int z, TunnelProgram.Masks result) {
            throw new UnsupportedOperationException();
        }

        @Override void close();
    }

    interface Device extends TerrainDevice {
        default String api() { return "OpenCL"; }

        default boolean supportsDensity() { return false; }

        default boolean density(long[] graph, double[] x, double[] y, double[] z, int count, double[] out) {
            return false;
        }

        default void surfaces(short[] codes, short[][] sections, int height, int[] out) {}

        default boolean project(double[] data, int length, int words, int[] result) {
            return false;
        }


        default boolean banks(float[] data, int samples, int runs, int shore, int[] result) {
            return false;
        }

        default boolean channels(int[] data, int x, int z, int width, int offset, int[] result) {
            return false;
        }

        default boolean supportsTerrain() {
            return false;
        }

        default boolean terrain(String key, double[] params, int x, int z, int side, long[] result) {
            return false;
        }

        void route(DemGrid grid, float[] filled, long seed, int[] out) throws Exception;

        boolean survey(ShoreNoise.Parameters parameters, int x, int z, int width, int step, float[] out);

        @Override
        void close();
    }
}
