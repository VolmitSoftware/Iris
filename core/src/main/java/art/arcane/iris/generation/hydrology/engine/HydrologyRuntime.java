package art.arcane.iris.generation.hydrology.engine;

import art.arcane.iris.generation.concurrent.GenerationWait;
import art.arcane.iris.generation.runtime.GenerationMeter;
import art.arcane.iris.generation.runtime.ThreadSlots;
import art.arcane.iris.generation.runtime.HydrologyPlanException;
import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.iris.generation.cache.HeapBytes;
import art.arcane.iris.generation.concurrent.MultiBurst;
import art.arcane.iris.generation.hydrology.config.IrisHydrology;
import art.arcane.iris.generation.hydrology.config.IrisHydrologyPolicy;
import art.arcane.iris.generation.hydrology.plan.HydrologyPlanCache;
import art.arcane.iris.generation.hydrology.plan.HydrologyPlanStore;
import art.arcane.iris.generation.hydrology.plan.HydrologySettings;
import art.arcane.iris.generation.hydrology.plan.IndexedWindow;
import art.arcane.iris.generation.hydrology.plan.RegionKey;
import art.arcane.iris.generation.hydrology.plan.RegionPlan;
import art.arcane.iris.generation.hydrology.plan.WindowComputation;
import art.arcane.iris.generation.hydrology.plan.WindowKey;
import art.arcane.iris.generation.hydrology.plan.WindowPlanner;
import art.arcane.iris.generation.hydrology.query.HydrologyFeatureQuery;
import art.arcane.iris.generation.hydrology.query.HydrologyFeatureRef;
import art.arcane.iris.generation.hydrology.query.HydrologyFeatureType;
import art.arcane.iris.generation.hydrology.query.HydrologySearchTimeoutException;
import art.arcane.iris.generation.hydrology.raster.ChannelFluids;
import art.arcane.iris.generation.hydrology.raster.ChunkRasterizer;
import art.arcane.iris.generation.hydrology.raster.ChunkWaterRaster;
import art.arcane.iris.generation.hydrology.raster.NaturalHeights;
import art.arcane.iris.generation.hydrology.raster.SeamRivers;
import art.arcane.iris.generation.hydrology.underground.CavePolicies;
import art.arcane.iris.generation.hydrology.underground.WaterCave;
import art.arcane.iris.generation.hydrology.water.HydrologyTier;
import art.arcane.iris.generation.hydrology.water.Pond;
import art.arcane.iris.generation.hydrology.water.Reach;
import art.arcane.iris.generation.context.IrisContext;
import art.arcane.iris.generation.land.LandRuntime;
import art.arcane.iris.generation.memory.CacheMeter;
import art.arcane.iris.generation.memory.ChunksInFlight;
import art.arcane.iris.generation.memory.MemoryBudget;
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.generation.runtime.EnginePlatformHooks;
import art.arcane.iris.generation.runtime.IrisComplex;
import art.arcane.iris.generation.runtime.IrisEngine;
import art.arcane.iris.generation.runtime.PreparedHydrologyCacheIdentity;
import art.arcane.iris.generation.stream.ProvisionalSampling;
import art.arcane.iris.generation.terrain.IrisDimension;
import art.arcane.iris.spi.IrisLogging;
import art.arcane.iris.world.IrisWorld;

import java.io.File;
import java.io.UncheckedIOException;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.BiFunction;
import java.util.function.BooleanSupplier;
import java.util.function.Function;
import java.util.function.LongSupplier;
import java.util.function.Predicate;
import java.util.function.Supplier;

public final class HydrologyRuntime {
    private static final int KEEP_SCOPES = 2;
    private static final int CHUNKS_PER_WINDOW = WindowKey.SIZE >> 4;
    public static final int MAX_PREGENERATION_REGIONS = 4096;
    private static final int MAX_PREVIEW_REQUESTS = 64;
    private static final int PREFETCH_CAPACITY = 16;
    public static final Duration FEATURE_SEARCH_TIMEOUT = Duration.ofSeconds(30L);
    private static final HydrologyRuntime DISABLED = new HydrologyRuntime();

    private final HydrologySettings settings;
    private final HydrologyPlanCache cache;
    private final ChunkRasterizer rasterizer;
    private final ChannelFluids channelFluids;
    private final NaturalHeights naturalHeight;
    private final BooleanSupplier mainThread;
    private final RasterMemory rasters;
    private final MemoryBudget budget;
    private final ThreadSlots<ThreadRasters> last;
    private final Set<Long> queued;
    private final ConcurrentHashMap<Long, CompletableFuture<ChunkWaterRaster>> building;
    private final RasterFailures failures;
    private final RasterFailures windowPreviewFailures;
    private final RasterFailures regionPreviewFailures;
    private final Set<Object> previews;
    private final LinkedHashMap<WindowKey, WindowPrefetch> prefetches;
    private final Map<Object, PregenArea> pregenAreas;
    private final HydrologyBinding binding;
    private final Function<PreparedHydrologyCacheIdentity, HydrologyPlanStore> stores;
    private final CavePolicies cavePolicies;
    private final BiFunction<WindowKey, List<RegionPlan>, WindowComputation> outliner;
    private final AtomicLong rasterRevision = new AtomicLong();
    private volatile PreparedHydrologyCacheIdentity storeIdentity;
    private boolean storeOpen;
    private volatile boolean closed;

    private HydrologyRuntime() {
        this.settings = null;
        this.cache = null;
        this.rasterizer = null;
        this.channelFluids = null;
        this.naturalHeight = null;
        this.mainThread = null;
        this.rasters = null;
        this.budget = null;
        this.last = null;
        this.queued = null;
        this.building = null;
        this.failures = null;
        this.windowPreviewFailures = null;
        this.regionPreviewFailures = null;
        this.previews = null;
        this.prefetches = null;
        this.pregenAreas = null;
        this.binding = HydrologyBinding.UNBOUND;
        this.stores = identity -> null;
        this.cavePolicies = null;
        this.outliner = null;
    }

    /** @param outliner plans the window for {@link #outline} */
    public HydrologyRuntime(HydrologySettings settings, HydrologyPlanCache cache, BiFunction<WindowKey, List<RegionPlan>, WindowComputation> outliner,
                            NaturalHeights naturalHeight, BooleanSupplier mainThread, LongSupplier ticker, MemoryBudget budget) {
        this(settings, cache, outliner, naturalHeight, ChannelFluids.TIER, mainThread, ticker, HydrologyBinding.UNBOUND, identity -> null,
                CavePolicies.none(settings), budget);
    }

    private HydrologyRuntime(HydrologySettings settings, HydrologyPlanCache cache, BiFunction<WindowKey, List<RegionPlan>, WindowComputation> outliner,
                             NaturalHeights naturalHeight, ChannelFluids channelFluids, BooleanSupplier mainThread, LongSupplier ticker, HydrologyBinding binding,
                             Function<PreparedHydrologyCacheIdentity, HydrologyPlanStore> stores, CavePolicies cavePolicies,
                             MemoryBudget budget) {
        this.settings = Objects.requireNonNull(settings, "settings");
        this.cache = Objects.requireNonNull(cache, "cache");
        this.channelFluids = Objects.requireNonNull(channelFluids, "channelFluids");
        this.rasterizer = new ChunkRasterizer(settings, channelFluids);
        this.naturalHeight = Objects.requireNonNull(naturalHeight, "naturalHeight");
        this.mainThread = Objects.requireNonNull(mainThread, "mainThread");
        this.rasters = new RasterMemory();
        this.budget = Objects.requireNonNull(budget, "budget");
        budget.register(rasters);
        this.last = new ThreadSlots<>(ThreadRasters::new);
        this.queued = ConcurrentHashMap.newKeySet();
        this.building = new ConcurrentHashMap<>();
        this.failures = new RasterFailures(ticker);
        this.windowPreviewFailures = new RasterFailures(ticker);
        this.regionPreviewFailures = new RasterFailures(ticker);
        this.previews = new HashSet<>();
        this.prefetches = new LinkedHashMap<>(PREFETCH_CAPACITY * 2, 0.75f, true);
        this.pregenAreas = new HashMap<>();
        this.binding = Objects.requireNonNull(binding, "binding");
        this.stores = Objects.requireNonNull(stores, "stores");
        this.cavePolicies = Objects.requireNonNull(cavePolicies, "cavePolicies");
        this.outliner = Objects.requireNonNull(outliner, "outliner");
    }

    public static HydrologyRuntime create(Engine engine, IrisComplex complex) {
        IrisDimension dimension = engine.getDimension();
        IrisHydrology config = dimension.getHydrology();
        if (config == null || !config.isEnabled()) {
            return DISABLED;
        }
        Objects.requireNonNull(complex, "Hydrology needs the engine's terrain complex");
        HydrologySettings settings = HydrologySettings.compile(config, engine.getSeedManager().getBodies(), dimension.getFluidHeight(), 0,
                engine.getHeight());
        requireBiomeFluids(dimension.getReachableBiomes(engine), settings);
        CavePolicies cavePolicies = CavePolicies.compile(settings, dimension, dimension.getAllRegions(engine),
                CavePolicies.caveBiomes(dimension, engine), engine.getData());
        if (settings.density() == 0D) {
            return DISABLED;
        }
        HydrologyBinding binding = binding(engine, complex);
        IrisHydrologyTerrainSource source = new IrisHydrologyTerrainSource(complex, dimension, settings, MultiBurst.hydrology,
                MultiBurst.hydrology.parallelism(), binding, PackCavePassages.of(engine, settings.underground().passages()));
        LandRuntime land = complex.getLand();
        HydrologyPlanners planners = HydrologyPlanners.create(settings, land == null ? source : new LandTerrainSource(source, land.plan(), settings));
        EnginePlatformHooks hooks = engine.getPlatformHooks();
        BooleanSupplier mainThread = hooks::isMainThread;
        HydrologyPlanCache cache = HydrologyPlanCache.create(settings, planners.regions(), planners.windows(), MultiBurst.hydrology, mainThread);
        String dimensionKey = dimension.getLoadKey();
        IrisWorld world = engine.getWorld();
        return new HydrologyRuntime(settings, cache, planners.windows()::compute, source::naturalSurface, source, mainThread, System::nanoTime, binding,
                identity -> store(world, dimensionKey, settings, identity), cavePolicies, MemoryBudget.get());
    }

    private static void requireBiomeFluids(Collection<IrisBiome> biomes, HydrologySettings settings) {
        for (IrisBiome biome : biomes) {
            IrisHydrologyPolicy policy = biome.getHydrologyPolicy();
            if (policy != null && policy.getFluid() != null) {
                settings.requireFillingFluid(policy.getFluid(), "biome '" + biome.getLoadKey() + "' hydrologyPolicy.fluid");
            }
        }
    }

    /** What the hydrology policies ask of the caves. Null while hydrology is off. */
    public CavePolicies cavePolicies() {
        return cavePolicies;
    }

    public void persistUnder(PreparedHydrologyCacheIdentity identity) {
        Objects.requireNonNull(identity, "identity");
        if (cache != null) {
            storeIdentity = identity;
        }
    }

    public synchronized void openPlanStore() {
        if (cache == null || closed || storeOpen || !settings.persist()) {
            return;
        }
        HydrologyPlanStore store = stores.apply(storeIdentity);
        if (store != null) {
            cache.attachStore(store);
            storeOpen = true;
        }
    }

    public synchronized void closePlanStore() {
        if (cache == null || !storeOpen) {
            return;
        }
        cache.detachStore();
        storeOpen = false;
    }

    public boolean enabled() {
        return cache != null;
    }

    public HydrologySettings settings() {
        return settings;
    }

    public long previewRevision() {
        return cache == null ? 0L : cache.readyRevision() + rasterRevision.get();
    }

    public PreviewScope preview() {
        return new PreviewScope(cache == null ? null : last.get());
    }

    /**
     * Shows this thread an outline of the water around a block until the scope is closed, for a guess that can not wait for the
     * water itself: one window is planned instead of nine, and only the regions whose rivers cross it. Everything
     * {@link #raster} answers from it is marked as provisional, so that no shared cache keeps it.
     */
    public OutlineScope outline(int blockX, int blockZ) {
        if (cache == null) {
            return () -> {
            };
        }
        if (mainThread.getAsBoolean()) {
            throw new IllegalStateException("An outline of the water was requested on the main thread.");
        }
        requireOpen();
        WindowKey key = WindowKey.containing(blockX, blockZ);
        List<CompletableFuture<RegionPlan>> near = new ArrayList<>();
        for (RegionKey region : WindowPlanner.regions(key)) {
            near.add(cache.demandRegion(region));
        }
        Map<RegionKey, RegionPlan> regions = new HashMap<>();
        for (CompletableFuture<RegionPlan> plan : near) {
            RegionPlan region = cache.awaitPlan(plan);
            regions.put(region.key(), region);
        }
        List<RegionPlan> all = new ArrayList<>();
        for (RegionKey region : WindowPlanner.lakeRegions(key)) {
            all.add(regions.getOrDefault(region, OutlinedWater.dry(region)));
        }
        WindowComputation window;
        try (HydrologyBinding.Scope ignored = binding.open()) {
            window = outliner.apply(key, all);
        }
        ThreadRasters slot = last.get();
        OutlinedWater previous = slot.outline;
        slot.outline = new OutlinedWater(window, regions, rasterizer, naturalHeight, binding);
        return () -> slot.outline = previous;
    }

    public ChunkWaterRaster raster(int chunkX, int chunkZ) {
        if (cache == null) {
            return ChunkWaterRaster.EMPTY;
        }
        ThreadRasters slot = last.get();
        if (slot.preview) {
            return rasterPreview(chunkX, chunkZ);
        }
        if (mainThread.getAsBoolean()) {
            return rasterSnapshot(chunkX, chunkZ);
        }
        requireOpen();
        if (slot.outline != null) {
            ProvisionalSampling.mark();
            return slot.outline.raster(chunkX, chunkZ);
        }
        long key = key(chunkX, chunkZ);
        ChunkWaterRaster known = remembered(key, slot);
        return known != null ? known : build(chunkX, chunkZ, key, slot);
    }

    public ChunkWaterRaster rasterSnapshot(int chunkX, int chunkZ) {
        if (cache == null) {
            return ChunkWaterRaster.EMPTY;
        }
        if (closed) {
            return ChunkWaterRaster.PROVISIONAL;
        }
        long key = key(chunkX, chunkZ);
        ChunkWaterRaster known = remembered(key, last.get());
        if (known == null) {
            ChunkWaterRaster landed = queue(chunkX, chunkZ, key, false);
            return landed == null ? ChunkWaterRaster.PROVISIONAL : landed;
        }
        return known;
    }

    public ChunkWaterRaster rasterPreview(int chunkX, int chunkZ) {
        if (cache == null) {
            return ChunkWaterRaster.EMPTY;
        }
        if (closed) {
            return ChunkWaterRaster.PROVISIONAL;
        }
        long key = key(chunkX, chunkZ);
        ChunkWaterRaster known = remembered(key, last.get());
        if (known == null) {
            ChunkWaterRaster landed = queue(chunkX, chunkZ, key, true);
            return landed == null ? ChunkWaterRaster.PROVISIONAL : landed;
        }
        return known;
    }

    public HydrologyPlanPreview planPreview(int minBlockX, int minBlockZ, int maxBlockX, int maxBlockZ) {
        if (cache == null) {
            return HydrologyPlanPreview.EMPTY;
        }
        if (closed) {
            return HydrologyPlanPreview.PENDING;
        }
        WindowKey min = WindowKey.containing(minBlockX, minBlockZ);
        WindowKey max = WindowKey.containing(maxBlockX, maxBlockZ);
        boolean complete = true;
        List<IndexedWindow> windows = new ArrayList<>();
        for (int wz = min.wz() - 1; wz <= max.wz() + 1; wz++) {
            for (int wx = min.wx() - 1; wx <= max.wx() + 1; wx++) {
                WindowKey window = new WindowKey(wx, wz);
                Optional<IndexedWindow> plan = cache.windowIfReady(window);
                if (plan.isPresent()) {
                    windows.add(plan.get());
                } else {
                    complete = false;
                    requestPreview(window, windowPreviewFailures, key(wx, wz), "window " + wx + "," + wz, () -> cache.previewWindow(window));
                }
            }
        }
        List<Reach> reaches = new ArrayList<>();
        List<Pond> ponds = new ArrayList<>();
        List<WaterCave> caves = new ArrayList<>();
        for (IndexedWindow window : SeamRivers.join(windows, settings.seaLevel(), minBlockX, minBlockZ, maxBlockX, maxBlockZ)) {
            reaches.addAll(window.plan().reaches());
            ponds.addAll(window.plan().ponds());
            caves.addAll(window.plan().caves());
        }
        Map<Long, Pond> lakes = new LinkedHashMap<>();
        for (RegionKey region : RegionKey.lakeOwners(minBlockX, minBlockZ, maxBlockX, maxBlockZ)) {
            Optional<RegionPlan> plan = cache.regionIfReady(region);
            if (plan.isPresent()) {
                for (Pond lake : plan.get().lakes()) {
                    lakes.putIfAbsent(lake.id(), lake);
                }
            } else {
                complete = false;
                requestPreview(region, regionPreviewFailures, key(region.rx(), region.rz()), "region " + region.rx() + "," + region.rz(),
                        () -> cache.previewRegion(region));
            }
        }
        return new HydrologyPlanPreview(reaches, ponds, List.copyOf(lakes.values()), caves, complete);
    }

    public ChunkWaterRaster rasterAt(int blockX, int blockZ) {
        return raster(blockX >> 4, blockZ >> 4);
    }

    public CompletableFuture<Void> prepareWindowsAround(int minChunkX, int minChunkZ, int maxChunkX, int maxChunkZ, int rings) {
        if (cache == null) {
            return CompletableFuture.completedFuture(null);
        }
        return cache.prepareWindowsAround(minChunkX, minChunkZ, maxChunkX, maxChunkZ, rings);
    }

    public HydrologyPregeneration openPregeneration() {
        return new HydrologyPregeneration(this);
    }

    List<CompletableFuture<Void>> preparePregeneration(Object epoch, List<long[]> regionOrder) {
        Objects.requireNonNull(epoch, "epoch");
        Objects.requireNonNull(regionOrder, "regionOrder");
        if (regionOrder.size() > MAX_PREGENERATION_REGIONS) {
            throw new IllegalArgumentException("Pregeneration lists " + regionOrder.size() + " regions; hydrology prepares at most "
                    + MAX_PREGENERATION_REGIONS);
        }
        if (cache == null) {
            return List.of();
        }
        int count = regionOrder.size();
        int[] chunkXs = new int[count];
        int[] chunkZs = new int[count];
        for (int index = 0; index < count; index++) {
            long[] region = regionOrder.get(index);
            if (region == null || region.length != 2) {
                throw new IllegalArgumentException("Pregeneration region " + index + " must be {regionX, regionZ}");
            }
            chunkXs[index] = Math.toIntExact(Math.multiplyExact(region[0], CHUNKS_PER_WINDOW));
            chunkZs[index] = Math.toIntExact(Math.multiplyExact(region[1], CHUNKS_PER_WINDOW));
        }
        List<CompletableFuture<Void>> prepared = new ArrayList<>(Collections.nCopies(count, null));
        for (int index = count - 1; index >= 0; index--) {
            prepared.set(index, cache.prepareWindowsAround(chunkXs[index], chunkZs[index], chunkXs[index] + CHUNKS_PER_WINDOW - 1,
                    chunkZs[index] + CHUNKS_PER_WINDOW - 1, 1, epoch));
        }
        return prepared;
    }

    CompletableFuture<Void> demandPregeneration(Object epoch, int regionX, int regionZ, int rings) {
        if (cache == null) {
            return CompletableFuture.completedFuture(null);
        }
        int chunkX = Math.multiplyExact(regionX, CHUNKS_PER_WINDOW);
        int chunkZ = Math.multiplyExact(regionZ, CHUNKS_PER_WINDOW);
        return cache.demandWindowsAround(chunkX, chunkZ, chunkX + CHUNKS_PER_WINDOW - 1, chunkZ + CHUNKS_PER_WINDOW - 1, rings, epoch);
    }

    void boundPregeneration(Object epoch, int minRegionX, int minRegionZ, int maxRegionX, int maxRegionZ) {
        Objects.requireNonNull(epoch, "epoch");
        if (maxRegionX < minRegionX || maxRegionZ < minRegionZ) {
            throw new IllegalArgumentException("Invalid pregeneration bounds " + minRegionX + "," + minRegionZ + " to " + maxRegionX + ","
                    + maxRegionZ);
        }
        if (cache == null) {
            return;
        }
        synchronized (prefetches) {
            pregenAreas.put(epoch, new PregenArea(minRegionX - 1, minRegionZ - 1, maxRegionX + 1, maxRegionZ + 1));
            prefetches.clear();
        }
    }

    void cancelPregeneration(Object epoch) {
        if (cache != null) {
            synchronized (prefetches) {
                if (pregenAreas.remove(epoch) != null) {
                    prefetches.clear();
                }
            }
            cache.cancel(epoch);
        }
    }

    public Optional<HydrologyFeatureRef> nearestFeature(int blockX, int blockZ, HydrologyFeatureQuery query, int radius,
                                                        Predicate<HydrologyFeatureRef> eligible, BooleanSupplier running)
            throws HydrologySearchTimeoutException {
        Objects.requireNonNull(query, "query");
        Objects.requireNonNull(eligible, "eligible");
        Objects.requireNonNull(running, "running");
        if (radius < 0) {
            throw new IllegalArgumentException("Hydrology feature search radius must not be negative, got " + radius);
        }
        if (cache == null) {
            return Optional.empty();
        }
        if (mainThread.getAsBoolean()) {
            throw new IllegalStateException("Hydrology feature search was requested on the main thread.");
        }
        requireOpen();
        return new HydrologyFeatureSearch(settings, cache, blockX, blockZ, query, eligible, radius).nearest(FEATURE_SEARCH_TIMEOUT, running);
    }

    public Optional<String> unavailable(HydrologyFeatureType type) {
        Objects.requireNonNull(type, "type");
        if (settings == null) {
            return Optional.of(HydrologyFeatureSearch.OFF);
        }
        return HydrologyFeatureSearch.disabledReason(settings, type);
    }

    public HydrologyFeatureType channelType(HydrologyTier tier) {
        Objects.requireNonNull(tier, "tier");
        if (settings == null) {
            throw new IllegalStateException("Hydrology is disabled, so it has no channel tiers.");
        }
        return HydrologyFeatureSearch.channelType(settings, tier);
    }

    /** The water caves within some blocks of the chunk. */
    public List<WaterCave> waterCaves(int chunkX, int chunkZ, int around) {
        if (cache == null || !settings.underground().grottos().enabled()) {
            return List.of();
        }
        if (mainThread.getAsBoolean()) {
            throw new IllegalStateException("Hydrology water caves were requested on the main thread.");
        }
        requireOpen();
        int minX = chunkX << 4;
        int minZ = chunkZ << 4;
        List<WaterCave> touching = new ArrayList<>(0);
        for (CompletableFuture<IndexedWindow> window : plans(neighbourhood(chunkX, chunkZ), List.of(), PlanMode.DEMAND).windowFutures()) {
            for (WaterCave cave : cache.awaitPlan(window).plan().caves()) {
                if (cave.touches(minX - around, minZ - around, minX + 15 + around, minZ + 15 + around)) {
                    touching.add(cave);
                }
            }
        }
        return touching;
    }

    public Set<HydrologyFeatureType> standingWaterTypes(int chunkX, int chunkZ, long featureId) {
        if (cache == null) {
            throw new IllegalStateException("Hydrology is disabled, so it has no standing water.");
        }
        if (mainThread.getAsBoolean()) {
            throw new IllegalStateException("Hydrology standing water was requested on the main thread.");
        }
        requireOpen();
        PlanSet plans = plans(neighbourhood(chunkX, chunkZ), ChunkRasterizer.lakeRegions(chunkX, chunkZ), PlanMode.DEMAND);
        for (CompletableFuture<IndexedWindow> window : plans.windowFutures()) {
            for (Pond pond : cache.awaitPlan(window).plan().ponds()) {
                if (pond.id() == featureId) {
                    return HydrologyFeatureSearch.standingTypes(pond);
                }
            }
        }
        for (CompletableFuture<RegionPlan> region : plans.lakeFutures()) {
            for (Pond lake : cache.awaitPlan(region).lakes()) {
                if (lake.id() == featureId) {
                    return HydrologyFeatureSearch.standingTypes(lake);
                }
            }
        }
        for (CompletableFuture<IndexedWindow> window : plans.windowFutures()) {
            for (Pond pond : cache.awaitPlan(window).plan().onward().ponds()) {
                if (pond.id() == featureId) {
                    return HydrologyFeatureSearch.standingTypes(pond);
                }
            }
        }
        throw new IllegalStateException("Chunk " + chunkX + "," + chunkZ + " holds standing water " + featureId
                + " that none of its hydrology plans define.");
    }

    public String channelFluid(int chunkX, int chunkZ, long reachId) {
        if (cache == null) {
            throw new IllegalStateException("Hydrology is disabled, so it has no channels.");
        }
        if (mainThread.getAsBoolean()) {
            throw new IllegalStateException("Hydrology channel fluid was requested on the main thread.");
        }
        requireOpen();
        List<CompletableFuture<IndexedWindow>> windows = plans(neighbourhood(chunkX, chunkZ), List.of(), PlanMode.DEMAND).windowFutures();
        for (CompletableFuture<IndexedWindow> window : windows) {
            for (Reach reach : cache.awaitPlan(window).plan().reaches()) {
                if (reach.id() == reachId) {
                    return channelFluids.reachFluid(reach);
                }
            }
        }
        for (CompletableFuture<IndexedWindow> window : windows) {
            Reach onward = cache.awaitPlan(window).plan().onward().reach(reachId);
            if (onward != null) {
                return channelFluids.reachFluid(onward);
            }
        }
        throw new IllegalStateException("Chunk " + chunkX + "," + chunkZ + " holds channel water " + reachId
                + " that none of its hydrology plans define.");
    }

    public synchronized void close() {
        if (cache == null) {
            return;
        }
        closed = true;
        cache.close();
        rasters.clear();
        budget.unregister(rasters);
        synchronized (prefetches) {
            prefetches.clear();
        }
    }

    private static HydrologyBinding binding(Engine engine, IrisComplex complex) {
        if (!(engine instanceof IrisEngine iris)) {
            return HydrologyBinding.UNBOUND;
        }
        return () -> {
            if (iris.getComplex() == complex) {
                return HydrologyBinding.NO_SCOPE;
            }
            IrisEngine.GenerationRuntimeScope runtime = iris.openOwningGenerationRuntimeScope(complex);
            if (runtime == null) {
                return HydrologyBinding.NO_SCOPE;
            }
            IrisContext.Scope context;
            try {
                context = IrisContext.open(iris, iris.getGenerationSessionId(), null);
            } catch (RuntimeException | Error failure) {
                runtime.close();
                throw failure;
            }
            return () -> {
                try {
                    context.close();
                } finally {
                    runtime.close();
                }
            };
        };
    }

    private static HydrologyPlanStore store(IrisWorld world, String dimension, HydrologySettings settings,
                                            PreparedHydrologyCacheIdentity identity) {
        String name = world == null ? "unknown" : world.name();
        File folder = world == null ? null : world.worldFolder();
        if (identity == null || folder == null) {
            IrisLogging.warnOnce("hydrology-plans-in-memory:" + name + ":" + dimension,
                    "Hydrology plans for world %s (%s) stay in memory and are planned again after a restart: %s", name, dimension,
                    folder == null ? "the world has no folder" : "its generation inputs have no stable fingerprint");
            return null;
        }
        Path root = folder.toPath().resolve("iris").resolve("hydrology").resolve(dimension);
        try {
            return new HydrologyPlanStore(root, identity.planScope(settings.seed(), settings.fingerprint()), KEEP_SCOPES, settings);
        } catch (UncheckedIOException failure) {
            IrisLogging.reportError("Hydrology plans for world " + name + " (" + dimension + ") cannot be saved in " + root
                    + "; they stay in memory.", failure);
            return null;
        }
    }

    private ChunkWaterRaster build(int chunkX, int chunkZ, long key, ThreadRasters slot) {
        CompletableFuture<ChunkWaterRaster> claim = new CompletableFuture<>();
        CompletableFuture<ChunkWaterRaster> running = building.putIfAbsent(key, claim);
        if (running != null) {
            buildBeside(chunkX, chunkZ, slot, running);
            ChunkWaterRaster built = built(running);
            slot.remember(key, built);
            return built;
        }
        return build(chunkX, chunkZ, key, slot, claim);
    }

    /**
     * Builds rasters that are missing around one while another thread builds that. Threads that generate side by side ask for
     * the same ones, so the time is not spent waiting. Only rasters that take the same plans: others could take long to plan.
     */
    private void buildBeside(int chunkX, int chunkZ, ThreadRasters slot, CompletableFuture<ChunkWaterRaster> running) {
        WindowKey window = WindowKey.containing(chunkX << 4, chunkZ << 4);
        List<RegionKey> lakes = ChunkRasterizer.lakeRegions(chunkX, chunkZ);
        for (int step = 0; step < 9 && !running.isDone(); step++) {
            int besideX = chunkX + step / 3 - 1;
            int besideZ = chunkZ + step % 3 - 1;
            long key = key(besideX, besideZ);
            if (rasters.holds(key) || !window.equals(WindowKey.containing(besideX << 4, besideZ << 4))
                    || !lakes.equals(ChunkRasterizer.lakeRegions(besideX, besideZ))) {
                continue;
            }
            CompletableFuture<ChunkWaterRaster> claim = new CompletableFuture<>();
            if (building.putIfAbsent(key, claim) == null) {
                try {
                    build(besideX, besideZ, key, slot, claim);
                } catch (RuntimeException ignored) {
                    // It fails again where it is asked for.
                }
            }
        }
    }

    private ChunkWaterRaster build(int chunkX, int chunkZ, long key, ThreadRasters slot, CompletableFuture<ChunkWaterRaster> claim) {
        try {
            ChunkWaterRaster known = remembered(key, slot);
            ChunkWaterRaster raster = known != null ? known : remember(key, timed(() -> planned(chunkX, chunkZ, key)));
            claim.complete(raster);
            return raster;
        } catch (RuntimeException | Error failure) {
            claim.completeExceptionally(failure);
            throw failure;
        } finally {
            building.remove(key, claim);
        }
    }

    private static ChunkWaterRaster built(CompletableFuture<ChunkWaterRaster> running) {
        try {
            GenerationWait.beforeJoin(running);
            return running.join();
        } catch (CompletionException failure) {
            if (failure.getCause() instanceof RuntimeException cause) {
                throw cause;
            }
            if (failure.getCause() instanceof Error cause) {
                throw cause;
            }
            throw failure;
        }
    }

    private ChunkWaterRaster planned(int chunkX, int chunkZ, long chunk) {
        try {
            List<WindowKey> windowKeys = neighbourhood(chunkX, chunkZ);
            List<RegionKey> lakeKeys = ChunkRasterizer.lakeRegions(chunkX, chunkZ);
            PlanSet plans = plans(windowKeys, lakeKeys, PlanMode.DEMAND);
            List<IndexedWindow> windows = new ArrayList<>(windowKeys.size());
            for (CompletableFuture<IndexedWindow> window : plans.windowFutures()) {
                windows.add(cache.awaitPlan(window));
            }
            List<RegionPlan> lakes = new ArrayList<>(lakeKeys.size());
            for (CompletableFuture<RegionPlan> lake : plans.lakeFutures()) {
                lakes.add(cache.awaitPlan(lake));
            }
            ChunkWaterRaster raster;
            try (GenerationMeter.Section metered = GenerationMeter.stage(GenerationMeter.Stage.WATER_LEVELS, chunkX, chunkZ);
                 HydrologyBinding.Scope ignored = binding.open()) {
                raster = rasterizer.rasterize(chunkX, chunkZ, naturalHeight, windows, lakes);
            }
            return raster;
        } catch (CancellationException cancelled) {
            throw cancelled;
        } catch (RuntimeException failure) {
            failures.failed(chunk);
            throw new HydrologyPlanException("Hydrology could not build the water raster for chunk " + chunkX + "," + chunkZ + ".", failure);
        }
    }

    private PlanSet plans(List<WindowKey> windowKeys, List<RegionKey> lakeKeys, PlanMode mode) {
        List<CompletableFuture<IndexedWindow>> windows = new ArrayList<>(windowKeys.size());
        for (WindowKey key : windowKeys) {
            windows.add(switch (mode) {
                case DEMAND -> cache.demandWindow(key);
                case PREFETCH -> cache.prefetchWindow(key);
                case PREVIEW -> cache.previewWindow(key);
            });
        }
        List<CompletableFuture<RegionPlan>> lakes = new ArrayList<>(lakeKeys.size());
        for (RegionKey key : lakeKeys) {
            lakes.add(switch (mode) {
                case DEMAND -> cache.demandRegion(key);
                case PREFETCH -> cache.prefetchRegion(key);
                case PREVIEW -> cache.previewRegion(key);
            });
        }
        return new PlanSet(windows, lakes);
    }

    private ChunkWaterRaster queue(int chunkX, int chunkZ, long key, boolean preview) {
        if (failures.backingOff(key) || !queued.add(key)) {
            return null;
        }
        if (preview && !admitPreview(key)) {
            queued.remove(key);
            return null;
        }
        ChunkWaterRaster landed = remembered(key, last.get());
        if (landed != null) {
            finish(key, preview);
            return landed;
        }
        try {
            PlanSet plans = plans(neighbourhood(chunkX, chunkZ), ChunkRasterizer.lakeRegions(chunkX, chunkZ),
                    preview ? PlanMode.PREVIEW : PlanMode.PREFETCH);
            plans.all().whenComplete((ignored, failure) -> {
                if (failure != null || closed) {
                    unqueue(chunkX, chunkZ, key, preview, failure);
                } else {
                    cache.runSpeculative(() -> rasterizeQueued(chunkX, chunkZ, key, preview, plans), () -> finish(key, preview));
                }
            });
        } catch (RuntimeException failure) {
            finish(key, preview);
            throw failure;
        }
        return null;
    }

    private void finish(long key, boolean preview) {
        queued.remove(key);
        if (preview) {
            releasePreview(key);
        }
    }

    private boolean admitPreview(Object key) {
        synchronized (previews) {
            if (previews.size() >= MAX_PREVIEW_REQUESTS || !previews.add(key)) {
                return false;
            }
        }
        return true;
    }

    private void releasePreview(Object key) {
        synchronized (previews) {
            previews.remove(key);
        }
    }

    private void requestPreview(Object key, RasterFailures previewFailures, long failureKey, String what,
                                Supplier<CompletableFuture<?>> request) {
        if (previewFailures.backingOff(failureKey) || !admitPreview(key)) {
            return;
        }
        CompletableFuture<?> planned;
        try {
            planned = request.get();
        } catch (RuntimeException failure) {
            releasePreview(key);
            throw failure;
        }
        planned.whenComplete((ignored, failure) -> {
            try {
                Throwable cause = failure instanceof CompletionException && failure.getCause() != null ? failure.getCause() : failure;
                if (cause != null && !closed && !(cause instanceof CancellationException)) {
                    previewFailures.report(failureKey, "Hydrology could not plan " + what + " for a map preview; it stays provisional for 30 s.",
                            cause);
                }
            } finally {
                releasePreview(key);
            }
        });
    }

    private void unqueue(int chunkX, int chunkZ, long key, boolean preview, Throwable failure) {
        try {
            Throwable cause = failure instanceof CompletionException && failure.getCause() != null ? failure.getCause() : failure;
            if (cause != null && !closed && !(cause instanceof CancellationException)) {
                failures.report(key, "Hydrology could not plan the water raster for chunk " + chunkX + "," + chunkZ
                        + "; its snapshots stay provisional for 30 s.", cause);
            }
        } finally {
            finish(key, preview);
        }
    }

    private void rasterizeQueued(int chunkX, int chunkZ, long key, boolean preview, PlanSet plans) {
        try {
            if (!closed) {
                try (HydrologyBinding.Scope ignored = binding.open()) {
                    remember(key, timed(() -> rasterizer.rasterize(chunkX, chunkZ, naturalHeight, plans.windows(), plans.lakes())));
                }
            }
        } catch (RuntimeException failure) {
            failures.report(key, "Hydrology could not build the queued water raster for chunk " + chunkX + "," + chunkZ
                    + "; its snapshots stay provisional for 30 s.", failure);
        } finally {
            finish(key, preview);
        }
    }

    /** Plans the windows around a chunk that is generated now, since its neighbours come next. Looking at a chunk plans no more than it needs. */
    public void prepareAhead(int chunkX, int chunkZ) {
        if (cache == null || closed || settings.prefetchRings() <= 0) {
            return;
        }
        WindowKey owner = WindowKey.containing(chunkX << 4, chunkZ << 4);
        synchronized (prefetches) {
            long evictions = cache.windowEvictions();
            WindowPrefetch known = prefetches.get(owner);
            if (known != null && !known.prepared().isCompletedExceptionally()
                    && (!known.prepared().isDone() || known.evictions() == evictions)) {
                return;
            }
            CompletableFuture<Void> prepared = prepareAround(chunkX, chunkZ, owner, 1 + settings.prefetchRings());
            prefetches.put(owner, new WindowPrefetch(prepared, evictions));
            if (prefetches.size() > PREFETCH_CAPACITY) {
                prefetches.pollFirstEntry();
            }
        }
    }

    private CompletableFuture<Void> prepareAround(int chunkX, int chunkZ, WindowKey owner, int rings) {
        PregenArea covering = null;
        for (PregenArea area : pregenAreas.values()) {
            if (area.contains(owner)) {
                covering = covering == null ? area : covering.union(area);
            }
        }
        if (covering == null) {
            return cache.prepareWindowsAround(chunkX, chunkZ, chunkX, chunkZ, rings);
        }
        int minX = Math.max(owner.wx() - rings, covering.minX());
        int minZ = Math.max(owner.wz() - rings, covering.minZ());
        int maxX = Math.min(owner.wx() + rings, covering.maxX());
        int maxZ = Math.min(owner.wz() + rings, covering.maxZ());
        return cache.prepareWindowsAround(minX * CHUNKS_PER_WINDOW, minZ * CHUNKS_PER_WINDOW, (maxX + 1) * CHUNKS_PER_WINDOW - 1,
                (maxZ + 1) * CHUNKS_PER_WINDOW - 1, 0);
    }

    private static List<WindowKey> neighbourhood(int chunkX, int chunkZ) {
        WindowKey own = WindowKey.containing(chunkX << 4, chunkZ << 4);
        List<WindowKey> keys = new ArrayList<>(9);
        for (int dz = -1; dz <= 1; dz++) {
            for (int dx = -1; dx <= 1; dx++) {
                keys.add(new WindowKey(own.wx() + dx, own.wz() + dz));
            }
        }
        return keys;
    }

    private ChunkWaterRaster remembered(long key, ThreadRasters slot) {
        ChunkWaterRaster own = slot.get(key);
        if (own != null) {
            return own;
        }
        ChunkWaterRaster raster = rasters.get(key);
        if (raster != null) {
            slot.remember(key, raster);
        }
        return raster;
    }

    private ChunkWaterRaster timed(Supplier<ChunkWaterRaster> build) {
        long started = System.nanoTime();
        ChunkWaterRaster raster = build.get();
        rasters.meter.miss(System.nanoTime() - started);
        return raster;
    }

    private ChunkWaterRaster remember(long key, ChunkWaterRaster raster) {
        if (rasters.put(key, raster)) {
            rasterRevision.incrementAndGet();
        }
        last.get().remember(key, raster);
        return raster;
    }

    private void requireOpen() {
        if (closed) {
            throw new CancellationException("Hydrology runtime is closed.");
        }
    }

    private static long key(int chunkX, int chunkZ) {
        return ((long) chunkX << 32) | (chunkZ & 0xFFFFFFFFL);
    }

    private enum PlanMode {
        DEMAND,
        PREFETCH,
        PREVIEW
    }

    private record PlanSet(List<CompletableFuture<IndexedWindow>> windowFutures, List<CompletableFuture<RegionPlan>> lakeFutures) {
        private CompletableFuture<Void> all() {
            List<CompletableFuture<?>> futures = new ArrayList<>(windowFutures.size() + lakeFutures.size());
            futures.addAll(windowFutures);
            futures.addAll(lakeFutures);
            return CompletableFuture.allOf(futures.toArray(new CompletableFuture<?>[0]));
        }

        private List<IndexedWindow> windows() {
            List<IndexedWindow> windows = new ArrayList<>(windowFutures.size());
            for (CompletableFuture<IndexedWindow> future : windowFutures) {
                windows.add(future.join());
            }
            return windows;
        }

        private List<RegionPlan> lakes() {
            List<RegionPlan> lakes = new ArrayList<>(lakeFutures.size());
            for (CompletableFuture<RegionPlan> future : lakeFutures) {
                lakes.add(future.join());
            }
            return lakes;
        }
    }

    private record WindowPrefetch(CompletableFuture<Void> prepared, long evictions) {
    }

    private record PregenArea(int minX, int minZ, int maxX, int maxZ) {
        private boolean contains(WindowKey key) {
            return key.wx() > minX && key.wx() < maxX && key.wz() > minZ && key.wz() < maxZ;
        }

        private PregenArea union(PregenArea other) {
            return new PregenArea(Math.min(minX, other.minX), Math.min(minZ, other.minZ), Math.max(maxX, other.maxX), Math.max(maxZ, other.maxZ));
        }
    }

    /**
     * What one thread sees. It holds on to the rasters around the chunk it works on, since a full heap leaves the shared memory no
     * room for them, and each question about a column would build one again.
     */
    private static final class ThreadRasters {
        private static final int SLOTS = 16;

        private final long[] keys = new long[SLOTS];
        private final ChunkWaterRaster[] rasters = new ChunkWaterRaster[SLOTS];
        private boolean preview;
        private OutlinedWater outline;

        /** Chunks within three of each other never share a slot. */
        private static int slot(long key) {
            return (int) (key >>> 30 & 12L | key & 3L);
        }

        private ChunkWaterRaster get(long key) {
            int slot = slot(key);
            return keys[slot] == key ? rasters[slot] : null;
        }

        private void remember(long key, ChunkWaterRaster raster) {
            int slot = slot(key);
            keys[slot] = key;
            rasters[slot] = raster;
        }
    }

    @FunctionalInterface
    public interface OutlineScope extends AutoCloseable {
        @Override
        void close();
    }

    public static final class PreviewScope implements AutoCloseable {
        private final ThreadRasters slot;
        private final boolean previous;
        private boolean closed;

        private PreviewScope(ThreadRasters slot) {
            this.slot = slot;
            this.previous = slot != null && slot.preview;
            if (slot != null) {
                slot.preview = true;
            }
        }

        @Override
        public void close() {
            if (!closed) {
                closed = true;
                if (slot != null) {
                    slot.preview = previous;
                }
            }
        }
    }

    /**
     * The water rasters under the memory budget. Reads take no lock; over the limit the longest kept raster that was not
     * read since the last look at it goes first.
     */
    static final class RasterMemory implements MemoryBudget.Participant {
        private static final long ENTRY_BYTES = HeapBytes.object(Integer.BYTES + HeapBytes.references(3L)) + HeapBytes.BOXED_LONG
                + HeapBytes.object(HeapBytes.references(2L) + 1L) + HeapBytes.references(2L);

        private final ConcurrentHashMap<Long, Entry> entries = new ConcurrentHashMap<>();
        private final ArrayDeque<Entry> oldestFirst = new ArrayDeque<>();
        private final CacheMeter meter = new CacheMeter();
        private long bytes;
        private long limitBytes = Long.MAX_VALUE;

        @Override
        public String name() {
            return "Hydrology water rasters";
        }

        @Override
        public CacheMeter meter() {
            return meter;
        }

        @Override
        public synchronized long weightBytes() {
            return bytes;
        }

        @Override
        public synchronized long neededBytes() {
            return ChunksInFlight.bytes(bytes, entries.size());
        }

        @Override
        public synchronized void limit(long limit) {
            limitBytes = Math.max(0L, limit);
            trim(limitBytes);
        }

        ChunkWaterRaster get(long key) {
            Entry entry = entries.get(key);
            if (entry == null) {
                return null;
            }
            entry.touch();
            meter.hit();
            return entry.raster;
        }

        boolean holds(long key) {
            return entries.containsKey(key);
        }

        synchronized boolean put(long key, ChunkWaterRaster raster) {
            Entry entry = new Entry(key, raster);
            if (entries.putIfAbsent(entry.key, entry) != null) {
                return false;
            }
            long weight = weigh(entry);
            trim(limitBytes - weight);
            oldestFirst.add(entry);
            bytes += weight;
            trim(limitBytes);
            return true;
        }

        synchronized void clear() {
            entries.clear();
            oldestFirst.clear();
            bytes = 0L;
        }

        private void trim(long target) {
            while (bytes > target && !oldestFirst.isEmpty()) {
                Entry entry = oldestFirst.remove();
                if (entry.read) {
                    entry.read = false;
                    oldestFirst.add(entry);
                } else {
                    entries.remove(entry.key);
                    bytes -= weigh(entry);
                }
            }
        }

        private static long weigh(Entry entry) {
            return ENTRY_BYTES + entry.raster.retainedBytes();
        }

        private static final class Entry {
            private final Long key;
            private final ChunkWaterRaster raster;
            private volatile boolean read;

            private Entry(Long key, ChunkWaterRaster raster) {
                this.key = key;
                this.raster = raster;
            }

            private void touch() {
                if (!read) {
                    read = true;
                }
            }
        }
    }
}
