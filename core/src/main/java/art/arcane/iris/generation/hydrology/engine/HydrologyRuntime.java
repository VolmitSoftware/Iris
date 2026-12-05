package art.arcane.iris.generation.hydrology.engine;

import art.arcane.iris.generation.runtime.ThreadSlots;
import art.arcane.iris.generation.runtime.HydrologyPlanException;
import art.arcane.iris.generation.hydrology.engine.PlanRequests.PlanMode;
import art.arcane.iris.generation.hydrology.engine.PlanRequests.PlanSet;
import art.arcane.iris.generation.hydrology.plan.HydrologyPlanCache;
import art.arcane.iris.generation.hydrology.plan.HydrologyPlanStore;
import art.arcane.iris.generation.hydrology.plan.HydrologySettings;
import art.arcane.iris.generation.hydrology.plan.IndexedWindow;
import art.arcane.iris.generation.hydrology.plan.RegionPlan;
import art.arcane.iris.generation.hydrology.query.HydrologyFeatureQuery;
import art.arcane.iris.generation.hydrology.query.HydrologyFeatureRef;
import art.arcane.iris.generation.hydrology.query.HydrologyFeatureType;
import art.arcane.iris.generation.hydrology.query.HydrologySearchTimeoutException;
import art.arcane.iris.generation.hydrology.raster.ChannelFluids;
import art.arcane.iris.generation.hydrology.raster.ChunkRasterizer;
import art.arcane.iris.generation.hydrology.raster.ChunkWaterRaster;
import art.arcane.iris.generation.hydrology.raster.NaturalHeights;
import art.arcane.iris.generation.hydrology.underground.Grotto;
import art.arcane.iris.generation.hydrology.underground.GrottoRasterizer;
import art.arcane.iris.generation.hydrology.water.HydrologyTier;
import art.arcane.iris.generation.hydrology.water.Pond;
import art.arcane.iris.generation.hydrology.water.Reach;
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.generation.runtime.IrisComplex;
import art.arcane.iris.generation.runtime.PreparedHydrologyCacheIdentity;

import java.time.Duration;
import java.util.ArrayList;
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
import java.util.function.BooleanSupplier;
import java.util.function.Function;
import java.util.function.LongSupplier;
import java.util.function.Predicate;

public final class HydrologyRuntime {
    private static final int RASTER_CAPACITY = 8192;
    public static final int MAX_PREGENERATION_REGIONS = 4096;
    public static final Duration FEATURE_SEARCH_TIMEOUT = Duration.ofSeconds(30L);
    static final HydrologyRuntime DISABLED = new HydrologyRuntime();

    private final HydrologySettings settings;
    private final HydrologyPlanCache cache;
    private final ChunkRasterizer rasterizer;
    private final ChannelFluids channelFluids;
    private final NaturalHeights naturalHeight;
    private final BooleanSupplier mainThread;
    private final RasterLru rasters;
    private final ThreadSlots<LastRaster> last;
    private final Set<Long> queued;
    private final ConcurrentHashMap<Long, CompletableFuture<ChunkWaterRaster>> building;
    private final RasterFailures failures;
    private final PlanRequests requests;
    private final PlanPreviews previews;
    private final WindowPrefetcher prefetcher;
    private final HydrologyBinding binding;
    private final Runnable stopSampling;
    private final Function<PreparedHydrologyCacheIdentity, HydrologyPlanStore> stores;
    private final boolean caveFluidPolicies;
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
        this.last = null;
        this.queued = null;
        this.building = null;
        this.failures = null;
        this.requests = null;
        this.previews = null;
        this.prefetcher = null;
        this.binding = HydrologyBinding.UNBOUND;
        this.stopSampling = () -> {
        };
        this.stores = identity -> null;
        this.caveFluidPolicies = false;
    }


    public HydrologyRuntime(HydrologySettings settings, HydrologyPlanCache cache, NaturalHeights naturalHeight,
                            BooleanSupplier mainThread, LongSupplier ticker) {
        this(settings, cache, naturalHeight, ChannelFluids.TIER, mainThread, ticker, EngineWiring.UNWIRED);
    }

    HydrologyRuntime(HydrologySettings settings, HydrologyPlanCache cache, NaturalHeights naturalHeight,
                     ChannelFluids channelFluids, BooleanSupplier mainThread, LongSupplier ticker, EngineWiring wiring) {
        this.settings = Objects.requireNonNull(settings, "settings");
        this.cache = Objects.requireNonNull(cache, "cache");
        this.channelFluids = Objects.requireNonNull(channelFluids, "channelFluids");
        this.rasterizer = new ChunkRasterizer(settings, channelFluids);
        this.naturalHeight = Objects.requireNonNull(naturalHeight, "naturalHeight");
        this.mainThread = Objects.requireNonNull(mainThread, "mainThread");
        this.rasters = new RasterLru();
        this.last = new ThreadSlots<>(LastRaster::new);
        this.queued = ConcurrentHashMap.newKeySet();
        this.building = new ConcurrentHashMap<>();
        this.failures = new RasterFailures(ticker);
        this.requests = new PlanRequests(cache);
        this.previews = new PlanPreviews(cache, ticker, () -> closed);
        this.prefetcher = new WindowPrefetcher(settings, cache);
        this.binding = Objects.requireNonNull(wiring.binding(), "binding");
        this.stopSampling = Objects.requireNonNull(wiring.stopSampling(), "stopSampling");
        this.stores = Objects.requireNonNull(wiring.stores(), "stores");
        this.caveFluidPolicies = wiring.caveFluidPolicies();
    }

    public static HydrologyRuntime create(Engine engine, IrisComplex complex) {
        return HydrologyRuntimeFactory.create(engine, complex);
    }


    public boolean caveFluidPolicies() {
        return caveFluidPolicies;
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

    public ChunkWaterRaster raster(int chunkX, int chunkZ) {
        if (cache == null) {
            return ChunkWaterRaster.EMPTY;
        }
        LastRaster slot = last.get();
        if (slot.preview) {
            return rasterPreview(chunkX, chunkZ);
        }
        if (mainThread.getAsBoolean()) {
            return rasterSnapshot(chunkX, chunkZ);
        }
        requireOpen();
        long key = key(chunkX, chunkZ);
        ChunkWaterRaster known = remembered(key, slot);
        return known != null ? known : build(chunkX, chunkZ, key, slot);
    }

    public ChunkWaterRaster rasterSnapshot(int chunkX, int chunkZ) {
        return rasterWithoutWaiting(chunkX, chunkZ, false);
    }

    public ChunkWaterRaster rasterPreview(int chunkX, int chunkZ) {
        return rasterWithoutWaiting(chunkX, chunkZ, true);
    }

    /** The remembered raster, or one queued for building and provisional until it lands. */
    private ChunkWaterRaster rasterWithoutWaiting(int chunkX, int chunkZ, boolean preview) {
        if (cache == null) {
            return ChunkWaterRaster.EMPTY;
        }
        if (closed) {
            return ChunkWaterRaster.PROVISIONAL;
        }
        long key = key(chunkX, chunkZ);
        ChunkWaterRaster known = remembered(key, last.get());
        if (known == null) {
            ChunkWaterRaster landed = queue(chunkX, chunkZ, key, preview);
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
        return previews.plan(minBlockX, minBlockZ, maxBlockX, maxBlockZ);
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

    void preparePregeneration(Object epoch, List<long[]> regionOrder) {
        Objects.requireNonNull(epoch, "epoch");
        Objects.requireNonNull(regionOrder, "regionOrder");
        if (regionOrder.size() > MAX_PREGENERATION_REGIONS) {
            throw new IllegalArgumentException("Pregeneration lists " + regionOrder.size() + " regions; hydrology prepares at most "
                    + MAX_PREGENERATION_REGIONS);
        }
        if (cache == null) {
            return;
        }
        prefetcher.prepareRegions(epoch, regionOrder);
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
        prefetcher.bound(epoch, minRegionX, minRegionZ, maxRegionX, maxRegionZ);
    }

    void cancelPregeneration(Object epoch) {
        if (cache != null) {
            prefetcher.cancel(epoch);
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

    public List<Grotto> grottos(int chunkX, int chunkZ) {
        if (cache == null || !settings.underground().grottos().enabled()) {
            return List.of();
        }
        if (mainThread.getAsBoolean()) {
            throw new IllegalStateException("Hydrology grottos were requested on the main thread.");
        }
        requireOpen();
        int minX = chunkX << 4;
        int minZ = chunkZ << 4;
        int shell = GrottoRasterizer.SHELL;
        List<Grotto> touching = new ArrayList<>(0);
        for (CompletableFuture<IndexedWindow> window : requests.windowsAround(chunkX, chunkZ, PlanMode.DEMAND).windowFutures()) {
            for (Grotto grotto : cache.awaitPlan(window).plan().grottos()) {
                if (grotto.touches(minX - shell, minZ - shell, minX + 15 + shell, minZ + 15 + shell)) {
                    touching.add(grotto);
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
        PlanSet plans = requests.around(chunkX, chunkZ, PlanMode.DEMAND);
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
        for (CompletableFuture<IndexedWindow> window : requests.windowsAround(chunkX, chunkZ, PlanMode.DEMAND).windowFutures()) {
            for (Reach reach : cache.awaitPlan(window).plan().reaches()) {
                if (reach.id() == reachId) {
                    return channelFluids.reachFluid(reach);
                }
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
        stopSampling.run();
        cache.close();
        synchronized (rasters) {
            rasters.clear();
        }
        prefetcher.clear();
    }

    /**
     * Waits until no plan of this runtime is still running. {@link #close()} stops sampling and drops queued plans without waiting,
     * because it can run under the engine lifecycle lock that a running plan needs to unwind; owners that free planning inputs after
     * closing wait here first.
     */
    public boolean awaitPlanningStopped(Duration timeout) throws InterruptedException {
        return cache == null || cache.awaitStopped(timeout);
    }


    private ChunkWaterRaster build(int chunkX, int chunkZ, long key, LastRaster slot) {
        CompletableFuture<ChunkWaterRaster> claim = new CompletableFuture<>();
        CompletableFuture<ChunkWaterRaster> running = building.putIfAbsent(key, claim);
        if (running != null) {
            ChunkWaterRaster built = built(running);
            slot.remember(key, built);
            return built;
        }
        try {
            ChunkWaterRaster known = remembered(key, slot);
            ChunkWaterRaster raster = known != null ? known : remember(key, planned(chunkX, chunkZ, key));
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
            PlanSet plans = requests.around(chunkX, chunkZ, PlanMode.DEMAND);
            List<IndexedWindow> windows = new ArrayList<>(plans.windowFutures().size());
            for (CompletableFuture<IndexedWindow> window : plans.windowFutures()) {
                windows.add(cache.awaitPlan(window));
            }
            List<RegionPlan> lakes = new ArrayList<>(plans.lakeFutures().size());
            for (CompletableFuture<RegionPlan> lake : plans.lakeFutures()) {
                lakes.add(cache.awaitPlan(lake));
            }
            ChunkWaterRaster raster;
            try (HydrologyBinding.Scope ignored = binding.open()) {
                raster = rasterizer.rasterize(chunkX, chunkZ, naturalHeight, windows, lakes);
            }
            prefetcher.prefetch(chunkX, chunkZ);
            return raster;
        } catch (CancellationException cancelled) {
            throw cancelled;
        } catch (RuntimeException failure) {
            failures.failed(chunk);
            throw new HydrologyPlanException("Hydrology could not build the water raster for chunk " + chunkX + "," + chunkZ + ".", failure);
        }
    }

    private ChunkWaterRaster queue(int chunkX, int chunkZ, long key, boolean preview) {
        if (failures.backingOff(key) || !queued.add(key)) {
            return null;
        }
        if (preview && !previews.admit(key)) {
            queued.remove(key);
            return null;
        }
        ChunkWaterRaster landed = remembered(key, last.get());
        if (landed != null) {
            finish(key, preview);
            return landed;
        }
        try {
            PlanSet plans = requests.around(chunkX, chunkZ, preview ? PlanMode.PREVIEW : PlanMode.PREFETCH);
            if (!preview) {
                prefetcher.prefetch(chunkX, chunkZ);
            }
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
            previews.release(key);
        }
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
                    remember(key, rasterizer.rasterize(chunkX, chunkZ, naturalHeight, plans.windows(), plans.lakes()));
                }
            }
        } catch (RuntimeException failure) {
            failures.report(key, "Hydrology could not build the queued water raster for chunk " + chunkX + "," + chunkZ
                    + "; its snapshots stay provisional for 30 s.", failure);
        } finally {
            finish(key, preview);
        }
    }


    private ChunkWaterRaster remembered(long key, LastRaster slot) {
        if (slot.raster != null && slot.key == key) {
            return slot.raster;
        }
        ChunkWaterRaster raster;
        synchronized (rasters) {
            raster = rasters.get(key);
        }
        if (raster != null) {
            slot.remember(key, raster);
        }
        return raster;
    }

    private ChunkWaterRaster remember(long key, ChunkWaterRaster raster) {
        synchronized (rasters) {
            if (rasters.put(key, raster) == null) {
                rasterRevision.incrementAndGet();
            }
        }
        last.get().remember(key, raster);
        return raster;
    }

    private void requireOpen() {
        if (closed) {
            throw new CancellationException("Hydrology runtime is closed.");
        }
    }

    static long key(int chunkX, int chunkZ) {
        return ((long) chunkX << 32) | (chunkZ & 0xFFFFFFFFL);
    }


    /**
     * How a runtime is tied to its engine: the generation scope planning runs in, how running plans are stopped from reading the
     * engine once the runtime closes, where plans are stored, and whether cave fluids are named.
     */
    record EngineWiring(HydrologyBinding binding, Runnable stopSampling, Function<PreparedHydrologyCacheIdentity, HydrologyPlanStore> stores,
                        boolean caveFluidPolicies) {
        static final EngineWiring UNWIRED = new EngineWiring(HydrologyBinding.UNBOUND, () -> {
        }, identity -> null, false);
    }

    private static final class LastRaster {
        private long key;
        private ChunkWaterRaster raster;
        private boolean preview;

        private void remember(long key, ChunkWaterRaster raster) {
            this.key = key;
            this.raster = raster;
        }
    }

    public static final class PreviewScope implements AutoCloseable {
        private final LastRaster slot;
        private final boolean previous;
        private boolean closed;

        private PreviewScope(LastRaster slot) {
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

    private static final class RasterLru extends LinkedHashMap<Long, ChunkWaterRaster> {
        private RasterLru() {
            super(RASTER_CAPACITY * 2, 0.75f, true);
        }

        @Override
        protected boolean removeEldestEntry(Map.Entry<Long, ChunkWaterRaster> eldest) {
            return size() > RASTER_CAPACITY;
        }
    }
}
