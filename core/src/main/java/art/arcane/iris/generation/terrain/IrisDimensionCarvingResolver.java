package art.arcane.iris.generation.terrain;

import art.arcane.iris.generation.runtime.PackRuntime;
import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.iris.generation.noise.IrisGeneratorStyle;
import art.arcane.iris.pack.value.IrisRange;
import art.arcane.iris.pack.value.IrisRaritySelection;

import art.arcane.volmlib.util.math.Rarity;

import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.volmlib.util.collection.KList;
import art.arcane.volmlib.util.noise.CNG;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

public final class IrisDimensionCarvingResolver {
    private static final int MAX_CHILD_DEPTH = 32;
    private static final long CHILD_SEED_SALT = 0x9E3779B97F4A7C15L;

    private IrisDimensionCarvingResolver() {

    }

    public static Snapshot snapshot(Engine engine) {
        return new Snapshot(engine);
    }

    public static IrisBiome resolveBiome(Engine engine, int worldX, int worldY, int worldZ, State state) {
        State resolvedState = state == null ? threadState(engine) : state;
        IrisDimension dimension = engine.getDimension();
        IrisData data = engine.getData();
        resolvedState.bind(engine, dimension, data);
        return resolveBoundBiome(engine, dimension, worldX, worldY, worldZ, data, resolvedState);
    }

    private static IrisBiome resolveBoundBiome(Engine engine, IrisDimension dimension, int worldX, int worldY, int worldZ, IrisData data, State resolvedState) {
        worldY = resolvedState.lookupY(worldX, worldY, worldZ);
        IrisDimensionCarvingEntry root = resolveBoundRootEntry(dimension, worldY, data, resolvedState);
        if (root == null) {
            return null;
        }
        IrisDimensionCarvingEntry resolved = resolveBoundFromRoot(engine, root, worldX, worldY, worldZ, data, resolvedState);
        return resolved == null ? null : resolveBoundEntryBiome(data, resolved, resolvedState);
    }

    public static IrisDimensionCarvingEntry resolveRootEntry(Engine engine, int worldY) {
        return resolveRootEntry(engine, worldY, threadState(engine));
    }

    public static IrisDimensionCarvingEntry resolveRootEntry(Engine engine, int worldY, State state) {
        State resolvedState = state == null ? threadState(engine) : state;
        IrisDimension dimension = engine.getDimension();
        IrisData data = engine.getData();
        resolvedState.bind(engine, dimension, data);
        return resolveBoundRootEntry(dimension, worldY, data, resolvedState);
    }

    public static IrisDimensionCarvingEntry resolveFromRoot(Engine engine, IrisDimensionCarvingEntry rootEntry, int worldX, int worldY, int worldZ, State state) {
        State resolvedState = state == null ? threadState(engine) : state;
        IrisData data = resolvedState.bind(engine);
        return resolveBoundFromRoot(engine, rootEntry, worldX, worldY, worldZ, data, resolvedState);
    }

    public static IrisBiome resolveEntryBiome(Engine engine, IrisDimensionCarvingEntry entry) {
        return resolveEntryBiome(engine, entry, null);
    }

    public static IrisBiome resolveEntryBiome(Engine engine, IrisDimensionCarvingEntry entry, State state) {
        if (entry == null) {
            return null;
        }

        if (state == null) {
            return entry.getRealBiome(engine.getData());
        }

        return resolveBoundEntryBiome(state.bind(engine), entry, state);
    }

    private static IrisDimensionCarvingEntry resolveBoundRootEntry(IrisDimension dimension, int worldY, IrisData data, State resolvedState) {
        int slot = resolvedState.rootSlot(worldY);
        if (slot >= 0) {
            return resolvedState.roots[slot];
        }

        List<IrisDimensionCarvingEntry> entries = dimension.getCarving();
        HeightBand band = new HeightBand();
        if (entries == null || entries.isEmpty()) {
            resolvedState.rememberRoot(worldY, null, band);
            return null;
        }

        IrisDimensionCarvingEntry resolved = null;
        for (IrisDimensionCarvingEntry entry : entries) {
            if (entry != null && entry.isEnabled() && entry.getWorldYRange() != null) {
                band.narrowTo(entry.getWorldYRange(), worldY);
            }
            if (!isRootCandidate(data, entry, worldY, resolvedState)) {
                continue;
            }

            resolved = entry;
        }

        resolvedState.rememberRoot(worldY, resolved, band);
        return resolved;
    }

    private static IrisDimensionCarvingEntry resolveBoundFromRoot(Engine engine, IrisDimensionCarvingEntry rootEntry, int worldX, int worldY, int worldZ, IrisData data, State resolvedState) {
        if (rootEntry == null) {
            return null;
        }

        ColumnResolutions columns = resolvedState.columns(rootEntry);
        int slot = ((worldX & 31) << 5) | (worldZ & 31);
        long coordinate = ((long) worldX << 32) | (worldZ & 0xffffffffL);
        if (columns != null && columns.entries[slot] != null && columns.coordinates[slot] == coordinate
                && worldY >= columns.lowestYs[slot] && worldY <= columns.highestYs[slot]) {
            resolvedState.childBand.set(columns.lowestYs[slot], columns.highestYs[slot]);
            return columns.entries[slot];
        }

        IrisBiome rootBiome = resolveBoundEntryBiome(data, rootEntry, resolvedState);
        if (rootBiome == null) {
            return null;
        }

        int remainingDepth = clampDepth(rootEntry.getChildRecursionDepth());
        if (remainingDepth <= 0 || terminal(engine, data, rootEntry, rootBiome, resolvedState)) {
            resolvedState.childBand.set(Integer.MIN_VALUE, Integer.MAX_VALUE);
            return rootEntry;
        }

        IrisDimensionCarvingEntry current = rootEntry;
        int depth = remainingDepth;
        boolean cacheable = true;
        // Children are picked by column, so the answer holds for every height on the same side of the bands met on the way.
        int lowestY = Integer.MIN_VALUE;
        int highestY = Integer.MAX_VALUE;
        while (depth > 0) {
            cacheable &= fixedChildStyle(current);
            IrisDimensionCarvingEntry selected = selectChild(engine, data, current, worldX, worldZ, resolvedState);
            if (selected == null || selected == current) {
                break;
            }
            IrisRange band = selected.getWorldYRange();
            if (band != null) {
                if (worldY < band.getMin()) {
                    highestY = Math.min(highestY, (int) Math.ceil(band.getMin()) - 1);
                    break;
                }
                if (worldY > band.getMax()) {
                    lowestY = Math.max(lowestY, (int) Math.floor(band.getMax()) + 1);
                    break;
                }
                lowestY = Math.max(lowestY, (int) Math.ceil(band.getMin()));
                highestY = Math.min(highestY, (int) Math.floor(band.getMax()));
            }

            depth--;
            int childDepthLimit = clampDepth(selected.getChildRecursionDepth());
            if (childDepthLimit < depth) {
                depth = childDepthLimit;
            }
            current = selected;
        }

        if (cacheable) {
            if (columns == null) {
                columns = resolvedState.addColumns(rootEntry);
            }
            columns.coordinates[slot] = coordinate;
            columns.lowestYs[slot] = lowestY;
            columns.highestYs[slot] = highestY;
            columns.entries[slot] = current;
            resolvedState.childBand.set(lowestY, highestY);
        } else {
            resolvedState.childBand.set(worldY, worldY);
        }
        return current;
    }

    private static boolean terminal(Engine engine, IrisData data, IrisDimensionCarvingEntry entry, IrisBiome biome, State state) {
        KList<String> children = entry.getChildren();
        if (children == null || children.isEmpty()) {
            return true;
        }
        return selectionPlan(engine, data, entry, biome, state).size() <= 1L;
    }

    private static IrisRaritySelection<CarvingChoice> selectionPlan(Engine engine, IrisData data, IrisDimensionCarvingEntry parent,
                                                                    IrisBiome parentBiome, State state) {
        IrisRaritySelection<CarvingChoice> selectionPlan = state.selectionPlans.get(parent);
        if (selectionPlan == null) {
            selectionPlan = buildSelectionPlan(data, parent, parentBiome, state.entryIndex, state);
            state.selectionPlans.put(parent, selectionPlan);
        }
        return selectionPlan;
    }

    private static boolean fixedChildStyle(IrisDimensionCarvingEntry entry) {
        for (IrisGeneratorStyle style = entry.getChildStyle(); style != null; style = style.getFracture()) {
            if (style.getExpression() != null) {
                return false;
            }
        }
        return true;
    }

    private static IrisBiome resolveBoundEntryBiome(IrisData data, IrisDimensionCarvingEntry entry, State state) {
        if (state.biomeCache.containsKey(entry)) {
            return state.biomeCache.get(entry);
        }

        IrisBiome biome = entry.getRealBiome(data);
        state.biomeCache.put(entry, biome);
        return biome;
    }

    private static boolean isRootCandidate(IrisData data, IrisDimensionCarvingEntry entry, int worldY, State state) {
        if (entry == null || !entry.isEnabled()) {
            return false;
        }

        IrisRange worldYRange = entry.getWorldYRange();
        if (worldYRange != null && !worldYRange.contains(worldY)) {
            return false;
        }

        return resolveBoundEntryBiome(data, entry, state) != null;
    }

    private static IrisDimensionCarvingEntry selectChild(
            Engine engine,
            IrisData data,
            IrisDimensionCarvingEntry parent,
            int worldX,
            int worldZ,
            State state
    ) {
        KList<String> children = parent.getChildren();
        if (children == null || children.isEmpty()) {
            return parent;
        }

        IrisBiome parentBiome = resolveBoundEntryBiome(data, parent, state);
        if (parentBiome == null) {
            return parent;
        }

        IrisRaritySelection<CarvingChoice> selectionPlan = selectionPlan(engine, data, parent, parentBiome, state);
        if (selectionPlan.size() <= 1L) {
            return parent;
        }

        long seed = resolveChildSeed(engine, state);
        CNG childGenerator = parent.getChildrenGenerator(seed, PackRuntime.of(engine, data));
        double sample = childGenerator.noiseFast2D(worldX, worldZ);
        CarvingChoice selected = selectionPlan.select(sample);
        if (selected == null || selected.entry == null) {
            return parent;
        }

        return selected.entry;
    }

    private static IrisRaritySelection<CarvingChoice> buildSelectionPlan(
            IrisData data,
            IrisDimensionCarvingEntry parent,
            IrisBiome parentBiome,
            Map<String, IrisDimensionCarvingEntry> entryIndex,
            State state
    ) {
        List<CarvingChoice> options = new ArrayList<>();
        KList<String> children = parent.getChildren();
        if (children != null) {
            for (String childId : children) {
                if (childId == null || childId.isBlank()) {
                    continue;
                }

                IrisDimensionCarvingEntry child = entryIndex.get(childId.trim());
                if (child == null || !child.isEnabled()) {
                    continue;
                }

                IrisBiome childBiome = resolveBoundEntryBiome(data, child, state);
                if (childBiome == null) {
                    continue;
                }

                options.add(new CarvingChoice(child, rarity(childBiome)));
            }
        }

        options.add(new CarvingChoice(parent, rarity(parentBiome)));
        return IrisRaritySelection.create(options);
    }

    private static int rarity(IrisBiome biome) {
        if (biome == null) {
            return 1;
        }

        int rarity = biome.getRarity();
        return Math.max(rarity, 1);
    }

    private static int clampDepth(int depth) {
        if (depth <= 0) {
            return 0;
        }

        return Math.min(depth, MAX_CHILD_DEPTH);
    }

    private static long resolveChildSeed(Engine engine, State state) {
        if (state.childSeed == null) {
            state.childSeed = engine.getSeedManager().getCarve() ^ CHILD_SEED_SALT;
        }

        return state.childSeed;
    }

    /** The calling thread's resolver state for this engine; engines without a pack runtime resolve unmemoized. */
    public static State threadState(Engine engine) {
        PackRuntime runtime = engine.getPackRuntime();
        return runtime == null ? new State() : runtime.carvingResolverState();
    }

    /**
     * Resolves biomes for many heights against the dimension and pack the engine had when it was taken. It shares its
     * thread's resolver state, so only that thread may use it.
     */
    public static final class Snapshot {
        private final Engine engine;
        private final IrisDimension dimension;
        private final IrisData data;
        private final State state;
        private int bindings;

        private Snapshot(Engine engine) {
            this.engine = engine;
            dimension = engine.getDimension();
            data = engine.getData();
            state = threadState(engine);
            bind();
        }

        private void bind() {
            state.bind(engine, dimension, data);
            bindings = state.bindings;
        }

        public IrisBiome resolveBiome(int worldX, int worldY, int worldZ) {
            if (state.bindings != bindings) {
                bind();
            }
            return resolveBoundBiome(engine, dimension, worldX, worldY, worldZ, data, state);
        }

        /** Narrows the band to heights around this one where the column has the same biome. */
        public IrisBiome resolveBiome(int worldX, int worldY, int worldZ, HeightBand band) {
            IrisBiome biome = resolveBiome(worldX, worldY, worldZ);
            if (state.ceiling != null && !state.ceiling.narrow(band, worldY, state.ceilingOffset(worldX, worldZ))) {
                return biome;
            }
            int slot = state.rootSlot(worldY);
            band.narrow(state.rootBands[slot]);
            if (state.roots[slot] != null) {
                band.narrow(state.childBand);
            }
            return biome;
        }
    }

    public static final class State {
        private static final int ROOT_SLOTS = 512;

        private int[] rootWorldYs;
        private IrisDimensionCarvingEntry[] roots;
        private boolean[] rootsKnown;
        private HeightBand[] rootBands;
        /** The heights around the last resolved one at which its column picks the same child. */
        private final HeightBand childBand = new HeightBand();
        private final Map<IrisDimensionCarvingEntry, IrisRaritySelection<CarvingChoice>> selectionPlans = new IdentityHashMap<>();
        private final Map<IrisDimensionCarvingEntry, IrisBiome> biomeCache = new IdentityHashMap<>();
        private int bindings;
        private WeakReference<Engine> engineIdentity;
        private WeakReference<IrisDimension> dimensionIdentity;
        private WeakReference<IrisData> dataIdentity;
        private Map<String, IrisDimensionCarvingEntry> entryIndex;
        private Long childSeed;
        /** The columns read last under each root. A chunk asks for the same ones again in every band. */
        private final Map<IrisDimensionCarvingEntry, ColumnResolutions> columnsByRoot = new IdentityHashMap<>();
        private IrisDimensionCarvingEntry lastRoot;
        private ColumnResolutions lastColumns;
        private CarvingCeiling ceiling;
        private CeilingEdges edges;

        public CarvingCeiling ceiling(Engine engine) {
            bind(engine);
            return ceiling;
        }

        private int lookupY(int x, int y, int z) {
            if (ceiling == null || !ceiling.reaches(y)) {
                return y;
            }
            return ceiling.lookupY(x, y, z, ceilingOffset(x, z));
        }

        private double ceilingOffset(int x, int z) {
            if (edges == null) {
                edges = new CeilingEdges();
            }
            return edges.offset(ceiling, x, z);
        }

        private IrisData bind(Engine engine) {
            IrisData data = engine.getData();
            bind(engine, engine.getDimension(), data);
            return data;
        }

        private void bind(Engine engine, IrisDimension dimension, IrisData data) {
            if (references(engineIdentity, engine)
                    && references(dimensionIdentity, dimension)
                    && references(dataIdentity, data)) {
                return;
            }
            bindings++;
            engineIdentity = new WeakReference<>(engine);
            dimensionIdentity = new WeakReference<>(dimension);
            dataIdentity = new WeakReference<>(data);
            if (rootsKnown != null) {
                Arrays.fill(rootsKnown, false);
                Arrays.fill(roots, null);
            }
            selectionPlans.clear();
            biomeCache.clear();
            entryIndex = dimension.getCarvingEntryIndex();
            childSeed = null;
            columnsByRoot.clear();
            lastRoot = null;
            lastColumns = null;
            edges = null;
            ceiling = CarvingCeiling.create(engine, dimension);
        }

        private ColumnResolutions columns(IrisDimensionCarvingEntry root) {
            if (root != lastRoot) {
                lastRoot = root;
                lastColumns = columnsByRoot.get(root);
            }
            return lastColumns;
        }

        private ColumnResolutions addColumns(IrisDimensionCarvingEntry root) {
            ColumnResolutions added = new ColumnResolutions();
            columnsByRoot.put(root, added);
            lastRoot = root;
            lastColumns = added;
            return added;
        }

        private int rootSlot(int worldY) {
            int slot = worldY & (ROOT_SLOTS - 1);
            return rootsKnown != null && rootsKnown[slot] && rootWorldYs[slot] == worldY ? slot : -1;
        }

        private void rememberRoot(int worldY, IrisDimensionCarvingEntry root, HeightBand band) {
            if (rootsKnown == null) {
                rootWorldYs = new int[ROOT_SLOTS];
                roots = new IrisDimensionCarvingEntry[ROOT_SLOTS];
                rootsKnown = new boolean[ROOT_SLOTS];
                rootBands = new HeightBand[ROOT_SLOTS];
            }
            int slot = worldY & (ROOT_SLOTS - 1);
            rootWorldYs[slot] = worldY;
            roots[slot] = root;
            rootBands[slot] = band;
            rootsKnown[slot] = true;
        }

        private static boolean references(WeakReference<?> identity, Object value) {
            return identity != null && identity.get() == value;
        }
    }

    /** The rolling edge of the ceiling in the columns read last, which is the same at every height. */
    private static final class CeilingEdges {
        private final long[] coordinates = new long[1024];
        private final double[] offsets = new double[1024];
        private final boolean[] known = new boolean[1024];

        private double offset(CarvingCeiling ceiling, int x, int z) {
            int slot = ((x & 31) << 5) | (z & 31);
            long coordinate = ((long) x << 32) | (z & 0xffffffffL);
            if (!known[slot] || coordinates[slot] != coordinate) {
                offsets[slot] = ceiling.offset(x, z);
                coordinates[slot] = coordinate;
                known[slot] = true;
            }
            return offsets[slot];
        }
    }

    private static final class ColumnResolutions {
        private final long[] coordinates = new long[1024];
        private final int[] lowestYs = new int[1024];
        private final int[] highestYs = new int[1024];
        private final IrisDimensionCarvingEntry[] entries = new IrisDimensionCarvingEntry[1024];
    }

    private static final class CarvingChoice implements Rarity {
        private final IrisDimensionCarvingEntry entry;
        private final int rarity;

        private CarvingChoice(IrisDimensionCarvingEntry entry, int rarity) {
            this.entry = entry;
            this.rarity = rarity;
        }

        @Override
        public int getRarity() {
            return rarity;
        }
    }
}
