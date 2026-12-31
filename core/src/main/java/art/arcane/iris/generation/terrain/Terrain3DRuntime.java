package art.arcane.iris.generation.terrain;

import art.arcane.iris.generation.runtime.ThreadSlots;
import art.arcane.iris.generation.hydrology.grid.GridCompute;
import art.arcane.iris.generation.cache.ConcurrentClockCache;
import art.arcane.iris.generation.cache.HeapBytes;
import art.arcane.iris.generation.memory.CacheMeter;
import art.arcane.iris.generation.memory.ChunksInFlight;
import art.arcane.iris.generation.memory.ClockCacheParticipant;
import art.arcane.iris.generation.memory.MemoryBudget;
import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.iris.generation.noise.IrisGeneratorStyle;
import art.arcane.iris.generation.noise.NoiseRuntime;
import art.arcane.volmlib.util.noise.CNG;
import art.arcane.volmlib.util.math.RNG;
import it.unimi.dsi.fastutil.longs.LongIterator;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;

import java.lang.invoke.MethodHandles;
import java.lang.invoke.VarHandle;
import java.util.Arrays;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicReferenceArray;
import java.util.concurrent.atomic.LongAdder;
import java.util.function.ToLongFunction;

public final class Terrain3DRuntime {
    private static final int STEP = 4;
    private static final int PAGE_SHIFT = 4;
    private static final int PAGE_SIZE = 1 << PAGE_SHIFT;
    private static final long DENSITY_SALT = 0x536E4A11C924B3D7L;
    private static final long CRACK_SALT = 0x7839A16DC4052EFBL;
    private static final double[] NO_RISES = new double[0];
    private static final NodeSample EMPTY_SAMPLE = new NodeSample(0D, 0D, 0D);
    private static final CompiledProfile DISABLED = new CompiledProfile(null, 0, 0, 0, 0,
            0, 0, 0, 0, 0, 0, 0, null, null, null);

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
    private volatile boolean projectionVerified;
    private volatile boolean projectionDisabled;
    private final LongAdder projectedColumns = new LongAdder();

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
        long pages = Math.ceilDiv(nodes, PAGE_SIZE);
        return Anchor.SHELL_BYTES + referenceArrayBytes(pages) + pages * referenceArrayBytes(PAGE_SIZE)
                + nodes * NodeSample.BYTES;
    }

    private static long referenceArrayBytes(long count) {
        return HeapBytes.object(HeapBytes.REFERENCE) + HeapBytes.array(count, HeapBytes.REFERENCE);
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
        if (Boolean.getBoolean("iris.generation.counters") && projectedColumns.sum() != 0) {
            System.getLogger(Terrain3DRuntime.class.getName()).log(System.Logger.Level.INFO,
                    "Iris terrain columns projected " + projectedColumns.sumThenReset());
        }
        projectionVerified = false;
        projectionDisabled = false;
        columns.clear();
        anchors.clear();
        synchronized (profileLock) {
            for (CompiledProfile profile : profiles.values()) {
                if (profile.field != null) profile.field.close();
            }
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
        EndTerrain field = northWest.profile.field;
        Terrain3DColumn projected = null;
        if (field != null && baseHeight == 256 && northWest.height == 256 && northEast.height == 256
                && southWest.height == 256 && southEast.height == 256 && northWest.profile == northEast.profile
                && northWest.profile == southWest.profile && northWest.profile == southEast.profile
                && northWest.strength == 1 && northEast.strength == 1 && southWest.strength == 1 && southEast.strength == 1) {
            projected = field.column(x, z);
            if (projected != null && field.verified()) {
                field.accepted();
                return projected;
            }
        }
        double dx = (x - gridX) / (double) STEP;
        double dz = (z - gridZ) / (double) STEP;
        Band band = band(baseHeight, northWest, northEast, southWest, southEast, dx, dz);
        if (band == null) return Terrain3DColumn.unshaped(baseHeight, options.height());
        int minimum = band.minimum;
        int maximum = band.maximum;
        double densityHeight = band.densityHeight;
        double crackWidth = band.width;
        int[] boundaries = new int[16];
        int count = 1;
        boundaries[0] = 0;
        boolean previousSolid = true;
        int firstGridY = Math.floorDiv(minimum, STEP) * STEP;
        boolean cracks = crackWidth > 0D;
        // The first plane seeds the band below the loop. Hydrology samples many columns
        // directly on the lattice, where all four corners refer to the same anchor.
        double lowerDisplacement = 0D;
        double lowerCrack = 0D;
        double lowerDepth = 0D;
        for (int gridY = firstGridY - STEP; gridY <= maximum; gridY += STEP) {
            int planeY = gridY + STEP;
            NodeSample nw = northWest.sample(planeY);
            double upperDisplacement = nw.displacement;
            double upperCrack = nw.crackDistance;
            double upperDepth = nw.crackDepth;
            if (southEast != northWest) {
                NodeSample ne = northEast == northWest ? nw : northEast.sample(planeY);
                NodeSample sw = southWest == northWest ? nw : southWest.sample(planeY);
                NodeSample se = southEast == southWest ? sw : southEast == northEast ? ne : southEast.sample(planeY);
                upperDisplacement = interpolate(nw.displacement, ne.displacement, sw.displacement, se.displacement, dx, dz);
                if (cracks) {
                    upperCrack = interpolate(nw.crackDistance, ne.crackDistance, sw.crackDistance, se.crackDistance, dx, dz);
                    upperDepth = interpolate(nw.crackDepth, ne.crackDepth, sw.crackDepth, se.crackDepth, dx, dz);
                }
            }
            int lastY = Math.min(maximum, gridY + STEP - 1);
            for (int y = Math.max(minimum, gridY); y <= lastY; y++) {
                double dy = (y - gridY) / (double) STEP;
                double displacement = lerp(lowerDisplacement, upperDisplacement, dy);
                double fissure = 0D;
                if (cracks) {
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
        Terrain3DColumn column = new Terrain3DColumn(baseHeight, minimum, true, Arrays.copyOf(boundaries, count));
        // Check the first eligible mask against the full CPU span list before trusting this profile.
        if (projected != null) {
            if (projected.equals(column)) {
                field.accepted();
                return projected;
            }
            field.disable("device span check failed");
        }
        return column;
    }

    private record Band(double base, double densityHeight, double width, int minimum, int maximum) {}

    private Band band(double baseHeight, Anchor northWest, Anchor northEast, Anchor southWest, Anchor southEast,
                      double dx, double dz) {
        double amplitude = interpolate(northWest.amplitude(), northEast.amplitude(),
                southWest.amplitude(), southEast.amplitude(), dx, dz);
        double crackDepth = interpolate(northWest.crackDepth(), northEast.crackDepth(),
                southWest.crackDepth(), southEast.crackDepth(), dx, dz);
        if (amplitude + crackDepth <= 0D) {
            return null;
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
            return null;
        }
        return new Band(baseHeight, densityHeight, crackDepth > 0D ? crackWidth : 0D, minimum, maximum);
    }

    /**
     * Project the already requested part of one chunk. Arbitrary styles and expressions stay
     * in Anchor.sample. Share each sampled corner vertically and between adjacent columns.
     */
    public void projectChunk(int originX, int originZ, int[] xs, int[] zs, int count) {
        if (count < 64 || count > 256 || projectionDisabled || !GridCompute.canProject()
                || (originX & 15) != 0 || (originZ & 15) != 0) return;
        Object generation = cacheGeneration;
        Anchor[] lattice = new Anchor[25];
        int active = 0;
        for (int i = 0; i < lattice.length; i++) {
            Anchor a = anchors.get(originX + i % 5 * STEP, originZ + i / 5 * STEP);
            if (a == null) continue;
            if (a.profile.field != null) return;
            lattice[i] = a;
            if (a.strength > 0D) active++;
        }
        if (active < 4) return;
        Band[] bands = new Band[count];
        int[] ids = new int[count];
        int[] corners = new int[count * 4];
        int[] bottom = new int[25];
        int[] top = new int[25];
        Arrays.fill(bottom, Integer.MAX_VALUE);
        int size = 0, cells = 0, words = 0;
        for (int i = 0; i < count; i++) {
            int x = xs[i] - originX, z = zs[i] - originZ;
            if ((x | z) < 0 || (x | z) >= 16) return;
            if (columns.get(xs[i], zs[i]) != null) continue;
            int a = (z >> 2) * 5 + (x >> 2);
            int b = (x & 3) == 0 ? a : a + 1;
            int c = (z & 3) == 0 ? a : a + 5;
            int d = c + b - a;
            if (lattice[a] == null || lattice[b] == null || lattice[c] == null || lattice[d] == null) continue;
            if (lattice[a].strength + lattice[b].strength + lattice[c].strength + lattice[d].strength == 0D) continue;
            Band band = band(baseHeight(xs[i], zs[i]), lattice[a], lattice[b], lattice[c], lattice[d],
                    (x & 3) * 0.25, (z & 3) * 0.25);
            if (band == null) continue;
            int lo = band.minimum / STEP, hi = band.maximum / STEP + 1;
            corners[4 * size] = a;
            corners[4 * size + 1] = b;
            corners[4 * size + 2] = c;
            corners[4 * size + 3] = d;
            for (int j = 0; j < 4; j++) {
                int p = corners[4 * size + j];
                bottom[p] = Math.min(bottom[p], lo);
                top[p] = Math.max(top[p], hi);
            }
            words = Math.max(words, (hi - lo + 7) / 8);
            cells += band.maximum - band.minimum + 1;
            ids[size] = i;
            bands[size++] = band;
        }
        if (cells < 4096 || !GridCompute.canProject()) return;
        int length = size * 10;
        for (int i = 0; i < 25; i++) {
            if (bottom[i] <= top[i]) length += 3 * (top[i] - bottom[i] + 1);
        }
        // Headers hold the vertical bounds, height, width, two blend fractions and four
        // addresses. The remainder holds only the required levels of each shared anchor.
        double[] data = new double[length];
        int pos = size * 10;
        int[] offsets = new int[25];
        for (int i = 0; i < 25; i++) {
            if (bottom[i] > top[i]) continue;
            offsets[i] = pos - 3 * bottom[i];
            for (int level = bottom[i]; level <= top[i]; level++) {
                NodeSample node = lattice[i].sample(level * STEP);
                data[pos++] = node.displacement;
                data[pos++] = node.crackDistance;
                data[pos++] = node.crackDepth;
            }
        }
        for (int i = 0; i < size; i++) {
            Band band = bands[i];
            pos = i * 10;
            data[pos++] = band.minimum;
            data[pos++] = band.maximum;
            data[pos++] = band.densityHeight;
            data[pos++] = band.width;
            data[pos++] = (xs[ids[i]] & 3) * 0.25;
            data[pos++] = (zs[ids[i]] & 3) * 0.25;
            for (int j = 0; j < 4; j++) {
                data[pos++] = offsets[corners[4 * i + j]] + (band.minimum / STEP) * 3;
            }
        }
        int[] masks = GridCompute.project(data, length, size, words);
        if (masks == null) return;
        boolean verify = !projectionVerified;
        int accepted = 0;
        Terrain3DColumn[] results = new Terrain3DColumn[size];
        for (int i = 0; i < size; i++) {
            Band band = bands[i];
            Terrain3DColumn column = unpack(band.base, band.minimum, band.maximum, masks, i * words, words);
            if (column == null) continue;
            if (verify && !column.equals(createColumn(xs[ids[i]], zs[ids[i]]))) {
                projectionDisabled = true;
                System.getLogger(Terrain3DRuntime.class.getName()).log(System.Logger.Level.WARNING,
                        "Iris using CPU for terrain interpolation after a column mismatch");
                return;
            }
            results[i] = column;
            accepted++;
        }
        if (accepted == 0 || projectionDisabled || generation != cacheGeneration) return;
        if (verify) {
            projectionVerified = true;
            System.getLogger(Terrain3DRuntime.class.getName()).log(System.Logger.Level.INFO,
                    "Iris using " + GridCompute.projectionApi() + " for volumetric terrain interpolation");
        }
        projectedColumns.add(accepted);
        for (int i = 0; i < size; i++) {
            if (results[i] != null) {
                columns.putIfAbsent(xs[ids[i]], zs[ids[i]], new Terrain3DFragmentFilter.DensityColumn(results[i]));
            }
        }
    }

    // The second half of the output flags ambiguous comparisons and invalid sample ranges.
    static Terrain3DColumn unpack(double base, int lo, int hi, int[] masks, int offset, int words) {
        int[] edges = new int[16];
        int n = 1, prior = 1, start = lo & -STEP;
        for (int i = 0; i < words && start <= hi; i++, start += 32) {
            if (masks[masks.length / 2 + offset + i] != 0) return null;
            int bits = masks[offset + i];
            if (i == 0) bits |= (1 << (lo - start)) - 1;
            if (hi - start < 31) bits &= -1 >>> (31 - (hi - start));
            int transitions = bits ^ ((bits << 1) | prior);
            for (; transitions != 0; transitions &= transitions - 1) {
                int bit = Integer.numberOfTrailingZeros(transitions);
                if (n == edges.length) edges = Arrays.copyOf(edges, 2 * n);
                edges[n++] = start + bit - 1 + ((bits >>> bit) & 1);
            }
            prior = bits >>> 31;
        }
        if (prior != 0) {
            if (n == edges.length) edges = Arrays.copyOf(edges, n + 1);
            edges[n++] = hi;
        }
        return new Terrain3DColumn(base, lo, true, Arrays.copyOf(edges, n));
    }

    private Anchor anchor(int x, int z) {
        Anchor cached = anchors.get(x, z);
        if (cached != null) {
            anchors.meter.hit();
            return cached;
        }
        long started = System.nanoTime();
        CompiledProfile profile = profileAt(x, z);
        double height = profile == DISABLED ? 0D : baseHeight(x, z);
        double strength = profile == DISABLED ? 0D : fluidStrength(profile, height);
        if (strength > 0D && profile.minimumSlope > 0D) {
            double east = (baseHeight(x + STEP, z) - height) / STEP;
            if (needsSouth(profile, east)) {
                double south = (baseHeight(x, z + STEP) - height) / STEP;
                strength *= slopeStrength(profile, east, south);
            }
        }
        Anchor result = anchors.putIfAbsent(x, z, new Anchor(x, z, profile, height, strength));
        anchors.meter.miss(System.nanoTime() - started);
        return result;
    }

    private CompiledProfile profileAt(int x, int z) {
        IrisBiome biome = sources.biomes().sample(x, z);
        return profile(biome == null ? null : biome.getTerrain3D());
    }

    private double fluidStrength(CompiledProfile profile, double height) {
        return smooth((height - options.fluidHeight() - profile.fluidClearance) / profile.fluidFade);
    }

    private static boolean needsSouth(CompiledProfile profile, double east) {
        return (Math.abs(east) - profile.minimumSlope) / profile.slopeFade < 1D;
    }

    private static double slopeStrength(CompiledProfile profile, double east, double south) {
        double slope = StrictMath.sqrt(east * east + south * south);
        return smooth((slope - profile.minimumSlope) / profile.slopeFade);
    }

    /** Compact the private coordinate arrays from prepare so only shaped anchors ask for heights. */
    private void createAnchors(int[] xs, int[] zs) {
        long started = System.nanoTime();
        CompiledProfile[] profiles = new CompiledProfile[xs.length];
        int count = 0;
        for (int index = 0; index < xs.length; index++) {
            int x = xs[index];
            int z = zs[index];
            CompiledProfile profile = profileAt(x, z);
            if (profile == DISABLED) {
                anchors.putIfAbsent(x, z, new Anchor(x, z, profile, 0D, 0D));
            } else {
                xs[count] = x;
                zs[count] = z;
                profiles[count++] = profile;
            }
        }
        if (count > 0) {
            shapeAnchors(xs, zs, profiles, count);
        }
        anchors.meter.misses(xs.length, System.nanoTime() - started);
    }

    private void shapeAnchors(int[] xs, int[] zs, CompiledProfile[] profiles, int count) {
        double[] heights = new double[count];
        sources.heights().sample(xs, zs, count, heights);
        double[] strengths = new double[count];
        int[] sloped = new int[count];
        int slopes = 0;
        for (int index = 0; index < count; index++) {
            CompiledProfile profile = profiles[index];
            strengths[index] = fluidStrength(profile, finite(heights[index], xs[index], zs[index]));
            if (strengths[index] > 0D && profile.minimumSlope > 0D) {
                sloped[slopes++] = index;
            }
        }
        double[] east = rises(xs, zs, heights, sloped, slopes, STEP, 0);
        int gentle = 0;
        // Where the ground is steep enough to the east alone, the south changes nothing.
        for (int position = 0; position < slopes; position++) {
            CompiledProfile profile = profiles[sloped[position]];
            if (needsSouth(profile, east[position])) {
                east[gentle] = east[position];
                sloped[gentle++] = sloped[position];
            }
        }
        double[] south = rises(xs, zs, heights, sloped, gentle, 0, STEP);
        for (int position = 0; position < gentle; position++) {
            CompiledProfile profile = profiles[sloped[position]];
            strengths[sloped[position]] *= slopeStrength(profile, east[position], south[position]);
        }
        for (int index = 0; index < count; index++) {
            anchors.putIfAbsent(xs[index], zs[index],
                    new Anchor(xs[index], zs[index], profiles[index], heights[index], strengths[index]));
        }
    }

    /** How much the ground rises per block from some anchors to the next one over. */
    private double[] rises(int[] xs, int[] zs, double[] heights, int[] sloped, int count, int stepX, int stepZ) {
        if (count == 0) {
            return NO_RISES;
        }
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
        synchronized (profileLock) {
            CompiledProfile existing = profiles.get(config);
            if (existing != null) {
                return existing;
            }
            // Compile once. Losing a race here would leave the unused profile holding a GPU lease.
            CompiledProfile compiled = compile(config);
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
                minimumSlope, slopeFade, fluidClearance, fluidFade, density, cracks,
                EndTerrain.bind(config, options, density, cracks));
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

    public record Options(long seed, int height, double fluidHeight, NoiseRuntime runtime, boolean enabled) {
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
        // Projection reads a narrow band around the surface, so most pages stay unallocated.
        private final AtomicReferenceArray<AtomicReferenceArray<NodeSample>> pages;

        private Anchor(int x, int z, CompiledProfile profile, double height, double strength) {
            this.x = x;
            this.z = z;
            this.profile = profile;
            this.height = height;
            this.strength = strength;
            int nodes = Math.ceilDiv(options.height(), STEP) + 1;
            pages = strength == 0D ? null : new AtomicReferenceArray<>(Math.ceilDiv(nodes, PAGE_SIZE));
        }

        private long retainedBytes() {
            if (pages == null) return SHELL_BYTES;
            long bytes = SHELL_BYTES + referenceArrayBytes(pages.length());
            for (int p = 0; p < pages.length(); p++) {
                var page = pages.getPlain(p);
                if (page == null) continue;
                bytes += referenceArrayBytes(PAGE_SIZE);
                for (int i = 0; i < PAGE_SIZE; ++i) {
                    if (page.getPlain(i) != null) bytes += NodeSample.BYTES;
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
            if (pages == null) return EMPTY_SAMPLE;
            int node = y / STEP;
            int page = node >>> PAGE_SHIFT;
            var samples = pages.getAcquire(page);
            if (samples == null) {
                samples = new AtomicReferenceArray<>(PAGE_SIZE);
                var existing = pages.compareAndExchange(page, null, samples);
                if (existing != null) samples = existing;
            }
            int index = node & (PAGE_SIZE - 1);
            NodeSample cached = samples.get(index);
            if (cached != null) {
                return cached;
            }
            double fade = strength * smooth((y - options.fluidHeight() - profile.fluidClearance)
                    / profile.fluidFade);
            if (profile.field != null && fade != 0D) {
                double d = profile.field.sample(x, y, z);
                if (Double.isFinite(d)) {
                    NodeSample computed = new NodeSample(profile.amplitude * fade * EndTerrain.density(y, d),
                            profile.crackScale * 0.5D * EndTerrain.cracks(y, d), profile.crackDepth * fade);
                    return samples.compareAndSet(index, null, computed) ? computed : samples.get(index);
                }
            }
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
                                   double fluidFade, NoiseSource density, NoiseSource cracks, EndTerrain field) {
    }

    /**
     * Groups the 16x16 block area of one chunk into a single cache entry, so neighbouring lookups share one
     * lock-free set probe and a working set of whole chunks is evicted together.
     */
    private static final class BlockCache<T> {
        private final ConcurrentClockCache<Block<T>> blocks = new ConcurrentClockCache<>(ConcurrentClockCache.WAYS);
        private final CacheMeter meter = new CacheMeter();
        private final ClockCacheParticipant<Block<T>> participant;
        private final int cellShift;
        private final int axisMask;
        private final int axisBits;

        private BlockCache(String name, int cellShift, ToLongFunction<T> weigher, long filledCellBytes, MemoryBudget budget) {
            this.cellShift = cellShift;
            axisBits = 4 - cellShift;
            axisMask = (1 << axisBits) - 1;
            int blockSize = 1 << (axisBits * 2);
            long full = Block.SHELL_BYTES + HeapBytes.array(blockSize, HeapBytes.REFERENCE)
                    + blockSize * filledCellBytes;
            participant = new ClockCacheParticipant<>(name, blocks, block -> block.weight(weigher),
                    full, ChunksInFlight.COUNT, meter);
            budget.register(participant);
        }

        private T get(int x, int z) {
            Block<T> block = blocks.get(blockKey(x, z));
            return block == null ? null : block.get(slot(x, z));
        }

        private T putIfAbsent(int x, int z, T value) {
            long key = blockKey(x, z);
            int slot = slot(x, z);
            Block<T> block = blocks.get(key);
            if (block == null) {
                block = blocks.putIfAbsent(key, new Block<>(slot, value));
            }
            return block.putIfAbsent(slot, value, 1 << (axisBits * 2));
        }

        private void clear() {
            blocks.clear();
        }

        private int size() {
            int[] size = new int[1];
            blocks.forEach(block -> size[0] += block.size());
            return size[0];
        }

        private static long blockKey(int x, int z) {
            return pack(x >> 4, z >> 4);
        }

        private int slot(int x, int z) {
            return ((x >> cellShift) & axisMask) << axisBits | ((z >> cellShift) & axisMask);
        }

        /** A sparse query needs just one cell. Allocate the remaining slots on the second distinct write. */
        private static final class Block<T> {
            private static final long SHELL_BYTES = HeapBytes.object(Integer.BYTES + HeapBytes.references(2));
            private static final VarHandle CELL = MethodHandles.arrayElementVarHandle(Object[].class);
            private final int firstSlot;
            private final T first;
            private volatile Object[] cells;

            Block(int firstSlot, T first) {
                this.firstSlot = firstSlot;
                this.first = first;
            }

            @SuppressWarnings("unchecked")
            T get(int slot) {
                Object[] values = cells;
                if (values == null) return slot == firstSlot ? first : null;
                return (T) CELL.getAcquire(values, slot);
            }

            @SuppressWarnings("unchecked")
            T putIfAbsent(int slot, T value, int capacity) {
                if (slot == firstSlot) return first;
                Object[] values = cells;
                if (values == null) values = expand(capacity);
                T existing = (T) CELL.compareAndExchange(values, slot, null, value);
                return existing == null ? value : existing;
            }

            private synchronized Object[] expand(int capacity) {
                if (cells == null) {
                    Object[] values = new Object[capacity];
                    values[firstSlot] = first;
                    cells = values;
                }
                return cells;
            }

            int size() {
                Object[] values = cells;
                if (values == null) return 1;
                int count = 0;
                for (int i = 0; i < values.length; i++) {
                    if (CELL.getAcquire(values, i) != null) count++;
                }
                return count;
            }

            @SuppressWarnings("unchecked")
            long weight(ToLongFunction<T> weigher) {
                Object[] values = cells;
                if (values == null) return SHELL_BYTES + weigher.applyAsLong(first);
                long bytes = SHELL_BYTES + HeapBytes.array(values.length, HeapBytes.REFERENCE);
                for (int i = 0; i < values.length; i++) {
                    T value = (T) CELL.getAcquire(values, i);
                    if (value != null) bytes += weigher.applyAsLong(value);
                }
                return bytes;
            }
        }
    }
}
