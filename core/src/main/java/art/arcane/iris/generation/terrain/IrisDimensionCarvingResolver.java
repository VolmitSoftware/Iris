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
        IrisData data = resolvedState.bind(engine);
        worldY = resolvedState.lookupY(worldX, worldY, worldZ);
        IrisDimensionCarvingEntry root = resolveBoundRootEntry(engine, worldY, data, resolvedState);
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
        IrisData data = resolvedState.bind(engine);
        return resolveBoundRootEntry(engine, worldY, data, resolvedState);
    }

    public static IrisDimensionCarvingEntry resolveFromRoot(Engine engine, IrisDimensionCarvingEntry rootEntry, int worldX, int worldY, int worldZ) {
        return resolveFromRoot(engine, rootEntry, worldX, worldY, worldZ, threadState(engine));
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

    private static IrisDimensionCarvingEntry resolveBoundRootEntry(Engine engine, int worldY, IrisData data, State resolvedState) {
        int slot = resolvedState.rootSlot(worldY);
        if (slot >= 0) {
            return resolvedState.roots[slot];
        }

        return selectBoundRootEntry(engine.getDimension(), worldY, data, resolvedState);
    }

    private static IrisDimensionCarvingEntry selectBoundRootEntry(IrisDimension dimension, int worldY, IrisData data, State resolvedState) {
        List<IrisDimensionCarvingEntry> entries = dimension.getCarving();
        if (entries == null || entries.isEmpty()) {
            resolvedState.rememberRoot(worldY, null);
            return null;
        }

        IrisDimensionCarvingEntry resolved = null;
        for (IrisDimensionCarvingEntry entry : entries) {
            if (!isRootCandidate(data, entry, worldY, resolvedState)) {
                continue;
            }

            resolved = entry;
        }

        resolvedState.rememberRoot(worldY, resolved);
        return resolved;
    }

    private static IrisDimensionCarvingEntry resolveBoundFromRoot(Engine engine, IrisDimensionCarvingEntry rootEntry, int worldX, int worldY, int worldZ, IrisData data, State resolvedState) {
        if (rootEntry == null) {
            return null;
        }

        IrisBiome rootBiome = resolveBoundEntryBiome(data, rootEntry, resolvedState);
        if (rootBiome == null) {
            return null;
        }

        int remainingDepth = clampDepth(rootEntry.getChildRecursionDepth());
        if (remainingDepth <= 0 || terminal(engine, data, rootEntry, rootBiome, resolvedState)) {
            return rootEntry;
        }

        ColumnResolutions columns = resolvedState.columns;
        int slot = ((worldX & 31) << 5) | (worldZ & 31);
        long coordinate = ((long) worldX << 32) | (worldZ & 0xffffffffL);
        if (columns != null && columns.roots[slot] == rootEntry && columns.coordinates[slot] == coordinate && columns.worldYs[slot] == worldY) {
            return columns.entries[slot];
        }

        IrisDimensionCarvingEntry current = rootEntry;
        int depth = remainingDepth;
        boolean cacheable = true;
        while (depth > 0) {
            cacheable &= fixedChildStyle(current);
            IrisDimensionCarvingEntry selected = selectChild(engine, data, current, worldX, worldZ, resolvedState);
            if (selected == null || selected == current || selected.getWorldYRange() != null
                    && !selected.getWorldYRange().contains(worldY)) {
                break;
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
                columns = new ColumnResolutions();
                resolvedState.columns = columns;
            }
            columns.coordinates[slot] = coordinate;
            columns.worldYs[slot] = worldY;
            columns.entries[slot] = current;
            columns.roots[slot] = rootEntry;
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
            selectionPlan = buildSelectionPlan(data, parent, parentBiome, resolveEntryIndex(engine, state), state);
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

    private static Map<String, IrisDimensionCarvingEntry> resolveEntryIndex(Engine engine, State state) {
        if (state.entryIndex == null) {
            state.entryIndex = engine.getDimension().getCarvingEntryIndex();
        }

        return state.entryIndex;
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

    public static final class Snapshot {
        private final Engine engine;
        private final State state = new State();
        private final IrisDimension dimension;
        private final IrisData data;

        private Snapshot(Engine engine) {
            this.engine = engine;
            this.dimension = engine.getDimension();
            this.data = engine.getData();
            state.entryIndex = dimension.getCarvingEntryIndex();
            state.ceiling = CarvingCeiling.create(engine, dimension);
        }

        public IrisBiome resolveBiome(int worldX, int worldY, int worldZ) {
            worldY = state.lookupY(worldX, worldY, worldZ);
            int slot = state.rootSlot(worldY);
            IrisDimensionCarvingEntry root = slot >= 0
                    ? state.roots[slot]
                    : selectBoundRootEntry(dimension, worldY, data, state);
            if (root == null) {
                return null;
            }
            IrisDimensionCarvingEntry resolved = resolveBoundFromRoot(engine, root, worldX, worldY, worldZ, data, state);
            return resolved == null ? null : resolveBoundEntryBiome(data, resolved, state);
        }
    }

    public static final class State {
        private static final int ROOT_SLOTS = 512;

        private int[] rootWorldYs;
        private IrisDimensionCarvingEntry[] roots;
        private boolean[] rootsKnown;
        private final Map<IrisDimensionCarvingEntry, IrisRaritySelection<CarvingChoice>> selectionPlans = new IdentityHashMap<>();
        private final Map<IrisDimensionCarvingEntry, IrisBiome> biomeCache = new IdentityHashMap<>();
        private WeakReference<Engine> engineIdentity;
        private WeakReference<IrisDimension> dimensionIdentity;
        private WeakReference<IrisData> dataIdentity;
        private Map<String, IrisDimensionCarvingEntry> entryIndex;
        private Long childSeed;
        private ColumnResolutions columns;
        private CarvingCeiling ceiling;

        public CarvingCeiling ceiling(Engine engine) {
            bind(engine);
            return ceiling;
        }

        private int lookupY(int x, int y, int z) {
            return ceiling == null ? y : ceiling.lookupY(x, y, z);
        }

        private IrisData bind(Engine engine) {
            IrisDimension dimension = engine.getDimension();
            IrisData data = engine.getData();
            if (references(engineIdentity, engine)
                    && references(dimensionIdentity, dimension)
                    && references(dataIdentity, data)) {
                return data;
            }
            engineIdentity = new WeakReference<>(engine);
            dimensionIdentity = new WeakReference<>(dimension);
            dataIdentity = new WeakReference<>(data);
            if (rootsKnown != null) {
                Arrays.fill(rootsKnown, false);
                Arrays.fill(roots, null);
            }
            selectionPlans.clear();
            biomeCache.clear();
            entryIndex = null;
            childSeed = null;
            columns = null;
            ceiling = CarvingCeiling.create(engine, dimension);
            return data;
        }

        private int rootSlot(int worldY) {
            int slot = worldY & (ROOT_SLOTS - 1);
            return rootsKnown != null && rootsKnown[slot] && rootWorldYs[slot] == worldY ? slot : -1;
        }

        private void rememberRoot(int worldY, IrisDimensionCarvingEntry root) {
            if (rootsKnown == null) {
                rootWorldYs = new int[ROOT_SLOTS];
                roots = new IrisDimensionCarvingEntry[ROOT_SLOTS];
                rootsKnown = new boolean[ROOT_SLOTS];
            }
            int slot = worldY & (ROOT_SLOTS - 1);
            rootWorldYs[slot] = worldY;
            roots[slot] = root;
            rootsKnown[slot] = true;
        }

        private static boolean references(WeakReference<?> identity, Object value) {
            return identity != null && identity.get() == value;
        }
    }

    private static final class ColumnResolutions {
        private final long[] coordinates = new long[1024];
        private final int[] worldYs = new int[1024];
        private final IrisDimensionCarvingEntry[] roots = new IrisDimensionCarvingEntry[1024];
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
