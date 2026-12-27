package art.arcane.iris.generation.terrain;

import art.arcane.iris.generation.runtime.ThreadSlots;
import art.arcane.iris.generation.cache.ConcurrentClockCache;
import art.arcane.iris.generation.cache.HeapBytes;
import art.arcane.iris.generation.memory.CacheMeter;
import art.arcane.iris.generation.memory.ChunksInFlight;
import art.arcane.iris.generation.memory.ClockCacheParticipant;
import art.arcane.iris.generation.memory.MemoryBudget;
import art.arcane.iris.generation.runtime.PackRuntime;
import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.iris.generation.noise.IrisGeneratorStyle;
import art.arcane.volmlib.util.noise.CNG;
import art.arcane.volmlib.util.math.RNG;
import it.unimi.dsi.fastutil.longs.LongIterator;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;

import java.util.Arrays;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicReferenceArray;
import java.util.function.ToLongFunction;

public final class Terrain3DRuntime {
    private static final int STEP = 4;
    private static final long DENSITY_SALT = 0x536E4A11C924B3D7L;
    private static final long CRACK_SALT = 0x7839A16DC4052EFBL;
    private static final NodeSample EMPTY_SAMPLE = new NodeSample(0D, 0D, 0D);
    private static final CompiledProfile DISABLED = new CompiledProfile(null, 0, 0, 0, 0,
            0, 0, 0, 0, 0, 0, 0, null, null);

    private final Sources sources;
    private final Options options;
    private final NoiseFactory noiseFactory;
    private final BlockCache<Terrain3DFragmentFilter.DensityColumn> columns;
    private final BlockCache<Anchor> anchors;
    private final Terrain3DFragmentFilter fragments;
    private final Object profileLock = new Object();
    private volatile Map<IrisTerrain3D, CompiledProfile> profiles = new IdentityHashMap<>();
    private final ThreadSlots<ColumnMemo> localColumn = new ThreadSlots<>(ColumnMemo::new);
    private volatile Object cacheGeneration = new Object();

    public Terrain3DRuntime(Sources sources, Options options) {
        this(sources, options, (style, seed) -> {
            CNG noise = style.createNoCache(new RNG(seed), options.runtime());
            return noise::noiseFastSigned3D;
        });
    }

    Terrain3DRuntime(Sources sources, Options options, NoiseFactory noiseFactory) {
        this(sources, options, noiseFactory, MemoryBudget.get());
    }

    Terrain3DRuntime(Sources sources, Options options, NoiseFactory noiseFactory, MemoryBudget budget) {
        this.sources = Objects.requireNonNull(sources, "Terrain sources");
        this.options = Objects.requireNonNull(options, "Terrain options");
        this.noiseFactory = Objects.requireNonNull(noiseFactory, "Terrain noise factory");
        columns = new BlockCache<>("Terrain 3D columns", 0, Terrain3DFragmentFilter.DensityColumn::retainedBytes,
                new Terrain3DFragmentFilter.DensityColumn(Terrain3DColumn.unshaped(0D, options.height())).retainedBytes(), budget);
        anchors = new BlockCache<>("Terrain 3D anchors", 2, Anchor::retainedBytes, filledAnchorBytes(options.height()), budget);
        fragments = new Terrain3DFragmentFilter(this::rawColumn);
    }

    public boolean active() {
        return options.enabled();
    }

    private static long filledAnchorBytes(int height) {
        long nodes = Math.ceilDiv((long) height, STEP) + 1L;
        return Anchor.SHELL_BYTES + HeapBytes.object(HeapBytes.REFERENCE) + HeapBytes.array(nodes, HeapBytes.REFERENCE)
                + nodes * NodeSample.BYTES;
    }

    public boolean requiresBaseHeight(int x, int z) {
        return !active() || columns.get(x, z) == null;
    }

    /** Builds the anchors that some columns need, which asks for their heights together. */
    public void prepare(int[] xs, int[] zs, int from, int to) {
        if (!active()) {
            return;
        }
        LongOpenHashSet missing = new LongOpenHashSet();
        for (int index = from; index < to; index++) {
            if (columns.get(xs[index], zs[index]) != null) {
                continue;
            }
            int gridX = Math.floorDiv(xs[index], STEP) * STEP;
            int gridZ = Math.floorDiv(zs[index], STEP) * STEP;
            int lastX = xs[index] == gridX ? gridX : gridX + STEP;
            int lastZ = zs[index] == gridZ ? gridZ : gridZ + STEP;
            for (int x = gridX; x <= lastX; x += STEP) {
                for (int z = gridZ; z <= lastZ; z += STEP) {
                    if (anchors.get(x, z) == null) {
                        missing.add(pack(x, z));
                    }
                }
            }
        }
        if (missing.isEmpty()) {
            return;
        }
        int[] anchorXs = new int[missing.size()];
        int[] anchorZs = new int[missing.size()];
        int count = 0;
        for (LongIterator places = missing.iterator(); places.hasNext(); count++) {
            long place = places.nextLong();
            anchorXs[count] = (int) (place >> 32);
            anchorZs[count] = (int) place;
        }
        createAnchors(anchorXs, anchorZs);
    }

    public double height(int x, int z) {
        if (!active()) {
            return baseHeight(x, z);
        }
        ColumnMemo memo = localColumn.get();
        if (memo.generation == cacheGeneration && memo.key == pack(x, z)) {
            return memo.column.shaped() ? memo.column.topY() : memo.column.baseHeight();
        }
        return fragments.height(x, z);
    }

    public Terrain3DColumn column(int x, int z) {
        if (!active()) {
            return Terrain3DColumn.unshaped(baseHeight(x, z), options.height());
        }
        long key = pack(x, z);
        Object generation = cacheGeneration;
        ColumnMemo memo = localColumn.get();
        if (memo.generation == generation && memo.key == key) {
            return memo.column;
        }
        Terrain3DColumn column = fragments.column(x, z);
        memo.key = key;
        memo.column = column;
        memo.generation = generation;
        return column;
    }

    public void clear() {
        columns.clear();
        anchors.clear();
        synchronized (profileLock) {
            profiles = new IdentityHashMap<>();
        }
        cacheGeneration = new Object();
        localColumn.remove();
    }

    int cachedColumnCount() {
        return columns.size();
    }

    MemoryBudget.Participant columnParticipant() {
        return columns.participant;
    }

    MemoryBudget.Participant anchorParticipant() {
        return anchors.participant;
    }

    private Terrain3DFragmentFilter.DensityColumn rawColumn(int x, int z) {
        Terrain3DFragmentFilter.DensityColumn cached = columns.get(x, z);
        if (cached != null) {
            columns.meter.hit();
            return cached;
        }
        long started = System.nanoTime();
        Terrain3DFragmentFilter.DensityColumn created = new Terrain3DFragmentFilter.DensityColumn(createColumn(x, z));
        columns.meter.miss(System.nanoTime() - started);
        return columns.putIfAbsent(x, z, created);
    }

    private Terrain3DColumn createColumn(int x, int z) {
        double baseHeight = baseHeight(x, z);
        int gridX = Math.floorDiv(x, STEP) * STEP;
        int gridZ = Math.floorDiv(z, STEP) * STEP;
        Anchor northWest = anchor(gridX, gridZ);
        Anchor northEast = x == gridX ? northWest : anchor(gridX + STEP, gridZ);
        Anchor southWest = z == gridZ ? northWest : anchor(gridX, gridZ + STEP);
        Anchor southEast = x == gridX ? southWest
                : z == gridZ ? northEast : anchor(gridX + STEP, gridZ + STEP);
        double dx = (x - gridX) / (double) STEP;
        double dz = (z - gridZ) / (double) STEP;
        double amplitude = interpolate(northWest.amplitude(), northEast.amplitude(),
                southWest.amplitude(), southEast.amplitude(), dx, dz);
        double crackDepth = interpolate(northWest.crackDepth(), northEast.crackDepth(),
                southWest.crackDepth(), southEast.crackDepth(), dx, dz);
        if (amplitude + crackDepth <= 0D) {
            return Terrain3DColumn.unshaped(baseHeight, options.height());
        }
        double densityHeight = baseHeight + interpolate(northWest.heightOffset(baseHeight),
                northEast.heightOffset(baseHeight), southWest.heightOffset(baseHeight),
                southEast.heightOffset(baseHeight), dx, dz);
        double crackWidth = interpolate(northWest.profile.crackWidth, northEast.profile.crackWidth,
                southWest.profile.crackWidth, southEast.profile.crackWidth, dx, dz);
        int minimum = Math.max(Math.max(1, (int) Math.floor(options.fluidHeight()) + 1),
                (int) Math.floor(densityHeight - amplitude - crackDepth));
        int maximum = Math.min(options.height() - 1, (int) Math.ceil(densityHeight + amplitude));
        if (minimum > maximum) {
            return Terrain3DColumn.unshaped(baseHeight, options.height());
        }
        int[] boundaries = new int[16];
        int count = 1;
        boundaries[0] = 0;
        boolean previousSolid = true;
        int firstGridY = Math.floorDiv(minimum, STEP) * STEP;
        NodeSample lowerNW = northWest.sample(firstGridY);
        NodeSample lowerNE = northEast.sample(firstGridY);
        NodeSample lowerSW = southWest.sample(firstGridY);
        NodeSample lowerSE = southEast.sample(firstGridY);
        double lowerDisplacement = interpolate(lowerNW.displacement, lowerNE.displacement,
                lowerSW.displacement, lowerSE.displacement, dx, dz);
        double lowerCrack = interpolate(lowerNW.crackDistance, lowerNE.crackDistance,
                lowerSW.crackDistance, lowerSE.crackDistance, dx, dz);
        double lowerDepth = interpolate(lowerNW.crackDepth, lowerNE.crackDepth,
                lowerSW.crackDepth, lowerSE.crackDepth, dx, dz);
        for (int gridY = firstGridY; gridY <= maximum; gridY += STEP) {
            NodeSample upperNW = northWest.sample(gridY + STEP);
            NodeSample upperNE = northEast.sample(gridY + STEP);
            NodeSample upperSW = southWest.sample(gridY + STEP);
            NodeSample upperSE = southEast.sample(gridY + STEP);
            double upperDisplacement = interpolate(upperNW.displacement, upperNE.displacement,
                    upperSW.displacement, upperSE.displacement, dx, dz);
            double upperCrack = interpolate(upperNW.crackDistance, upperNE.crackDistance,
                    upperSW.crackDistance, upperSE.crackDistance, dx, dz);
            double upperDepth = interpolate(upperNW.crackDepth, upperNE.crackDepth,
                    upperSW.crackDepth, upperSE.crackDepth, dx, dz);
            int lastY = Math.min(maximum, gridY + STEP - 1);
            for (int y = Math.max(minimum, gridY); y <= lastY; y++) {
                double dy = (y - gridY) / (double) STEP;
                double displacement = lerp(lowerDisplacement, upperDisplacement, dy);
                double fissure = 0D;
                if (crackDepth > 0D && crackWidth > 0D) {
                    double distance = Math.abs(lerp(lowerCrack, upperCrack, dy));
                    double ridge = Math.max(0D, 1D - distance / crackWidth);
                    fissure = lerp(lowerDepth, upperDepth, dy) * ridge * ridge;
                }
                boolean solid = densityHeight + 0.5D - y + displacement - fissure >= 0D;
                if (solid != previousSolid) {
                    if (count == boundaries.length) {
                        boundaries = Arrays.copyOf(boundaries, count * 2);
                    }
                    boundaries[count++] = solid ? y : y - 1;
                    previousSolid = solid;
                }
            }
            lowerDisplacement = upperDisplacement;
            lowerCrack = upperCrack;
            lowerDepth = upperDepth;
        }
        if (previousSolid) {
            if (count == boundaries.length) {
                boundaries = Arrays.copyOf(boundaries, count + 1);
            }
            boundaries[count++] = maximum;
        }
        return new Terrain3DColumn(baseHeight, minimum, true, Arrays.copyOf(boundaries, count));
    }

    private Anchor anchor(int x, int z) {
        Anchor cached = anchors.get(x, z);
        if (cached != null) {
            anchors.meter.hit();
            return cached;
        }
        return createAnchors(new int[]{x}, new int[]{z})[0];
    }

    private Anchor[] createAnchors(int[] xs, int[] zs) {
        long started = System.nanoTime();
        int count = xs.length;
        Anchor[] created = new Anchor[count];
        double[] heights = new double[count];
        sources.heights().sample(xs, zs, count, heights);
        CompiledProfile[] profiles = new CompiledProfile[count];
        double[] strengths = new double[count];
        int[] sloped = new int[count];
        int slopes = 0;
        for (int index = 0; index < count; index++) {
            IrisBiome biome = sources.biomes().sample(xs[index], zs[index]);
            CompiledProfile profile = profile(biome == null ? null : biome.getTerrain3D());
            profiles[index] = profile;
            if (profile == DISABLED) {
                heights[index] = 0D;
                continue;
            }
            double height = finite(heights[index], xs[index], zs[index]);
            strengths[index] = smooth((height - options.fluidHeight() - profile.fluidClearance) / profile.fluidFade);
            if (strengths[index] > 0D && profile.minimumSlope > 0D) {
                sloped[slopes++] = index;
            }
        }
        double[] east = rises(xs, zs, heights, sloped, slopes, STEP, 0);
        int gentle = 0;
        // Where the ground is steep enough to the east alone, the south changes nothing.
        for (int position = 0; position < slopes; position++) {
            CompiledProfile profile = profiles[sloped[position]];
            if (!((Math.abs(east[position]) - profile.minimumSlope) / profile.slopeFade >= 1D)) {
                east[gentle] = east[position];
                sloped[gentle++] = sloped[position];
            }
        }
        double[] south = rises(xs, zs, heights, sloped, gentle, 0, STEP);
        for (int position = 0; position < gentle; position++) {
            CompiledProfile profile = profiles[sloped[position]];
            double slope = StrictMath.sqrt(east[position] * east[position] + south[position] * south[position]);
            strengths[sloped[position]] *= smooth((slope - profile.minimumSlope) / profile.slopeFade);
        }
        for (int index = 0; index < count; index++) {
            created[index] = anchors.putIfAbsent(xs[index], zs[index],
                    new Anchor(xs[index], zs[index], profiles[index], heights[index], strengths[index]));
        }
        anchors.meter.misses(count, System.nanoTime() - started);
        return created;
    }

    /** How much the ground rises per block from some anchors to the next one over. */
    private double[] rises(int[] xs, int[] zs, double[] heights, int[] sloped, int count, int stepX, int stepZ) {
        int[] besideX = new int[count];
        int[] besideZ = new int[count];
        for (int position = 0; position < count; position++) {
            besideX[position] = xs[sloped[position]] + stepX;
            besideZ[position] = zs[sloped[position]] + stepZ;
        }
        double[] rises = new double[count];
        sources.heights().sample(besideX, besideZ, count, rises);
        for (int position = 0; position < count; position++) {
            rises[position] = (finite(rises[position], besideX[position], besideZ[position]) - heights[sloped[position]]) / STEP;
        }
        return rises;
    }

    private CompiledProfile profile(IrisTerrain3D config) {
        if (config == null || !config.isEnabled()) {
            return DISABLED;
        }
        CompiledProfile cached = profiles.get(config);
        if (cached != null) {
            return cached;
        }
        CompiledProfile compiled = compile(config);
        synchronized (profileLock) {
            CompiledProfile existing = profiles.get(config);
            if (existing != null) {
                return existing;
            }
            Map<IrisTerrain3D, CompiledProfile> updated = new IdentityHashMap<>(profiles);
            updated.put(config, compiled);
            profiles = updated;
            return compiled;
        }
    }

    private CompiledProfile compile(IrisTerrain3D config) {
        config.validate();
        double amplitude = config.getAmplitude();
        double crackDepth = config.getCrackDepth();
        double horizontalScale = config.getHorizontalScale();
        double verticalScale = config.getVerticalScale();
        double crackScale = config.getCrackScale();
        double crackWidth = config.getCrackWidth();
        double minimumSlope = config.getMinimumSlope();
        double slopeFade = config.getSlopeFade();
        double fluidClearance = config.getFluidClearance();
        double fluidFade = config.getFluidFade();
        if (amplitude + crackDepth == 0D) {
            return DISABLED;
        }
        long seed = options.seed() ^ config.getSeed();
        NoiseSource density = amplitude == 0D ? null : noiseFactory.create(
                Objects.requireNonNull(config.getDensityStyle(), "terrain3D.densityStyle"), seed ^ DENSITY_SALT);
        NoiseSource cracks = crackDepth == 0D ? null : noiseFactory.create(
                Objects.requireNonNull(config.getCrackStyle(), "terrain3D.crackStyle"), seed ^ CRACK_SALT);
        return new CompiledProfile(config, amplitude, crackDepth, crackWidth, crackScale,
                64D / horizontalScale, 64D / verticalScale, 64D / crackScale,
                minimumSlope, slopeFade, fluidClearance, fluidFade, density, cracks);
    }

    private double baseHeight(int x, int z) {
        return finite(sources.heights().sample(x, z), x, z);
    }

    private static double finite(double height, int x, int z) {
        if (!Double.isFinite(height)) {
            throw new IllegalStateException("Nonfinite terrain height at " + x + "," + z);
        }
        return height;
    }

    private static double signed(NoiseSource source, double x, double y, double z) {
        double sampled = source.sample(x, y, z);
        if (!Double.isFinite(sampled)) {
            throw new IllegalStateException("Nonfinite terrain3D density at " + x + "," + y + "," + z);
        }
        return Math.clamp(sampled, -1D, 1D);
    }

    private static double interpolate(double northWest, double northEast, double southWest,
                                      double southEast, double x, double z) {
        return lerp(lerp(northWest, northEast, x), lerp(southWest, southEast, x), z);
    }

    private static double lerp(double lower, double upper, double fraction) {
        return lower + (upper - lower) * fraction;
    }

    private static double smooth(double value) {
        double bounded = Math.clamp(value, 0D, 1D);
        return bounded * bounded * (3D - 2D * bounded);
    }

    private static long pack(int x, int z) {
        return (long) x << 32 ^ z & 0xffffffffL;
    }

    public record Sources(BaseHeightSource heights, BiomeSource biomes) {
        public Sources {
            Objects.requireNonNull(heights, "Base terrain height source");
            Objects.requireNonNull(biomes, "Base terrain biome source");
        }
    }

    public record Options(long seed, int height, double fluidHeight, PackRuntime runtime, boolean enabled) {
        public Options {
            if (height < 2 || height > 4096 || !Double.isFinite(fluidHeight)) {
                throw new IllegalArgumentException("Invalid volumetric terrain runtime options");
            }
        }
    }

    @FunctionalInterface
    public interface BaseHeightSource {
        double sample(int x, int z);

        default void sample(int[] xs, int[] zs, int count, double[] heights) {
            for (int index = 0; index < count; index++) {
                heights[index] = sample(xs[index], zs[index]);
            }
        }
    }

    @FunctionalInterface
    public interface BiomeSource {
        IrisBiome sample(int x, int z);
    }

    @FunctionalInterface
    interface NoiseFactory {
        NoiseSource create(IrisGeneratorStyle style, long seed);
    }

    @FunctionalInterface
    interface NoiseSource {
        double sample(double x, double y, double z);
    }

    private static final class ColumnMemo {
        private Object generation;
        private long key;
        private Terrain3DColumn column;
    }

    private final class Anchor {
        private static final long SHELL_BYTES = HeapBytes.object(2L * Integer.BYTES + 2L * Double.BYTES + HeapBytes.references(3L));

        private final int x;
        private final int z;
        private final CompiledProfile profile;
        private final double height;
        private final double strength;
        private final AtomicReferenceArray<NodeSample> samples;

        private Anchor(int x, int z, CompiledProfile profile, double height, double strength) {
            this.x = x;
            this.z = z;
            this.profile = profile;
            this.height = height;
            this.strength = strength;
            samples = strength == 0D ? null
                    : new AtomicReferenceArray<>(Math.ceilDiv(options.height(), STEP) + 1);
        }

        private long retainedBytes() {
            if (samples == null) {
                return SHELL_BYTES;
            }
            long bytes = SHELL_BYTES + HeapBytes.object(HeapBytes.REFERENCE) + HeapBytes.array(samples.length(), HeapBytes.REFERENCE);
            for (int index = 0; index < samples.length(); index++) {
                NodeSample sample = samples.getPlain(index);
                if (sample != null) {
                    bytes += NodeSample.BYTES;
                }
            }
            return bytes;
        }

        private double amplitude() {
            return profile.amplitude * strength;
        }

        private double crackDepth() {
            return profile.crackDepth * strength;
        }

        private double heightOffset(double baseHeight) {
            return (height - baseHeight) * strength;
        }

        private NodeSample sample(int y) {
            if (samples == null) {
                return EMPTY_SAMPLE;
            }
            int index = y / STEP;
            NodeSample cached = samples.get(index);
            if (cached != null) {
                return cached;
            }
            double fade = strength * smooth((y - options.fluidHeight() - profile.fluidClearance)
                    / profile.fluidFade);
            double displacement = profile.density == null || fade == 0D ? 0D
                    : profile.amplitude * fade * signed(profile.density,
                    x * profile.horizontalFrequency, y * profile.verticalFrequency, z * profile.horizontalFrequency);
            double crackDistance = profile.cracks == null || fade == 0D ? 0D
                    : profile.crackScale * 0.5D * signed(profile.cracks,
                    x * profile.crackFrequency, y * profile.crackFrequency * 0.25D, z * profile.crackFrequency);
            NodeSample computed = new NodeSample(displacement, crackDistance, profile.crackDepth * fade);
            return samples.compareAndSet(index, null, computed) ? computed : samples.get(index);
        }
    }

    private record NodeSample(double displacement, double crackDistance, double crackDepth) {
        private static final long BYTES = HeapBytes.object(3L * Double.BYTES);
    }

    private record CompiledProfile(IrisTerrain3D config, double amplitude, double crackDepth,
                                   double crackWidth, double crackScale, double horizontalFrequency,
                                   double verticalFrequency, double crackFrequency,
                                   double minimumSlope, double slopeFade, double fluidClearance,
                                   double fluidFade, NoiseSource density, NoiseSource cracks) {
    }

    /**
     * Groups the 16x16 block area of one chunk into a single cache entry, so neighbouring lookups share one
     * lock-free set probe and a working set of whole chunks is evicted together.
     */
    private static final class BlockCache<T> {
        private final ConcurrentClockCache<AtomicReferenceArray<T>> blocks = new ConcurrentClockCache<>(ConcurrentClockCache.WAYS);
        private final CacheMeter meter = new CacheMeter();
        private final ClockCacheParticipant<AtomicReferenceArray<T>> participant;
        private final int cellShift;
        private final int axisMask;
        private final int axisBits;

        private BlockCache(String name, int cellShift, ToLongFunction<T> weigher, long filledCellBytes, MemoryBudget budget) {
            this.cellShift = cellShift;
            axisBits = 4 - cellShift;
            axisMask = (1 << axisBits) - 1;
            int blockSize = 1 << (axisBits * 2);
            long blockShell = HeapBytes.object(HeapBytes.REFERENCE) + HeapBytes.array(blockSize, HeapBytes.REFERENCE);
            participant = new ClockCacheParticipant<>(name, blocks, (AtomicReferenceArray<T> block) -> {
                long bytes = blockShell;
                for (int index = 0; index < block.length(); index++) {
                    T value = block.getPlain(index);
                    if (value != null) {
                        bytes += weigher.applyAsLong(value);
                    }
                }
                return bytes;
            }, blockShell + blockSize * filledCellBytes, ChunksInFlight.COUNT, meter);
            budget.register(participant);
        }

        private T get(int x, int z) {
            AtomicReferenceArray<T> block = blocks.get(blockKey(x, z));
            return block == null ? null : block.getAcquire(slot(x, z));
        }

        private T putIfAbsent(int x, int z, T value) {
            long key = blockKey(x, z);
            AtomicReferenceArray<T> block = blocks.get(key);
            if (block == null) {
                block = blocks.putIfAbsent(key, new AtomicReferenceArray<>(1 << (axisBits * 2)));
            }
            T existing = block.compareAndExchange(slot(x, z), null, value);
            return existing == null ? value : existing;
        }

        private void clear() {
            blocks.clear();
        }

        private int size() {
            int[] size = new int[1];
            blocks.forEach(block -> {
                for (int index = 0; index < block.length(); index++) {
                    if (block.getAcquire(index) != null) {
                        size[0]++;
                    }
                }
            });
            return size[0];
        }

        private static long blockKey(int x, int z) {
            return pack(x >> 4, z >> 4);
        }

        private int slot(int x, int z) {
            return ((x >> cellShift) & axisMask) << axisBits | ((z >> cellShift) & axisMask);
        }
    }
}
