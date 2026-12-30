package art.arcane.iris.generation.terrain;

import art.arcane.iris.generation.hydrology.grid.GridCompute;
import art.arcane.iris.generation.noise.IrisExpression;
import art.arcane.iris.generation.noise.IrisGeneratorStyle;
import art.arcane.iris.generation.noise.NoiseRuntime;
import art.arcane.iris.generation.noise.NoiseStyle;
import art.arcane.volmlib.util.math.RNG;
import art.arcane.volmlib.util.noise.CNG;
import art.arcane.volmlib.util.noise.OffsetNoiseGenerator;
import art.arcane.volmlib.util.noise.SimplexNoise;
import com.google.gson.Gson;
import com.google.gson.reflect.TypeToken;

import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.LongAdder;

/** Specialization of a verified pair of terrain expressions. All seed and tile state belongs to one runtime. */
final class EndTerrain implements AutoCloseable {
    private static final System.Logger LOG = System.getLogger(EndTerrain.class.getName());
    private static final int SIDE = 32;
    private static final int WORDS = 13;
    // At most 4 MiB per active shape, allocated on demand only.
    private static final int LIMIT = (4 << 20) / (SIDE * SIDE * WORDS * Long.BYTES);
    private final ConcurrentHashMap<Long, long[]> cache = new ConcurrentHashMap<>();
    private final ConcurrentLinkedQueue<Long> order = new ConcurrentLinkedQueue<>();
    private final CNG[] noises = new CNG[2];
    private final double[] params = new double[32];
    private final String key;
    private final CompiledFields program;
    private final AppleMetal metal;
    private final GridCompute.Lease openCL;
    private final AtomicBoolean announced = new AtomicBoolean();
    private final LongAdder accepted = new LongAdder();
    private volatile boolean disabled;
    private volatile boolean closed;

    static EndTerrain bind(IrisTerrain3D t, Terrain3DRuntime.Options options,
                           Terrain3DRuntime.NoiseSource density, Terrain3DRuntime.NoiseSource cracks) {
        if (density == null || cracks == null || options.runtime() == null || options.height() != 576
                || options.fluidHeight() != 0 || t.getHorizontalScale() != 64 || t.getVerticalScale() != 64
                || t.getCrackScale() != 64 || t.getAmplitude() != 128 || t.getCrackDepth() != 128
                || t.getCrackWidth() != 32 || t.getFluidClearance() != 0 || t.getFluidFade() != 1) return null;
        String name = t.getDensityStyle().getExpression();
        if (name == null || !name.endsWith("/land")) return null;
        String key = name.substring(0, name.length() - 5);
        CompiledFields program = CompiledFields.lookup(key);
        if (program == null || !new IrisGeneratorStyle().setExpression(name).equals(t.getDensityStyle())
                || !new IrisGeneratorStyle().setExpression(key + "/rift").equals(t.getCrackStyle())) return null;
        try {
            if (!matches(key, options.runtime())) return null;
            return new EndTerrain(key, program, options.runtime(), density, cracks);
        } catch (IOException | RuntimeException | LinkageError failure) {
            LOG.log(System.Logger.Level.WARNING, "Iris using pack expressions for " + key + " (" + failure + ")");
            return null;
        }
    }

    // Compare the resolved configuration objects, including nested variables, functions and their styles.
    // Names, timestamps and the pack version alone do not establish that a compiled graph still applies.
    static boolean matches(String key, NoiseRuntime runtime) throws IOException {
        if (CompiledFields.lookup(key) == null) return false;
        try (var stream = EndTerrain.class.getResourceAsStream("/iris/terrain/" + key.substring(4) + ".json")) {
            if (stream == null) return false;
            var type = new TypeToken<Map<String, IrisExpression>>() {};
            Map<String, IrisExpression> graph = new Gson().fromJson(new InputStreamReader(stream, StandardCharsets.UTF_8), type.getType());
            return graph.containsKey(key + "/land") && graph.containsKey(key + "/rift")
                    && runtime.matchesExpressions(graph);
        }
    }

    private EndTerrain(String key, CompiledFields program, NoiseRuntime runtime,
                       Terrain3DRuntime.NoiseSource density, Terrain3DRuntime.NoiseSource cracks) {
        this.key = key;
        this.program = program;
        for (int i = 0; i < noises.length; i++) {
            CNG n = new IrisGeneratorStyle().setStyle(NoiseStyle.SIMPLEX).setZoom(0.015625)
                    .setSeed(11L + i).createNoCache(new RNG(0), runtime);
            noises[i] = n;
            if (!(n.getGen() instanceof OffsetNoiseGenerator shift)
                    || !(shift.getBase() instanceof SimplexNoise simplex) || simplex.getOctaves() != 1) {
                throw new IllegalStateException("Unexpected simplex generator");
            }
            var noise = simplex.getFastNoise();
            int k = 16 + i * 8;
            params[k] = params[k + 1] = params[k + 2] = 1;
            params[k + 3] = n.getEffectiveScale();
            params[k + 4] = shift.getOffsetX();
            params[k + 5] = shift.getOffsetZ();
            params[k + 6] = noise.getFrequency();
            params[k + 7] = Double.longBitsToDouble(noise.getSeed());
        }
        // Test both wrappers against the actual runtime before using the compiled path.
        for (int i = 0; i < 16; i++) {
            int x = i * 248 - 1600, z = 432 - i * 164, y = 80 + 8 * i;
            double d = sample(x, y, z);
            if (!(Math.abs(density.sample(x, y, z) - density(y, d)) < 1e-9
                    && Math.abs(cracks.sample(x, y * 0.25, z) - cracks(y, d)) < 1e-9)) {
                throw new IllegalStateException("Terrain expression self-check failed");
            }
        }
        disabled = !GridCompute.enabled() || Runtime.version().feature() < 25;
        metal = !disabled && AppleMetal.supported() ? AppleMetal.acquire(key, params, noises) : null;
        openCL = !disabled && !AppleMetal.supported() ? GridCompute.acquire() : null;
        disabled = metal == null && openCL == null;
    }

    double sample(int x, int y, int z) {
        return program.evaluate(noises, x, y, z);
    }

    static double density(int y, double distance) {
        return (y < 104 ? 0 : 0.5 + Math.clamp((distance + y - 256) / 128, -1, 1) / 2) * 2 - 1;
    }

    static double cracks(int y, double distance) {
        return (y > 152 ? 1 : 1 - 0.5 * Math.sqrt(Math.clamp((128 - distance - y) / 128, 0, 1))) * 2 - 1;
    }

    Terrain3DColumn column(int x, int z) {
        if (disabled || closed || (metal == null && !GridCompute.terrainAvailable())) return null;
        int u = x & -SIDE, v = z & -SIDE;
        long id = ((long) u << 32) | (v & 0xffffffffL);
        long[] words = cache.get(id);
        if (words == null) {
            try {
                words = cache.computeIfAbsent(id, k -> {
                    long[] data = new long[SIDE * SIDE * WORDS];
                    if (metal != null) metal.tile(u, v, SIDE, data);
                    else if (!GridCompute.terrain(key, params, u, v, SIDE, data)) return null;
                    order.add(k);
                    return data;
                });
                while (cache.size() > LIMIT) {
                    Long eldest = order.poll();
                    if (eldest == null) break;
                    cache.remove(eldest);
                }
            } catch (RuntimeException | LinkageError failure) {
                disable(failure.toString());
                return null;
            }
        }
        if (words == null || disabled || closed) return null;
        return unpack(words, ((z - v) * SIDE + (x - u)) * WORDS);
    }

    // Bits 0..31 are solid cells. Bit 63 marks an uncertain word and defers the entire column.
    static Terrain3DColumn unpack(long[] words, int offset) {
        int[] edges = new int[16];
        int n = 1, prior = 1;
        for (int i = 0; i < WORDS; i++) {
            long packed = words[offset + i];
            if (packed < 0) return null;
            int bits = (int) packed;
            if (i == 0 && (bits & 1) == 0 || i == WORDS - 1 && (bits & ~1) != 0) return null;
            int transitions = bits ^ ((bits << 1) | prior);
            for (; transitions != 0; transitions &= transitions - 1) {
                int y = Integer.numberOfTrailingZeros(transitions);
                if (n == edges.length) edges = Arrays.copyOf(edges, 2 * n);
                edges[n++] = (i << 5) + y - 1 + ((bits >>> y) & 1);
            }
            prior = bits >>> 31;
        }
        return (n & 1) == 0 ? new Terrain3DColumn(256, 1, true, Arrays.copyOf(edges, n)) : null;
    }

    boolean verified() {
        return announced.get();
    }

    void accepted() {
        accepted.increment();
        if (!announced.get() && announced.compareAndSet(false, true)) {
            LOG.log(System.Logger.Level.INFO, "Iris using " + (metal != null ? "Metal" : "OpenCL")
                    + " terrain masks for " + key);
        }
    }

    void disable(String reason) {
        disabled = true;
        LOG.log(System.Logger.Level.WARNING, "Iris using CPU terrain for " + key + " (" + reason + ")");
    }

    @Override
    public synchronized void close() {
        if (closed) return;
        closed = true;
        if (metal != null) metal.release();
        if (openCL != null) openCL.close();
        cache.clear();
        order.clear();
        if (Boolean.getBoolean("iris.generation.counters")) {
            LOG.log(System.Logger.Level.INFO, "Iris " + key + " GPU terrain columns accepted " + accepted.sum());
        }
    }
}
