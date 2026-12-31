/*
 * Iris is a World Generator for Minecraft Bukkit Servers
 * Copyright (c) 2022 Arcane Arts (Volmit Software)
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */

package art.arcane.iris.generation.runtime;

import art.arcane.iris.generation.hydrology.grid.GridCompute;
import art.arcane.iris.generation.land.LandRuntime;
import art.arcane.iris.generation.subterrain.SubterrainCell;
import art.arcane.iris.generation.subterrain.SubterrainPlanner;
import art.arcane.iris.generation.runtime.EngineBackgroundTasks.BackgroundTaskDrain;
import art.arcane.iris.generation.runtime.EngineRuntimeBuilder.RuntimeAssembly;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.volmlib.nativelib.terrain.structure.NativeStructureVolume;
import art.arcane.iris.structure.placement.IrisStructureLocator;
import art.arcane.iris.structure.nativegen.NativeStructureVolumeIndex;
import art.arcane.iris.structure.nativegen.NativeStructureVolumeMemo;
import art.arcane.volmlib.util.collection.KList;
import art.arcane.iris.structure.nativegen.NativeStructureOwnershipStore;
import art.arcane.iris.world.history.GenerationBoundarySignatureSampler;
import art.arcane.iris.world.history.GenerationHistory;
import art.arcane.iris.world.history.GenerationHistoryRuntimeRouter;
import art.arcane.iris.world.history.ChunkGenerationSemantics;
import art.arcane.iris.world.history.GenerationKernelRegistry;
import art.arcane.iris.world.history.TransitionGenerationPlan;
import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.iris.generation.terrain.IrisDimension;
import art.arcane.iris.generation.terrain.IrisDimensionCarvingResolver;
import art.arcane.iris.generation.terrain.IrisRegion;
import art.arcane.iris.spi.IrisLogging;
import com.google.common.util.concurrent.AtomicDouble;
import art.arcane.iris.spi.IrisServices;
import art.arcane.iris.structure.StructureIndexService;
import art.arcane.iris.generation.mantle.ChunkArea;
import art.arcane.iris.generation.mantle.EngineMantle;
import art.arcane.iris.generation.block.B;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import art.arcane.volmlib.nativelib.terrain.NativeBiome;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import art.arcane.volmlib.util.atomics.AtomicRollingSequence;
import art.arcane.iris.generation.concurrent.GenerationCores;
import art.arcane.iris.generation.context.ChunkContext;
import art.arcane.iris.generation.context.GenerationStoppedException;
import art.arcane.iris.generation.context.IrisContext;
import art.arcane.iris.generation.chunk.ColumnExtentListeningHunk;
import art.arcane.volmlib.util.documentation.BlockCoordinates;
import art.arcane.volmlib.util.documentation.ChunkCoordinates;
import art.arcane.volmlib.util.hunk.Hunk;
import art.arcane.volmlib.util.mantle.flag.MantleFlag;
import art.arcane.volmlib.util.mantle.flag.ReservedFlag;
import art.arcane.volmlib.util.math.M;
import art.arcane.volmlib.util.noise.NativeBillow;
import art.arcane.volmlib.util.matter.MatterStructurePOI;
import art.arcane.volmlib.util.matter.Matter;
import art.arcane.volmlib.util.mantle.runtime.MantleChunk;
import art.arcane.iris.generation.mantle.MantleHydrologyComponent;
import art.arcane.iris.generation.mantle.IrisStructureComponent;
import art.arcane.iris.generation.mantle.ObjectContinuationBundle;
import art.arcane.volmlib.util.scheduling.ChronoLatch;
import art.arcane.volmlib.util.scheduling.PrecisionStopwatch;
import lombok.AccessLevel;
import lombok.Data;
import lombok.Getter;
import lombok.Setter;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Collections;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CopyOnWriteArraySet;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.BooleanSupplier;
import java.util.function.IntConsumer;
import java.util.function.Supplier;

@Data
public class IrisEngine implements Engine {
    static final long SESSION_DRAIN_TIMEOUT_MILLIS = 15000L;
    private static final long MAINTENANCE_REFUSAL_WARNING_MILLIS = 5000L;
    private static final AtomicLong lastMaintenanceRefusalWarning = new AtomicLong();

    private final AtomicInteger bud;
    private final AtomicInteger buds;
    private final AtomicInteger generated;
    private final AtomicInteger generatedLast;
    private final AtomicDouble perSecond;
    private final AtomicLong lastGPS;
    private final EngineTarget target;
    private final InitializationMode initializationMode;
    private final Path initialMantleStorageDirectory;
    private final GenerationKernelRegistry.Version initialKernelVersion;
    private final TransitionGenerationPlan initialTransitionPlan;
    private final ChronoLatch perSecondLatch;
    private final ChronoLatch perSecondBudLatch;
    private final EngineMetrics metrics;
    private final CompletableFuture<Void> generationCacheWarm;
    private volatile EngineBackgroundTasks.ClaimableTask generationCacheWarmTask;
    private volatile LandRuntime.Beards landBeards;
    private final boolean studio;
    @Setter(AccessLevel.NONE)
    private volatile Path studioGenerationSource;
    @Setter(AccessLevel.NONE)
    volatile StudioRestartRequirement studioRestartRequirement = StudioRestartRequirement.none();
    @Getter(AccessLevel.NONE)
    @Setter(AccessLevel.NONE)
    boolean studioGenerationTransition;
    private final AtomicRollingSequence wallClock;
    @Getter(AccessLevel.NONE)
    @Setter(AccessLevel.NONE)
    final Object lifecycleLock = new Object();
    @Getter(AccessLevel.NONE)
    @Setter(AccessLevel.NONE)
    final Object generationHistoryRuntimeRouterLock = new Object();
    @Getter(AccessLevel.NONE)
    @Setter(AccessLevel.NONE)
    final EngineThreadState threadState = new EngineThreadState();
    @Getter(AccessLevel.NONE)
    @Setter(AccessLevel.NONE)
    final Set<GenerationRuntime> detachedGenerationRuntimes = Collections.synchronizedSet(
            Collections.newSetFromMap(new IdentityHashMap<>()));
    @Getter(AccessLevel.NONE)
    @Setter(AccessLevel.NONE)
    final Set<GenerationRuntime> retiringGenerationRuntimes = Collections.synchronizedSet(
            Collections.newSetFromMap(new IdentityHashMap<>()));
    @Getter(AccessLevel.NONE)
    @Setter(AccessLevel.NONE)
    final Set<IntConsumer> generationRuntimeRetirementListeners = new CopyOnWriteArraySet<>();
    @Getter(AccessLevel.NONE)
    @Setter(AccessLevel.NONE)
    final EngineBackgroundTasks backgroundTasks = new EngineBackgroundTasks();
    @Getter(AccessLevel.NONE)
    @Setter(AccessLevel.NONE)
    final EngineDataStore engineDataStore = new EngineDataStore(this);
    @Getter(AccessLevel.NONE)
    @Setter(AccessLevel.NONE)
    final EngineRuntimeBuilder runtimeBuilder = new EngineRuntimeBuilder(this);
    @Getter(AccessLevel.NONE)
    @Setter(AccessLevel.NONE)
    final EngineShutdownSequence shutdownSequence = new EngineShutdownSequence(this);
    @Getter(AccessLevel.NONE)
    @Setter(AccessLevel.NONE)
    final EngineHotloader hotloader = new EngineHotloader(this);
    @Getter(AccessLevel.NONE)
    @Setter(AccessLevel.NONE)
    final NativeStructureBootstrapBarrier nativeStructureBootstrapBarrier = new NativeStructureBootstrapBarrier();
    @Getter(AccessLevel.NONE)
    @Setter(AccessLevel.NONE)
    private final Set<EngineBackgroundTasks.ClaimableTask> structureLookAheads = new HashSet<>();
    @Getter(AccessLevel.NONE)
    @Setter(AccessLevel.NONE)
    private final List<ChunkArea> nearbyPlans = new ArrayList<>();
    @Getter(AccessLevel.NONE)
    @Setter(AccessLevel.NONE)
    private int nearbyRevision = -1;
    @Getter(AccessLevel.NONE)
    @Setter(AccessLevel.NONE)
    final EngineMetricsReport metricsReport = new EngineMetricsReport(this);
    @Getter(AccessLevel.NONE)
    @Setter(AccessLevel.NONE)
    private final EngineDiagnostics diagnostics = new EngineDiagnostics(this);
    private final AtomicBoolean cleaning;
    private final ChronoLatch cleanLatch;
    private final SeedManager seedManager;
    private final GenerationSessionManager generationSessions;
    private final EnginePlatformHooks platformHooks;
    @Getter(AccessLevel.NONE)
    @Setter(AccessLevel.NONE)
    private final NativeStructureVolumeMemo nativeStructureVolumeMemo = new NativeStructureVolumeMemo();
    private final AtomicBoolean closing;
    private final AtomicBoolean nativeStructureVolumeQueriesEnabled;
    @Setter(AccessLevel.NONE)
    volatile IrisEngineData engineData;
    @Getter(AccessLevel.NONE)
    @Setter(AccessLevel.NONE)
    volatile EngineRuntime runtime;
    @Getter(AccessLevel.NONE)
    @Setter(AccessLevel.NONE)
    volatile GenerationHistoryRuntimeRouter generationHistoryRuntimeRouter;
    @Getter(AccessLevel.NONE)
    @Setter(AccessLevel.NONE)
    private volatile boolean generationHistoryRoutingRequired;
    @Getter(AccessLevel.NONE)
    @Setter(AccessLevel.NONE)
    private volatile SubterrainGate subterrainGate;
    @Getter(AccessLevel.NONE)
    @Setter(AccessLevel.NONE)
    volatile EngineTarget publishedTarget;
    private volatile int parallelism;
    private volatile boolean failing;
    volatile boolean closed;
    @Getter(AccessLevel.NONE)
    @Setter(AccessLevel.NONE)
    volatile LifecycleState lifecycleState;
    private final AtomicBoolean modeFallbackLogged;
    private final AtomicBoolean prefetchSaveStarted;

    /**
     * Object identity, not value identity. An engine is a live mutable service, and {@code @Data} would otherwise
     * generate equals/hashCode over every field above - counters, latches, rolling averages - so an engine's hash
     * would change on every generated chunk and its equality would depend on transient timing state.
     * <p>
     * Live maps key on an engine, such as the WeakHashMap tree-feller indexes and the native structure volume
     * indexes. A mutating hash silently loses their entries, and a value-based equals lets two distinct engines collide.
     */
    @Override
    public boolean equals(Object o) {
        return this == o;
    }

    @Override
    public int hashCode() {
        return System.identityHashCode(this);
    }

    public IrisEngine(EngineTarget target, InitializationMode initializationMode) {
        this(
                target,
                initializationMode,
                IrisEngineMantle.worldStorageDirectory(target),
                GenerationKernelRegistry.standard().current(),
                null);
    }

    public IrisEngine(
            EngineTarget target,
            InitializationMode initializationMode,
            Path mantleStorageDirectory,
            GenerationKernelRegistry.Version kernelVersion,
            TransitionGenerationPlan transitionPlan
    ) {
        GenerationFailures.bindNativeFailures();
        EngineTarget requiredTarget = Objects.requireNonNull(target, "engine target");
        InitializationMode requiredMode = Objects.requireNonNull(initializationMode, "initialization mode");
        this.initializationMode = requiredMode;
        this.studio = requiredMode.studio();
        this.target = requiredTarget;
        this.publishedTarget = requiredTarget;
        this.initialMantleStorageDirectory = IrisEngineMantle.normalizeStorageDirectory(mantleStorageDirectory);
        this.initialKernelVersion = Objects.requireNonNull(kernelVersion, "generation kernel version");
        this.initialTransitionPlan = transitionPlan;
        this.platformHooks = IrisServices.get(EnginePlatformHooks.class);
        this.generationSessions = new GenerationSessionManager(requiredMode.studio());
        this.closing = new AtomicBoolean(true);
        this.nativeStructureVolumeQueriesEnabled = new AtomicBoolean(!requiredMode.studio());
        this.lifecycleState = LifecycleState.INITIALIZING;
        this.closed = false;
        this.failing = false;
        getEngineData();
        verifySeed();
        this.seedManager = EngineRuntimeBuilder.selectRuntimeKernel(initialKernelVersion)
                .createSeedManager(requiredTarget.getWorld().getRawWorldSeed());
        bud = new AtomicInteger(0);
        buds = new AtomicInteger(0);
        metrics = new EngineMetrics(32);
        generationCacheWarm = new CompletableFuture<>();
        cleanLatch = new ChronoLatch(10000);
        generatedLast = new AtomicInteger(0);
        perSecond = new AtomicDouble(0);
        perSecondLatch = new ChronoLatch(1000, false);
        perSecondBudLatch = new ChronoLatch(1000, false);
        wallClock = new AtomicRollingSequence(32);
        lastGPS = new AtomicLong(M.ms());
        generated = new AtomicInteger(0);
        long _t0;
        cleaning = new AtomicBoolean(false);
        modeFallbackLogged = new AtomicBoolean(false);
        prefetchSaveStarted = new AtomicBoolean(false);
        sealInitialGenerationSession();

        try {
            if (studio) {
                _t0 = M.ms();
                getData().dump();
                getData().clearLists();
                IrisDimension replacement = getData().getDimensionLoader().load(getDimension().getLoadKey());
                if (replacement == null) {
                    throw new IllegalStateException("Studio engine could not load Iris dimension '" + getDimension().getLoadKey() + "'");
                }
                publishedTarget = new EngineTarget(getWorld(), replacement, getData());
                IrisLogging.debug("[IrisEngine timing] dump+clearLists+reload=" + (M.ms() - _t0) + "ms");
            }
            getData().registerEngine(this);
            _t0 = M.ms();
            long phaseStartedAt = System.nanoTime();
            PreparedHydrologyCacheIdentity cacheIdentity = isPreview() ? null : PreparedHydrologyCacheIdentity.capture(
                    getTarget(), EngineRuntimeBuilder.selectRuntimeKernel(initialKernelVersion), initialTransitionPlan);
            getData().loadPrefetch(this);
            IrisLogging.debug("[IrisEngine timing] loadPrefetch=" + (M.ms() - _t0) + "ms");
            diagnostics.logStudioInitializationPhase("load_prefetch", phaseStartedAt, false);
            if (!isPreview()) {
                try {
                    StructureIndexService.writeOnce(getData());
                } catch (Throwable e) {
                    IrisLogging.reportError(e);
                }
            }
            IrisLogging.notice("Engine init: " + requiredTarget.getWorld().name() + "/" + requiredTarget.getDimension().getLoadKey()
                    + " seed=" + getSeedManager().getSeed() + " billow2D=" + NativeBillow.status());
            _t0 = M.ms();
            phaseStartedAt = System.nanoTime();
            EngineRuntime initialRuntime = runtimeBuilder.buildRuntime(cacheIdentity);
            runtimeBuilder.publishRuntime(initialRuntime, null);
            IrisLogging.debug("[IrisEngine timing] setupEngine total=" + (M.ms() - _t0) + "ms");
            diagnostics.logPackCompatSummary();
            diagnostics.logStudioInitializationPhase("build_runtime", phaseStartedAt, false);
            phaseStartedAt = System.nanoTime();
            prepareGenerationCaches(requiredMode, phaseStartedAt);
            EngineTickRegistry.registerTicking(this);
        } catch (Throwable e) {
            shutdownSequence.cleanupFailedConstruction(e);
            throw new IllegalStateException("Failed to initialize Iris engine for world '" + requiredTarget.getWorld().name() + "'.", e);
        }
        IrisLogging.debug("Engine Initialized " + getCacheID());
    }

    public void awaitGenerationCacheWarm() {
        if (generationCacheWarm.isDone() && !generationCacheWarm.isCompletedExceptionally()) {
            return;
        }
        // A queued warm runs here: the generation pool does not grow, so every worker could be waiting on it.
        EngineBackgroundTasks.ClaimableTask queuedWarm = generationCacheWarmTask;
        if (queuedWarm != null) {
            queuedWarm.runIfQueued();
        }
        try {
            generationCacheWarm.join();
        } catch (CompletionException failure) {
            throw new IllegalStateException("Iris generation caches did not become ready.", failure.getCause());
        }
    }

    public boolean isGenerationCacheWarmPending() {
        return !generationCacheWarm.isDone();
    }

    void prepareGenerationCaches(InitializationMode mode, long phaseStartedAt) {
        switch (mode) {
            case RUNTIME, PREVIEW -> warmGenerationCaches(phaseStartedAt);
            case WORLD_CREATION, STUDIO -> startGenerationCacheWarm(phaseStartedAt);
        }
    }

    public void startEntryHydrology(int blockX, int blockZ) {
        GenerationRuntimeBinding binding = getActiveGenerationRuntimeBinding();
        if (!backgroundTasks.scheduleTrackedTask(() -> prepareEntryHydrology(binding, blockX, blockZ))) {
            throw new IllegalStateException("Iris background task admission closed before world entry preparation.");
        }
    }

    private void prepareEntryHydrology(GenerationRuntimeBinding binding, int blockX, int blockZ) {
        if (closing.get()) {
            return;
        }
        GenerationSessionLease lease;
        try {
            lease = acquireGenerationLease("initial_entry_hydrology");
        } catch (GenerationSessionException failure) {
            if (closing.get()) {
                return;
            }
            throw new IllegalStateException("World entry hydrology preparation could not acquire its generation session.", failure);
        }
        try (lease;
             GenerationRuntimeScope runtimeScope = threadState.open(binding);
             IrisContext.Scope context = IrisContext.open(this, lease.sessionId(), null)) {
            getComplex().getHydrologyRuntime().rasterAt(blockX, blockZ);
        } catch (Exception failure) {
            throw new IllegalStateException("World entry hydrology preparation failed at "
                    + blockX + "," + blockZ + ".", failure);
        }
    }

    /** Exploration has no pregenerator to overlap the next structure queries with the current terrain. */
    private void prepareNearby(int chunkX, int chunkZ) {
        int processors = Runtime.getRuntime().availableProcessors();
        if (processors <= 2 || isPreview() || isPregeneratorActiveForThisWorld() || closing.get()) {
            return;
        }
        EngineRuntime active = runtime;
        if (active == null || active.generation().cacheId() != getCacheID()) {
            return;
        }
        int revision = active.generation().cacheId();
        synchronized (structureLookAheads) {
            if (nearbyRevision != revision) {
                nearbyRevision = revision;
                nearbyPlans.clear();
            }
            for (ChunkArea area : nearbyPlans) {
                if (area.contains(chunkX, chunkZ)) {
                    return;
                }
            }
            structureLookAheads.removeIf(task -> task.completion().isDone());
            if (structureLookAheads.size() >= Math.clamp(processors / 3, 1, 2) || closing.get()) {
                return;
            }
            if (nearbyPlans.size() == 16) {
                nearbyPlans.removeFirst();
            }
            // Adjacent requests share the same footprint, even west or north of zero.
            ChunkArea area = new ChunkArea(chunkX & ~15, chunkZ & ~15, chunkX | 15, chunkZ | 15);
            nearbyPlans.add(area);
            // planStructures already extends the search by the reach of nearby sites.
            scheduleStructures(area, () -> runtime == active && !isPregeneratorActiveForThisWorld(), true);
        }
    }

    @Override
    public CompletableFuture<Void> prepareStructures(ChunkArea chunks, BooleanSupplier wanted) {
        return scheduleStructures(chunks, wanted, false);
    }

    private CompletableFuture<Void> scheduleStructures(ChunkArea chunks, BooleanSupplier wanted, boolean nearby) {
        synchronized (structureLookAheads) {
            if (closing.get()) {
                return CompletableFuture.completedFuture(null);
            }
            GenerationRuntimeBinding binding = getActiveGenerationRuntimeBinding();
            EngineBackgroundTasks.ClaimableTask task = backgroundTasks.scheduleClaimableTask(
                    () -> planStructures(binding, chunks, wanted, nearby));
            if (task == null) {
                return CompletableFuture.completedFuture(null);
            }
            structureLookAheads.removeIf(planned -> planned.completion().isDone());
            structureLookAheads.add(task);
            return task.completion();
        }
    }

    /** The look-ahead asks the history router about other chunks, so it ends before the router of a closing engine closes. */
    void awaitStructureLookAhead() {
        List<EngineBackgroundTasks.ClaimableTask> planned;
        synchronized (structureLookAheads) {
            planned = List.copyOf(structureLookAheads);
        }
        planned.forEach(EngineBackgroundTasks.ClaimableTask::runIfQueued);
        CompletableFuture<Void> ended = CompletableFuture.allOf(planned.stream()
                .map(EngineBackgroundTasks.ClaimableTask::completion).toArray(CompletableFuture[]::new));
        if (!ended.handle((nothing, failure) -> true).completeOnTimeout(false, SESSION_DRAIN_TIMEOUT_MILLIS, TimeUnit.MILLISECONDS).join()) {
            IrisLogging.warn("Structures of " + getWorld().name() + " are still being planned while it closes.");
        }
    }

    private IrisStructureComponent structureComponent() {
        return getMantle().getRegisteredComponents().get(ReservedFlag.JIGSAW) instanceof IrisStructureComponent component ? component : null;
    }

    private void planStructures(GenerationRuntimeBinding binding, ChunkArea chunks, BooleanSupplier asked, boolean nearby) {
        // getCacheID() inside the worker refers to its bound snapshot. Compare the published runtime instead.
        BooleanSupplier wanted = () -> {
            EngineRuntime published = runtime;
            return !closing.get() && generationSessions.isAccepting()
                    && published != null && published.generation() == binding.runtime && asked.getAsBoolean();
        };
        if (!wanted.getAsBoolean()) {
            return;
        }
        awaitGenerationCacheWarm();
        if (!wanted.getAsBoolean()) {
            return;
        }
        try (GenerationSessionLease lease = acquireGenerationLease("structure_look_ahead");
             GenerationRuntimeScope runtimeScope = threadState.open(binding);
             IrisContext.Scope context = IrisContext.open(this, lease.sessionId(), null)) {
            IrisStructureComponent structures = structureComponent();
            ChunkArea around = chunks.grown(getMantle().getStructureQueryRadius());
            List<Runnable> unknown = new ArrayList<>();
            Consumer<Runnable> found = unknown::add;
            // Deep carving can fan out into several windows. Begin before the
            // outer structure search so neighbouring chunks share one answer.
            if (Runtime.getRuntime().availableProcessors() > 2
                    && getMantle().getRegisteredComponents().get(ReservedFlag.RIVER_HYDROLOGY)
                    instanceof MantleHydrologyComponent water && water.isEnabled()) {
                water.prepareLava(chunks, found);
            }
            if (nativeStructureVolumeQueriesEnabled.get() && wanted.getAsBoolean()) {
                NativeStructureVolumeIndex.plan(this, around, wanted, found);
            }
            if (structures != null && wanted.getAsBoolean()) {
                structures.plan(around, found);
            }
            if (!wanted.getAsBoolean()) {
                return;
            }
            boolean pregenerating = platformHooks != null && isPregeneratorActiveForThisWorld();
            // Both the desktop preview and the pregenerator announce a 32 by 32 chunk area.
            if (chunks.maxX() - chunks.minX() == 31 && chunks.maxZ() - chunks.minZ() == 31
                    && (isPreview() || pregenerating)) {
                prepareRegion(chunks, wanted, found);
            }
            WorkAhead.findAll(this, unknown, pregenerating, nearby, wanted);
        } catch (GenerationSessionException closed) {
            // The chunks find out for themselves, or are not asked for any more.
        }
    }

    private void prepareRegion(ChunkArea chunks, BooleanSupplier wanted, Consumer<Runnable> found) {
        GridCompute.prepareRegion(chunks.minX(), chunks.minZ());
        if (Runtime.getRuntime().availableProcessors() <= 2) {
            return;
        }
        // Each strip supplies 16 chunks. Cache eviction only discards speculative work.
        IrisComplex complex = getComplex();
        for (int z = chunks.minZ(); z <= chunks.maxZ(); z++) {
            for (int x = chunks.minX(); x <= chunks.maxX(); x += 16) {
                int first = x;
                int row = z;
                found.accept(() -> {
                    for (int offset = 0; offset < 16 && wanted.getAsBoolean(); offset++) {
                        complex.prepareColumns(first + offset, row);
                    }
                });
            }
        }
    }

    private void startGenerationCacheWarm(long phaseStartedAtNanos) {
        EngineBackgroundTasks.ClaimableTask warm = backgroundTasks.scheduleClaimableTask(() -> warmGenerationCaches(phaseStartedAtNanos));
        if (warm == null) {
            throw new IllegalStateException("Iris background task admission closed before generation cache warming.");
        }
        warm.completion().whenComplete((Void ignored, Throwable failure) -> {
            if (failure != null) {
                generationCacheWarm.completeExceptionally(failure);
            }
        });
        generationCacheWarmTask = warm;
    }

    private void warmGenerationCaches(long phaseStartedAtNanos) {
        long startedAtMillis = M.ms();
        try {
            GenerationCacheWarmer.warm(this);
            generationCacheWarm.complete(null);
        } catch (Throwable failure) {
            generationCacheWarm.completeExceptionally(failure);
            if (failure instanceof Error error) {
                throw error;
            }
            if (failure instanceof RuntimeException runtimeException) {
                throw runtimeException;
            }
            throw new IllegalStateException("Generation cache warming failed.", failure);
        } finally {
            IrisLogging.debug("[IrisEngine timing] cache warm total=" + (M.ms() - startedAtMillis) + "ms");
            diagnostics.logStudioInitializationPhase("generation_cache_warm", phaseStartedAtNanos, false);
        }
    }

    private void verifySeed() {
        if (getEngineData().getSeed() != null && getEngineData().getSeed() != target.getWorld().getRawWorldSeed()) {
            target.getWorld().setRawWorldSeed(getEngineData().getSeed());
        }
    }

    void tickRandomPlayer() {
        if (closing.get() || closed) {
            return;
        }
        recycle();
        if (perSecondBudLatch.flip()) {
            buds.set(bud.get());
            bud.set(0);
        }

        EngineEffects currentEffects = getEffects();
        if (currentEffects != null) {
            currentEffects.tickRandomPlayer();
        }
    }

    private void sealInitialGenerationSession() {
        try {
            generationSessions.sealAndAwait("initialization", 0L);
        } catch (GenerationSessionException e) {
            throw new IllegalStateException("Failed to seal the initial Iris generation session.", e);
        }
    }

    void sealForTransition(String reason, boolean teardown) {
        closing.set(true);
        backgroundTasks.closeBackgroundTaskAdmission();
        try {
            generationSessions.sealAndAwait(reason, SESSION_DRAIN_TIMEOUT_MILLIS, teardown);
            BackgroundTaskDrain backgroundDrain = backgroundTasks.drainBackgroundTasks(reason);
            backgroundDrain.requireComplete(reason);
        } catch (GenerationSessionException e) {
            throw new IllegalStateException("Failed to drain Iris generation for " + reason + ".", e);
        }
    }

    public CompletableFuture<Void> startNativeStructureBootstrap(
            Runnable claim,
            Supplier<CompletableFuture<Void>> starter,
            Runnable activation
    ) {
        synchronized (lifecycleLock) {
            requireRunning("prepare native structure placements");
            CompletableFuture<Void> completion = nativeStructureBootstrapBarrier.start(claim, starter);
            activation.run();
            return completion;
        }
    }

    void awaitNativeStructureBootstrap(String transition) {
        nativeStructureBootstrapBarrier.await(transition);
    }

    void requireNativeStructureBootstrapComplete(String transition) {
        if (nativeStructureBootstrapBarrier.isActive()) {
            throw new IllegalStateException("Native structure bootstrap started while preparing "
                    + transition + "; retry after structure initialization completes.");
        }
    }

    void drainNativeStructureBootstrap() {
        Throwable failure = nativeStructureBootstrapBarrier.awaitForClose();
        if (failure != null) {
            IrisLogging.reportError("Native structure bootstrap failed for " + getWorld().name()
                    + "; its workers have stopped and engine cleanup will continue.", failure);
        }
    }

    @Override
    public void generateMatter(int x, int z, boolean multicore, ChunkContext context) {
        awaitGenerationCacheWarm();
        try (GenerationHistoryRuntimeRouter.CoordinateScope historyScope =
                     openGenerationHistoryCoordinateScope(x << 4, z << 4);
             GenerationSessionLease lease = acquireGenerationLease("matter_generate");
             IrisContext.Scope ignored = IrisContext.open(this, lease.sessionId(), context)) {
            IrisComplex activeComplex = getComplex();
            if (context == null || context.getComplex() != activeComplex) {
                throw new IllegalStateException("Matter generation context does not belong to the active Iris runtime.");
            }
            if (context.getGenerationSessionId() != 0L
                    && context.getGenerationSessionId() != lease.sessionId()) {
                throw new IllegalStateException("Matter generation context belongs to Iris session "
                        + context.getGenerationSessionId() + " instead of " + lease.sessionId() + ".");
            }
            activeComplex.prepareGenerationWater(x, z);
            getMantle().generateMatter(x, z, multicore, context);
        } catch (GenerationSessionException | IOException e) {
            throw new IllegalStateException("Matter generation was rejected by the Iris lifecycle.", e);
        }
    }

    @Override
    public BiomeEnvironment getBiomeEnvironment(int x, int y, int z) {
        Optional<BiomeEnvironment> saved = resolveSavedBiomeEnvironment(x, y, z, false);
        if (saved.isPresent()) {
            return saved.get();
        }
        return resolveUnsavedBiomeEnvironment(x, y, z);
    }

    public CompletableFuture<BiomeEnvironment> getBiomeEnvironmentAsync(int x, int y, int z) {
        try {
            if (!usesSavedBiomeEnvironment()) {
                return CompletableFuture.completedFuture(getBiomeEnvironment(x, y, z));
            }
            int worldY = y + getWorld().minHeight();
            return generationHistoryRuntimeRouter.biomes().readChunkAsync(Math.floorDiv(x, 16), Math.floorDiv(z, 16))
                    .thenApply(session -> session.resolve(x, worldY, z, false)
                            .orElseGet(() -> resolveUnsavedBiomeEnvironment(x, y, z)));
        } catch (RuntimeException | Error failure) {
            return CompletableFuture.failedFuture(failure);
        }
    }

    @Override
    public BiomeEnvironment getBiomeOrMantleEnvironment(int x, int y, int z) {
        Optional<BiomeEnvironment> saved = resolveSavedBiomeEnvironment(x, y, z, false);
        if (saved.isPresent()) {
            return saved.get();
        }
        try (GenerationHistoryRuntimeRouter.CoordinateScope ignored =
                     openGenerationHistoryReadScope(x, z, "resolve a mantle biome environment")) {
            return Engine.super.getBiomeOrMantleEnvironment(x, y, z);
        }
    }

    @Override
    public BiomeEnvironment getSurfaceBiomeEnvironment(int x, int z) {
        Optional<BiomeEnvironment> saved = resolveSavedBiomeEnvironment(x, 0, z, true);
        if (saved.isPresent()) {
            return saved.get();
        }
        try (GenerationHistoryRuntimeRouter.CoordinateScope ignored =
                     openGenerationHistoryReadScope(x, z, "resolve a surface biome environment")) {
            return Engine.super.getSurfaceBiomeEnvironment(x, z);
        }
    }

    @Override
    public BiomeEnvironment.Scope openBiomeEnvironmentScope(BiomeEnvironment environment) {
        BiomeEnvironmentBinding binding = new BiomeEnvironmentBinding(
                Objects.requireNonNull(environment, "environment"), threadState.environment());
        threadState.setEnvironment(binding);
        return binding;
    }

    private BiomeEnvironment resolveUnsavedBiomeEnvironment(int x, int y, int z) {
        try (GenerationHistoryRuntimeRouter.CoordinateScope ignored =
                     openGenerationHistoryReadScope(x, z, "resolve a biome environment")) {
            return Engine.super.getBiomeEnvironment(x, y, z);
        }
    }

    private Optional<BiomeEnvironment> resolveSavedBiomeEnvironment(int x, int y, int z, boolean surface) {
        if (!usesSavedBiomeEnvironment()) {
            return Optional.empty();
        }
        return generationHistoryRuntimeRouter.biomes().resolve(x, y + getWorld().minHeight(), z, surface);
    }

    private boolean usesSavedBiomeEnvironment() {
        if (hasGenerationRuntimeScope() || generationHistoryRuntimeRouter == null) {
            return false;
        }
        IrisContext context = IrisContext.get();
        return context == null || context.getEngine() != this || context.getChunkContext() == null;
    }

    @BlockCoordinates
    @Override
    public SubterrainCell getSubterrainCell(int x, int y, int z) {
        EngineThreadState.Frame frame = threadState.current();
        GenerationHistoryRuntimeRouter router = generationHistoryRuntimeRouter;
        if ((frame == null || frame.binding == null) && router != null) {
            Optional<SubterrainCell> saved = router.biomes()
                    .subterrainCell(x, y + targetIn(frame).getWorld().minHeight(), z);
            if (saved.isPresent()) {
                return saved.get();
            }
        }
        if (frame == null || frame.assembly == null && (frame.environment == null || frame.binding != null)) {
            GenerationRuntime current = selectedGenerationRuntime(frame);
            if (current == null) {
                return SubterrainCell.OUTSIDE;
            }
            SubterrainPlanner planner = admittedSubterrainPlanner(current.complex(), current.dimension());
            return planner == null ? SubterrainCell.OUTSIDE
                    : planner.sample(x, y + current.target().getWorld().minHeight(), z);
        }
        SubterrainPlanner planner = subterrainPlannerIn(frame);
        return planner == null ? SubterrainCell.OUTSIDE
                : planner.sample(x, y + targetIn(frame).getWorld().minHeight(), z);
    }

    @ChunkCoordinates
    public SubterrainChunkCells subterrainChunkCells(int chunkX, int chunkZ) {
        EngineThreadState.Frame frame = threadState.current();
        if ((frame == null || frame.binding == null) && generationHistoryRuntimeRouter != null) {
            return SubterrainChunkCells.delegated(this);
        }
        SubterrainPlanner planner = subterrainPlannerIn(frame);
        return SubterrainChunkCells.planned(this, planner, chunkX, chunkZ,
                planner == null ? 0 : targetIn(frame).getWorld().minHeight());
    }

    private SubterrainPlanner subterrainPlannerIn(EngineThreadState.Frame frame) {
        IrisComplex complex = complexIn(frame);
        return complex == null ? null : admittedSubterrainPlanner(complex, dimensionIn(frame));
    }

    private SubterrainPlanner admittedSubterrainPlanner(IrisComplex complex, IrisDimension dimension) {
        if (complex == null || dimension == null) {
            return null;
        }
        SubterrainGate gate = subterrainGate;
        if (gate == null || gate.dimension() != dimension) {
            gate = new SubterrainGate(dimension, SubterrainChunkCells.admits(dimension));
            subterrainGate = gate;
        }
        return gate.admitted() ? complex.getSubterrainPlanner() : null;
    }

    @ChunkCoordinates
    @Override
    public boolean subterrainAbsentInChunk(int chunkX, int chunkZ) {
        if (!hasGenerationRuntimeScope() && generationHistoryRuntimeRouter != null) {
            return false;
        }
        return Engine.super.subterrainAbsentInChunk(chunkX, chunkZ);
    }

    @BlockCoordinates
    @Override
    public IrisBiome getSubterrainBiome(int x, int y, int z) {
        SubterrainCell cell = getSubterrainCell(x, y, z);
        if (!cell.occupied() || cell.room().biome().isEmpty()) {
            return null;
        }
        Optional<BiomeEnvironment> saved = resolveSavedBiomeEnvironment(x, y, z, false);
        IrisData data = saved.isPresent() ? saved.get().data() : getData();
        return data.getBiomeLoader().load(cell.room().biome());
    }

    @BlockCoordinates
    @Override
    public IrisBiome getBiome(int x, int y, int z) {
        Optional<BiomeEnvironment> saved = resolveSavedBiomeEnvironment(x, y, z, false);
        if (saved.isPresent()) {
            return saved.get().biome();
        }
        try (GenerationHistoryRuntimeRouter.CoordinateScope ignored =
                     openGenerationHistoryReadScope(x, z, "resolve a biome")) {
            return Engine.super.getBiome(x, y, z);
        }
    }

    @BlockCoordinates
    @Override
    public IrisBiome getBiomeOrMantle(int x, int y, int z) {
        Optional<BiomeEnvironment> saved = resolveSavedBiomeEnvironment(x, y, z, false);
        if (saved.isPresent()) {
            return saved.get().biome();
        }
        try (GenerationHistoryRuntimeRouter.CoordinateScope ignored =
                     openGenerationHistoryReadScope(x, z, "resolve a biome or mantle biome")) {
            return Engine.super.getBiomeOrMantle(x, y, z);
        }
    }

    @BlockCoordinates
    @Override
    public void getBiomeOrMantleColumn(int x, int z, int step, SubterrainChunkCells subterrain, IrisBiome[] biomes, IrisRegion[] regions) {
        if (usesSavedBiomeEnvironment()) {
            for (int index = 0; index < biomes.length; index++) {
                biomes[index] = getBiomeOrMantle(x, index * step, z);
                regions[index] = getRegion(x, index * step, z);
            }
            return;
        }
        try (GenerationHistoryRuntimeRouter.CoordinateScope ignored =
                     openGenerationHistoryReadScope(x, z, "resolve a biome or mantle biome column")) {
            Engine.super.getBiomeOrMantleColumn(x, z, step, subterrain, biomes, regions);
        }
    }

    @BlockCoordinates
    @Override
    public IrisRegion getRegion(int x, int z) {
        Optional<BiomeEnvironment> saved = resolveSavedBiomeEnvironment(x, 0, z, true);
        if (saved.isPresent()) {
            return saved.get().region();
        }
        try (GenerationHistoryRuntimeRouter.CoordinateScope ignored =
                     openGenerationHistoryReadScope(x, z, "resolve a region")) {
            return Engine.super.getRegion(x, z);
        }
    }

    @BlockCoordinates
    @Override
    public IrisRegion getRegion(int x, int y, int z) {
        Optional<BiomeEnvironment> saved = resolveSavedBiomeEnvironment(x, y, z, false);
        if (saved.isPresent()) {
            return saved.get().region();
        }
        try (GenerationHistoryRuntimeRouter.CoordinateScope ignored =
                     openGenerationHistoryReadScope(x, z, "resolve a vertical region")) {
            return Engine.super.getRegion(x, y, z);
        }
    }

    @BlockCoordinates
    @Override
    public IrisBiome getCaveOrMantleBiome(int x, int y, int z) {
        Optional<BiomeEnvironment> saved = resolveSavedBiomeEnvironment(x, y, z, false);
        if (saved.isPresent()) {
            return saved.get().biome();
        }
        try (GenerationHistoryRuntimeRouter.CoordinateScope ignored =
                     openGenerationHistoryReadScope(x, z, "resolve a cave or mantle biome")) {
            return Engine.super.getCaveOrMantleBiome(x, y, z);
        }
    }

    @BlockCoordinates
    @Override
    public IrisBiome getCaveBiome(int x, int z) {
        if (usesSavedBiomeEnvironment()) {
            Optional<BiomeEnvironment> saved = generationHistoryRuntimeRouter.biomes().resolveCaveBase(x, z);
            if (saved.isPresent()) {
                return saved.get().biome();
            }
        }
        if (usesScopedNaturalTerrain()) {
            return Engine.super.getCaveBiome(x, z);
        }
        try (GenerationHistoryRuntimeRouter.CoordinateScope ignored =
                     openGenerationHistoryReadScope(x, z, "resolve a cave biome")) {
            return Engine.super.getCaveBiome(x, z);
        }
    }

    @BlockCoordinates
    @Override
    public IrisBiome getCaveBiome(int x, int y, int z) {
        return getCaveBiome(x, y, z, null);
    }

    @BlockCoordinates
    @Override
    public IrisBiome getCaveBiome(
            int x,
            int y,
            int z,
            IrisDimensionCarvingResolver.State state
    ) {
        Optional<BiomeEnvironment> saved = resolveSavedBiomeEnvironment(x, y, z, false);
        if (saved.isPresent()) {
            return saved.get().biome();
        }
        if (usesScopedNaturalTerrain()) {
            return Engine.super.getCaveBiome(x, y, z, state);
        }
        try (GenerationHistoryRuntimeRouter.CoordinateScope ignored =
                     openGenerationHistoryReadScope(x, z, "resolve a vertical cave biome")) {
            return Engine.super.getCaveBiome(x, y, z, state);
        }
    }

    @BlockCoordinates
    @Override
    public IrisBiome getSurfaceBiome(int x, int z) {
        Optional<BiomeEnvironment> saved = resolveSavedBiomeEnvironment(x, 0, z, true);
        if (saved.isPresent()) {
            return saved.get().biome();
        }
        if (usesScopedNaturalTerrain()) {
            return Engine.super.getSurfaceBiome(x, z);
        }
        try (GenerationHistoryRuntimeRouter.CoordinateScope ignored =
                     openGenerationHistoryReadScope(x, z, "resolve a surface biome")) {
            return Engine.super.getSurfaceBiome(x, z);
        }
    }

    @BlockCoordinates
    @Override
    public double getSlope(int x, int z) {
        try (GenerationHistoryRuntimeRouter.CoordinateScope ignored =
                     openGenerationHistoryReadScope(x, z, "resolve terrain slope")) {
            return Engine.super.getSlope(x, z);
        }
    }

    @BlockCoordinates
    @Override
    public int getHeight(int x, int z) {
        return getHeight(x, z, true);
    }

    @BlockCoordinates
    @Override
    public int getHeight(int x, int z, boolean ignoreFluid) {
        try (GenerationHistoryRuntimeRouter.CoordinateScope ignored =
                     openGenerationHistoryReadScope(x, z, "resolve terrain height")) {
            return Engine.super.getHeight(x, z, ignoreFluid);
        }
    }

    @ChunkCoordinates
    @Override
    public Set<String> getObjectsAt(int x, int z) {
        Optional<ChunkGenerationSemantics> recorded = recordedChunkSemantics(x, z);
        if (recorded.isPresent()) {
            return recorded.get().objectKeys();
        }
        try (GenerationHistoryRuntimeRouter.CoordinateScope ignored =
                     openGenerationHistoryReadScope(x << 4, z << 4, "resolve chunk objects")) {
            return getMantle().guessObjects(x, z);
        }
    }

    @ChunkCoordinates
    @Override
    public Set<ChunkGenerationSemantics.PointOfInterest> getPOIsAt(int chunkX, int chunkZ) {
        Optional<ChunkGenerationSemantics> recorded = recordedChunkSemantics(chunkX, chunkZ);
        if (recorded.isPresent()) {
            return new HashSet<>(recorded.get().pointsOfInterest());
        }
        try (GenerationHistoryRuntimeRouter.CoordinateScope ignored =
                     openGenerationHistoryReadScope(
                             chunkX << 4, chunkZ << 4, "resolve chunk points of interest")) {
            Set<ChunkGenerationSemantics.PointOfInterest> pois = new HashSet<>();
            getMantle().getMantle().iterateChunk(
                    chunkX,
                    chunkZ,
                    MatterStructurePOI.class,
                    (x, y, z, data) -> pois.add(new ChunkGenerationSemantics.PointOfInterest(data.getType(), new ChunkGenerationSemantics.BlockPosition(
                            Math.addExact(Math.multiplyExact(chunkX, 16), x), y,
                            Math.addExact(Math.multiplyExact(chunkZ, 16), z)))));
            return pois;
        }
    }

    private Optional<ChunkGenerationSemantics> recordedChunkSemantics(int chunkX, int chunkZ) {
        GenerationHistoryRuntimeRouter router = getGenerationHistoryRuntimeRouter().orElse(null);
        return router == null ? Optional.empty()
                : router.history().semantics(chunkX, chunkZ).filter(ChunkGenerationSemantics::sealed);
    }

    @Override
    public void hotload() {
        hotloader.hotload();
    }

    public void configureStudioGenerationSource(Path source) {
        if (!studio) {
            throw new IllegalStateException("An authoring pack source requires a Studio engine.");
        }
        Path required = Objects.requireNonNull(source, "Studio generation source").toAbsolutePath().normalize();
        synchronized (lifecycleLock) {
            requireRunning("configure the Studio authoring pack");
            if (studioGenerationSource != null && !studioGenerationSource.equals(required)) {
                throw new IllegalStateException("The Studio authoring pack is already configured.");
            }
            studioGenerationSource = required;
        }
    }

    public Path getStudioGenerationSource() {
        return Objects.requireNonNull(studioGenerationSource, "Studio authoring pack is not configured");
    }

    @Override
    public Path getPackSource() {
        Path source = studioGenerationSource;
        return source == null ? getData().getDataFolder().toPath() : source;
    }

    public void hotloadComplex() {
        hotloader.hotloadComplex();
    }

    public void hotloadSilently() {
        hotloader.hotloadSilently();
    }

    void prepareRuntimeHotload() {
        nativeStructureVolumeMemo.clear();
        platformHooks.prepareRuntimeHotload(this);
    }

    @Override
    public KList<NativeStructureVolume> getNativeStructureVolumes(int minX, int minZ, int maxX, int maxZ) {
        if (!nativeStructureVolumeQueriesEnabled.get()) {
            return NativeStructureVolume.NONE;
        }
        int minimumX = Math.min(minX, maxX);
        int maximumX = Math.max(minX, maxX);
        int minimumZ = Math.min(minZ, maxZ);
        int maximumZ = Math.max(minZ, maxZ);
        int fromChunkX = minimumX >> 4;
        int toChunkX = maximumX >> 4;
        int fromChunkZ = minimumZ >> 4;
        int toChunkZ = maximumZ >> 4;
        KList<NativeStructureVolume> matches = null;
        for (int chunkX = fromChunkX; chunkX <= toChunkX; chunkX++) {
            for (int chunkZ = fromChunkZ; chunkZ <= toChunkZ; chunkZ++) {
                int chunkMinimumX = chunkX << 4;
                int chunkMinimumZ = chunkZ << 4;
                int queryMinimumX = Math.max(minimumX, chunkMinimumX);
                int queryMaximumX = Math.min(maximumX, chunkMinimumX + 15);
                int queryMinimumZ = Math.max(minimumZ, chunkMinimumZ);
                int queryMaximumZ = Math.min(maximumZ, chunkMinimumZ + 15);
                try (GenerationHistoryRuntimeRouter.CoordinateScope ignored =
                             openGenerationHistoryReadScope(
                                     chunkMinimumX,
                                     chunkMinimumZ,
                                     "resolve native structure volumes")) {
                    KList<NativeStructureVolume> resolved = nativeStructureVolumeMemo.volumes(
                            this,
                            platformHooks,
                            queryMinimumX,
                            queryMinimumZ,
                            queryMaximumX,
                            queryMaximumZ);
                    for (NativeStructureVolume volume : resolved) {
                        if (!volume.intersectsInfluenceRect(minimumX, minimumZ, maximumX, maximumZ)) {
                            continue;
                        }
                        if (matches == null) {
                            matches = new KList<>();
                        }
                        if (!matches.contains(volume)) {
                            matches.add(volume);
                        }
                    }
                }
            }
        }
        return matches == null ? NativeStructureVolume.NONE : matches;
    }

    public void setNativeStructureVolumeQueriesEnabled(boolean enabled) {
        if (!enabled) {
            nativeStructureVolumeQueriesEnabled.set(false);
            nativeStructureVolumeMemo.clear();
            return;
        }
        nativeStructureVolumeMemo.clear();
        nativeStructureVolumeQueriesEnabled.set(true);
        // Sites judged without the native structures may stand on one.
        IrisStructureLocator.invalidate(this);
        IrisStructureComponent structures = structureComponent();
        if (structures != null) {
            structures.forgetSites();
        }
    }

    @Override
    public IrisEngineData getEngineData() {
        return engineDataStore.getEngineData();
    }

    @Override
    public int getGenerated() {
        return generated.get();
    }

    @Override
    public double getGeneratedPerSecond() {
        return metricsReport.getGeneratedPerSecond();
    }

    @Override
    public boolean isStudio() {
        return studio;
    }

    @Override
    public boolean isPreview() {
        return initializationMode == InitializationMode.PREVIEW;
    }

    @Override
    public int getBlockUpdatesPerSecond() {
        return buds.get();
    }

    public void printMetrics(Consumer<String> output) {
        metricsReport.printMetrics(output);
    }

    @Override
    public void close() {
        shutdownSequence.close();
    }

    public GenerationHistoryRuntimeRouter attachGenerationHistory(
            GenerationHistory history,
            GenerationBoundarySignatureSampler signatureSampler
    ) throws IOException {
        return GenerationHistoryRuntimeRouter.attachAndPromotePending(this, history, signatureSampler);
    }

    public GenerationHistoryRuntimeRouter attachGenerationHistory(
            GenerationHistory history,
            GenerationBoundarySignatureSampler signatureSampler,
            int transitionWidthBlocks
    ) throws IOException {
        return GenerationHistoryRuntimeRouter.attachAndPromotePending(
                this,
                history,
                signatureSampler,
                transitionWidthBlocks
        );
    }

    public Optional<GenerationHistoryRuntimeRouter> getGenerationHistoryRuntimeRouter() {
        return Optional.ofNullable(generationHistoryRuntimeRouter);
    }

    public GenerationHistoryRuntimeRouter.CoordinateScope openGenerationHistoryCoordinateScope(
            int blockX,
            int blockZ
    ) throws IOException {
        GenerationHistoryRuntimeRouter router = generationHistoryRuntimeRouter;
        if (router != null) {
            return router.openCoordinateScope(blockX, blockZ);
        }
        if (!generationHistoryRoutingRequired) {
            return null;
        }
        router = generationHistoryRuntimeRouter;
        if (router == null) {
            throw new IllegalStateException("Iris generation-history runtime router is detached.");
        }
        return router.openCoordinateScope(blockX, blockZ);
    }

    public boolean hasGenerationRuntimeScope() {
        return threadState.binding() != null;
    }

    public boolean hasGenerationHistoryRouting() {
        return generationHistoryRuntimeRouter != null || generationHistoryRoutingRequired;
    }

    private boolean usesScopedNaturalTerrain() {
        return hasGenerationRuntimeScope() && getComplex().isNaturalTerrainContext();
    }

    private GenerationHistoryRuntimeRouter.CoordinateScope openGenerationHistoryReadScope(
            int blockX,
            int blockZ,
            String operation
    ) {
        try {
            GenerationHistoryRuntimeRouter router = generationHistoryRuntimeRouter;
            if (router == null) {
                return openGenerationHistoryCoordinateScope(blockX, blockZ);
            }
            return router.canBorrowReadScope(blockX, blockZ) ? null : router.openReadScope(blockX, blockZ);
        } catch (IOException failure) {
            throw new IllegalStateException("Unable to " + operation + " through Iris generation history at "
                    + blockX + "," + blockZ + ".", failure);
        }
    }

    public void attachGenerationHistoryRuntimeRouter(GenerationHistoryRuntimeRouter router) {
        GenerationHistoryRuntimeRouter required = Objects.requireNonNull(router, "generation-history runtime router");
        if (required.engine() != this) {
            throw new IllegalArgumentException("Generation-history runtime router belongs to a different Iris engine.");
        }
        synchronized (lifecycleLock) {
            requireRunning("attach a generation-history runtime router");
            synchronized (generationHistoryRuntimeRouterLock) {
                if (generationHistoryRuntimeRouter != null) {
                    throw new IllegalStateException("Iris engine already has a generation-history runtime router.");
                }
                shutdownSequence.retainGenerationHistory(required.history());
                generationHistoryRuntimeRouter = required;
                generationHistoryRoutingRequired = true;
            }
        }
    }

    public void detachGenerationHistoryRuntimeRouter(GenerationHistoryRuntimeRouter router) {
        synchronized (generationHistoryRuntimeRouterLock) {
            if (generationHistoryRuntimeRouter == router) {
                generationHistoryRuntimeRouter = null;
            }
        }
    }

    void closeAttachedGenerationHistoryRuntimeRouter() {
        GenerationHistoryRuntimeRouter attached;
        synchronized (generationHistoryRuntimeRouterLock) {
            attached = generationHistoryRuntimeRouter;
            if (attached == null) {
                return;
            }
        }
        attached.close();
        synchronized (generationHistoryRuntimeRouterLock) {
            if (generationHistoryRuntimeRouter == attached) {
                generationHistoryRuntimeRouter = null;
            }
        }
    }

    boolean beginShutdown() {
        synchronized (lifecycleLock) {
            if (closed) {
                return false;
            }
            lifecycleState = LifecycleState.CLOSING;
            closing.set(true);
            return true;
        }
    }

    public GenerationRuntimeBinding getActiveGenerationRuntimeBinding() {
        EngineRuntime current = runtimeBuilder.requireRuntime("capture the active generation runtime");
        return new GenerationRuntimeBinding(this, current.generation());
    }

    public GenerationRuntimeBinding captureGenerationRuntimeBinding() {
        GenerationRuntimeBinding scoped = threadState.binding();
        return scoped == null ? getActiveGenerationRuntimeBinding() : scoped;
    }

    public GenerationRuntimeScope openGenerationRuntimeScope(GenerationRuntimeBinding binding) {
        GenerationRuntimeBinding required = Objects.requireNonNull(binding, "generation runtime binding");
        synchronized (lifecycleLock) {
            if (required.engine != this) {
                throw new IllegalArgumentException("Generation runtime binding belongs to a different Iris engine.");
            }
            if (retiringGenerationRuntimes.contains(required.runtime)) {
                throw new GenerationClosedException("Iris generation runtime binding is retiring.");
            }
            if (!isGenerationRuntimeBindingLive(required)) {
                throw new GenerationClosedException("Iris generation runtime binding is closed or no longer owned.");
            }
            return threadState.open(required);
        }
    }

    public GenerationRuntimeScope openOwningGenerationRuntimeScope(IrisComplex complex) {
        Objects.requireNonNull(complex, "complex");
        synchronized (lifecycleLock) {
            GenerationRuntime owner = owningGenerationRuntime(complex);
            if (owner == null || retiringGenerationRuntimes.contains(owner)) {
                return null;
            }
            return threadState.open(new GenerationRuntimeBinding(this, owner));
        }
    }

    private GenerationRuntime owningGenerationRuntime(IrisComplex complex) {
        EngineRuntime current = runtime;
        if (current != null && current.generation().complex() == complex) {
            return current.generation();
        }
        synchronized (detachedGenerationRuntimes) {
            for (GenerationRuntime detached : detachedGenerationRuntimes) {
                if (detached.complex() == complex) {
                    return detached;
                }
            }
        }
        return null;
    }

    public GenerationRuntimeBinding buildDetachedGenerationRuntime(
            EngineTarget runtimeTarget,
            Path mantleStorageDirectory
    ) {
        return buildDetachedGenerationRuntime(
                runtimeTarget,
                mantleStorageDirectory,
                GenerationKernelRegistry.standard().current(),
                null);
    }

    public GenerationRuntimeBinding buildDetachedGenerationRuntime(
            EngineTarget runtimeTarget,
            Path mantleStorageDirectory,
            TransitionGenerationPlan transitionPlan
    ) {
        return buildDetachedGenerationRuntime(
                runtimeTarget,
                mantleStorageDirectory,
                GenerationKernelRegistry.standard().current(),
                transitionPlan);
    }

    public GenerationRuntimeBinding buildDetachedGenerationRuntime(
            EngineTarget runtimeTarget,
            Path mantleStorageDirectory,
            GenerationKernelRegistry.Version kernelVersion,
            TransitionGenerationPlan transitionPlan
    ) {
        EngineTarget requiredTarget = Objects.requireNonNull(runtimeTarget, "detached generation target");
        Path requiredMantleStorageDirectory = IrisEngineMantle.normalizeStorageDirectory(mantleStorageDirectory);
        synchronized (lifecycleLock) {
            requireGenerationRuntimeMutation("build a detached generation runtime");
            GenerationRuntime active = runtime.generation();
            if (requiredTarget.getWorld() != active.target().getWorld()) {
                throw new IllegalArgumentException("Detached generation runtime must target this Iris world.");
            }
            IrisData detachedData = requiredTarget.getData();
            if (detachedData == active.data()) {
                throw new IllegalArgumentException("Detached generation runtime requires a detached Iris data loader.");
            }
            if (requiredMantleStorageDirectory.equals(active.mantleStorageDirectory())) {
                throw new IllegalArgumentException("Detached generation runtime requires an exclusive mantle storage directory.");
            }
            for (GenerationRuntime detached : detachedGenerationRuntimes) {
                if (detached.data() == detachedData) {
                    throw new IllegalArgumentException("Detached Iris data loader already belongs to a generation runtime.");
                }
                if (detached.mantleStorageDirectory().equals(requiredMantleStorageDirectory)) {
                    throw new IllegalArgumentException("Mantle storage directory already belongs to a detached generation runtime.");
                }
            }
            GenerationRuntime detached = null;
            try {
                detachedData.registerEngine(this);
                GenerationKernelRegistry.Version requiredKernelVersion = Objects.requireNonNull(
                        kernelVersion,
                        "generation kernel version");
                detached = transitionPlan == null
                        && requiredKernelVersion.equals(GenerationKernelRegistry.standard().current())
                        ? runtimeBuilder.buildDetachedGenerationRuntime(
                                requiredTarget,
                                requiredMantleStorageDirectory)
                        : runtimeBuilder.buildDetachedGenerationRuntime(
                                requiredTarget,
                                requiredMantleStorageDirectory,
                                requiredKernelVersion,
                                transitionPlan);
                detachedGenerationRuntimes.add(detached);
                return new GenerationRuntimeBinding(this, detached);
            } catch (Throwable e) {
                Throwable cleanupFailure = detached == null
                        ? shutdownSequence.closeDetachedTarget(requiredTarget, null)
                        : shutdownSequence.closeDetachedGenerationRuntime(detached, null);
                if (cleanupFailure != null) {
                    e.addSuppressed(cleanupFailure);
                }
                throw EngineShutdownSequence.propagate(e);
            }
        }
    }

    public void closeDetachedGenerationRuntime(GenerationRuntimeBinding binding) {
        GenerationRuntimeBinding required = Objects.requireNonNull(binding, "detached generation runtime binding");
        GenerationRuntime retired;
        EngineShutdownSequence.DetachedRuntimeClose retirement;
        synchronized (lifecycleLock) {
            if (required.engine != this) {
                throw new IllegalArgumentException("Generation runtime binding belongs to a different Iris engine.");
            }
            EngineRuntime current = runtime;
            if (current != null && current.generation() == required.runtime) {
                throw new IllegalArgumentException("The active Iris generation runtime cannot be closed as detached.");
            }
            if (!detachedGenerationRuntimes.contains(required.runtime)) {
                return;
            }
            retired = required.runtime;
            retirement = shutdownSequence.claimDetachedRuntimeClose(retired, true);
        }
        Throwable failure = null;
        try {
            failure = retireGenerationRuntimeCaches(retired.cacheId(), null);
            failure = shutdownSequence.closeDetachedGenerationRuntime(retired, failure);
        } catch (Throwable closeFailure) {
            failure = EngineShutdownSequence.appendFailure(failure, closeFailure);
        } finally {
            shutdownSequence.finishDetachedRuntimeClose(retired, retirement, failure);
        }
        if (failure != null) {
            throw new IllegalStateException("Failed to close a detached Iris generation runtime.", failure);
        }
    }

    public void addGenerationRuntimeRetirementListener(IntConsumer listener) {
        generationRuntimeRetirementListeners.add(Objects.requireNonNull(listener, "generation runtime retirement listener"));
    }

    public void removeGenerationRuntimeRetirementListener(IntConsumer listener) {
        generationRuntimeRetirementListeners.remove(listener);
    }

    Throwable retireGenerationRuntimeCaches(int runtimeId, Throwable failure) {
        nativeStructureVolumeMemo.evictRuntime(runtimeId);
        for (IntConsumer listener : generationRuntimeRetirementListeners) {
            try {
                listener.accept(runtimeId);
            } catch (Throwable listenerFailure) {
                if (failure == null) {
                    failure = listenerFailure;
                } else if (failure != listenerFailure) {
                    failure.addSuppressed(listenerFailure);
                }
            }
        }
        return failure;
    }

    public void setDefaultGenerationRuntime(GenerationRuntimeBinding binding) {
        GenerationRuntimeBinding required = Objects.requireNonNull(binding, "generation runtime binding");
        synchronized (lifecycleLock) {
            requireGenerationRuntimeMutation("select the default generation runtime");
            if (required.engine != this) {
                throw new IllegalArgumentException("Generation runtime binding belongs to a different Iris engine.");
            }
            EngineRuntime current = runtime;
            GenerationRuntime previous = current.generation();
            if (previous == required.runtime) {
                return;
            }
            if (!detachedGenerationRuntimes.contains(required.runtime)) {
                throw new IllegalStateException("Default Iris generation runtime must be live and engine-owned.");
            }
            if (retiringGenerationRuntimes.contains(required.runtime)) {
                throw new IllegalStateException("Default Iris generation runtime cannot be retiring.");
            }
            detachedGenerationRuntimes.add(previous);
            detachedGenerationRuntimes.remove(required.runtime);
            runtime = current.withGeneration(required.runtime);
            publishedTarget = required.runtime.target();
            nativeStructureVolumeMemo.clear();
            previous.complex().closeHydrologyPlanStore();
            required.runtime.complex().openHydrologyPlanStore();
        }
    }

    private boolean isPregeneratorActiveForThisWorld() {
        return platformHooks.isPregeneratorActive(this);
    }

    void savePrefetchOnce() {
        if (!isPreview() && prefetchSaveStarted.compareAndSet(false, true)) {
            try {
                getData().savePrefetch(this);
            } catch (Throwable e) {
                prefetchSaveStarted.set(false);
                throw EngineShutdownSequence.propagate(e);
            }
        }
    }

    @Override
    public SeedManager getSeedManager() {
        EngineThreadState.Frame frame = threadState.current();
        RuntimeAssembly assembly = frame == null ? null : frame.assembly;
        if (assembly != null) {
            return assembly.seedManager;
        }
        GenerationRuntime current = selectedGenerationRuntime(frame);
        return current == null ? seedManager : current.seedManager();
    }

    @Override
    public void setLandBeards(LandRuntime.Beards beards) {
        landBeards = beards;
        IrisComplex complex = getComplex();
        if (complex != null) {
            complex.forgetLand();
        }
    }

    @Override
    public IrisComplex getComplex() {
        return complexIn(threadState.current());
    }

    @Override
    public PackRuntime getPackRuntime() {
        EngineThreadState.Frame frame = threadState.current();
        RuntimeAssembly assembly = frame == null ? null : frame.assembly;
        if (assembly != null) {
            return assembly.packRuntime;
        }
        GenerationRuntime current = selectedGenerationRuntime(frame);
        return current == null ? null : current.packRuntime();
    }

    private IrisComplex complexIn(EngineThreadState.Frame frame) {
        RuntimeAssembly assembly = frame == null ? null : frame.assembly;
        if (assembly != null && assembly.complex != null) {
            return assembly.complex;
        }
        GenerationRuntime current = selectedGenerationRuntime(frame);
        return current == null ? null : current.complex();
    }

    @Override
    public EngineTarget getTarget() {
        return targetIn(threadState.current());
    }

    private EngineTarget targetIn(EngineThreadState.Frame frame) {
        RuntimeAssembly assembly = frame == null ? null : frame.assembly;
        if (assembly != null) {
            return assembly.target;
        }
        GenerationRuntime current = selectedGenerationRuntime(frame);
        return current == null ? publishedTarget : current.target();
    }

    @Override
    public IrisData getData() {
        EngineThreadState.Frame frame = threadState.current();
        if (frame != null) {
            BiomeEnvironmentBinding environment = frame.environment;
            if (environment != null && frame.binding == null) {
                return environment.environment.data();
            }
            RuntimeAssembly assembly = frame.assembly;
            if (assembly != null) {
                return assembly.target.getData();
            }
        }
        GenerationRuntime current = selectedGenerationRuntime(frame);
        return current == null ? publishedTarget.getData() : current.data();
    }

    @Override
    public IrisDimension getDimension() {
        return dimensionIn(threadState.current());
    }

    private IrisDimension dimensionIn(EngineThreadState.Frame frame) {
        if (frame != null) {
            BiomeEnvironmentBinding environment = frame.environment;
            if (environment != null && frame.binding == null) {
                return environment.environment.dimension();
            }
            RuntimeAssembly assembly = frame.assembly;
            if (assembly != null) {
                return assembly.target.getDimension();
            }
        }
        GenerationRuntime current = selectedGenerationRuntime(frame);
        return current == null ? publishedTarget.getDimension() : current.dimension();
    }

    @Override
    public EngineMantle getMantle() {
        EngineThreadState.Frame frame = threadState.current();
        RuntimeAssembly assembly = frame == null ? null : frame.assembly;
        if (assembly != null && assembly.mantle != null) {
            return assembly.mantle;
        }
        GenerationRuntime current = selectedGenerationRuntime(frame);
        return current == null ? null : current.mantle();
    }

    @Override
    public EngineMode getMode() {
        RuntimeAssembly assembly = threadState.assembly();
        if (assembly != null && assembly.mode != null) {
            return assembly.mode;
        }
        GenerationRuntime current = requireSelectedGenerationRuntime("access the engine mode");
        return current.mode();
    }

    @Override
    public EngineEffects getEffects() {
        RuntimeAssembly assembly = threadState.assembly();
        if (assembly != null && assembly.effects != null) {
            return assembly.effects;
        }
        EngineRuntime current = runtime;
        return current == null ? null : current.effects();
    }

    @Override
    public EngineWorldManager getWorldManager() {
        RuntimeAssembly assembly = threadState.assembly();
        if (assembly != null && assembly.worldManager != null) {
            return assembly.worldManager;
        }
        EngineRuntime current = runtime;
        return current == null ? null : current.worldManager();
    }

    @Override
    public UpperDimensionContext getUpperContext() {
        EngineThreadState.Frame frame = threadState.current();
        RuntimeAssembly assembly = frame == null ? null : frame.assembly;
        if (assembly != null) {
            return assembly.upperContext;
        }
        GenerationRuntime current = selectedGenerationRuntime(frame);
        return current == null ? null : current.upperContext();
    }

    @Override
    public DimensionStackContext getDimensionStackContext() {
        EngineThreadState.Frame frame = threadState.current();
        RuntimeAssembly assembly = frame == null ? null : frame.assembly;
        if (assembly != null) {
            return assembly.dimensionStackContext;
        }
        GenerationRuntime current = selectedGenerationRuntime(frame);
        return current == null ? null : current.dimensionStackContext();
    }

    @Override
    public CompletableFuture<Long> getHash32() {
        RuntimeAssembly assembly = threadState.assembly();
        if (assembly != null && assembly.hash32 != null) {
            return assembly.hash32;
        }
        GenerationRuntime current = requireSelectedGenerationRuntime("access the pack hash");
        return current.hash32();
    }

    @Override
    public double getMaxBiomeObjectDensity() {
        GenerationRuntime current = selectedGenerationRuntime();
        return current == null ? 0D : current.biomeMaxes().objectDensity();
    }

    @Override
    public double getMaxBiomeLayerDensity() {
        GenerationRuntime current = selectedGenerationRuntime();
        return current == null ? 0D : current.biomeMaxes().layerDensity();
    }

    @Override
    public double getMaxBiomeDecoratorDensity() {
        GenerationRuntime current = selectedGenerationRuntime();
        return current == null ? 0D : current.biomeMaxes().decoratorDensity();
    }

    @Override
    public boolean isClosed() {
        return closed;
    }

    public boolean isClosing() {
        return closing.get();
    }

    @Override
    public boolean isShuttingDown() {
        LifecycleState state = lifecycleState;
        return closed || state == LifecycleState.CLOSING
                || state == LifecycleState.CLOSED || state == LifecycleState.FAILED;
    }

    @Override
    public void recycle() {
        if (closing.get() || closed) {
            return;
        }
        if (!cleanLatch.flip()) {
            return;
        }

        if (cleaning.get()) {
            cleanLatch.flipDown();
            return;
        }

        cleaning.set(true);

        if (!backgroundTasks.scheduleTrackedTask(() -> {
            try {
                getData().getObjectLoader().clean();
            } catch (Throwable e) {
                IrisLogging.reportError(e);
                IrisLogging.error("Cleanup failed! Enable debug to see stacktrace.");
            }

            cleaning.lazySet(false);
        })) {
            cleaning.set(false);
        }
    }

    @BlockCoordinates
    @Override
    public void generate(int x, int z, Hunk<NativeBlockState> vblocks, Hunk<NativeBiome> vbiomes, boolean multicore) throws WrongEngineBroException {
        generateChunk(x, z, session -> {
            PrecisionStopwatch p = PrecisionStopwatch.start();
            Hunk<NativeBlockState> blocks = listening(x, z, vblocks);
            if (!drawCrossSection(x, z, blocks)) {
                getMode().generate(x, z, blocks, vbiomes, multicore, session);
            }
            finishChunk(x, z, p);
            return null;
        });
    }

    @BlockCoordinates
    @Override
    public @Nullable ChunkContext generateLand(int x, int z, Hunk<NativeBlockState> vblocks, Hunk<NativeBiome> vbiomes, BooleanSupplier stopped) throws WrongEngineBroException {
        return generateChunk(x, z, session -> {
            PrecisionStopwatch p = PrecisionStopwatch.start();
            Hunk<NativeBlockState> blocks = listening(x, z, vblocks);
            if (drawCrossSection(x, z, blocks)) {
                finishChunk(x, z, p);
                return null;
            }
            return getMode().generateLand(x, z, blocks, vbiomes, false, session, stopped);
        });
    }

    @Override
    public void generateContent(ChunkContext land, Hunk<NativeBlockState> vblocks, Hunk<NativeBiome> vbiomes) throws WrongEngineBroException {
        int x = land.getX();
        int z = land.getZ();
        generateChunk(x, z, session -> {
            if (session != land.getGenerationSessionId()) {
                throw new GenerationSessionException("The terrain of chunk " + (x >> 4) + "," + (z >> 4) + " is from an earlier session.");
            }
            PrecisionStopwatch p = PrecisionStopwatch.start();
            getMode().generateContent(x, z, listening(x, z, vblocks), vbiomes, false, land);
            finishChunk(x, z, p);
            return null;
        });
    }

    private <T> T generateChunk(int x, int z, ChunkWork<T> work) throws WrongEngineBroException {
        awaitGenerationCacheWarm();
        if (platformHooks.shouldRefuseGeneration(this)) {
            refuseMaintenanceGeneration(x >> 4, z >> 4);
        }
        try (GenerationCores.Scope core = GenerationCores.ofMachine().generating();
             GenerationHistoryRuntimeRouter.CoordinateScope historyScope =
                     openGenerationHistoryCoordinateScope(x, z);
             GenerationSessionLease lease = acquireGenerationLease("chunk_generate");
             IrisContext.Scope generationScope = IrisContext.open(this, lease.sessionId(), null)) {
            prepareNearby(x >> 4, z >> 4);
            return work.generate(lease.sessionId());
        } catch (GenerationSessionException | GenerationStoppedException e) {
            throw e;
        } catch (Throwable e) {
            fail("Failed to generate " + x + ", " + z, e);
            if (e instanceof WrongEngineBroException wrongEngine) {
                throw wrongEngine;
            }
            throw new WrongEngineBroException("Failed to generate chunk at " + x + ", " + z + ".", e);
        }
    }

    @FunctionalInterface
    private interface ChunkWork<T> {
        T generate(long session) throws WrongEngineBroException;
    }

    private Hunk<NativeBlockState> listening(int x, int z, Hunk<NativeBlockState> blocks) {
        return new ColumnExtentListeningHunk<>(blocks, new ChunkBlockUpdateListener(this, x, z));
    }

    private boolean drawCrossSection(int x, int z, Hunk<NativeBlockState> blocks) {
        if (!getDimension().isDebugChunkCrossSections()
                || (x >> 4) % getDimension().getDebugCrossSectionsMod() != 0 && (z >> 4) % getDimension().getDebugCrossSectionsMod() != 0) {
            return false;
        }
        NativeBlockState crossSection = B.getState("CRYING_OBSIDIAN");
        for (int i = 0; i < 16; i++) {
            for (int j = 0; j < 16; j++) {
                blocks.set(i, 0, j, crossSection);
            }
        }
        return true;
    }

    private void finishChunk(int x, int z, PrecisionStopwatch p) {
        MantleChunk<Matter> chunk = getMantle().getMantle().useChunk(x >> 4, z >> 4);
        try {
            synchronized (chunk) {
                Matter section = chunk.get(0);
                if (section != null) {
                    section.deleteSlice(ObjectContinuationBundle.class);
                }
                chunk.flag(MantleFlag.REAL, true);
            }
        } finally {
            chunk.release();
        }
        getEngineData().getStatistics().generatedChunk();
        getMetrics().getTotal().put(p.getMilliseconds());
        generated.incrementAndGet();

        if (generated.get() == 661 && !isPregeneratorActiveForThisWorld()) {
            backgroundTasks.scheduleTrackedTask(this::savePrefetchOnce);
        }
    }

    private void refuseMaintenanceGeneration(int chunkX, int chunkZ) throws GenerationSessionException {
        long now = System.currentTimeMillis();
        long last = lastMaintenanceRefusalWarning.get();
        if (now - last >= MAINTENANCE_REFUSAL_WARNING_MILLIS && lastMaintenanceRefusalWarning.compareAndSet(last, now)) {
            IrisLogging.warn("Iris refused chunk " + chunkX + "," + chunkZ + " in " + getWorld().name()
                    + ": world maintenance forbids mantle generation, the chunk stays ungenerated");
        }
        throw new GenerationSessionException("Iris refused chunk " + chunkX + "," + chunkZ + " in "
                + getWorld().name() + " during world maintenance.", true);
    }

    @Override
    public GenerationSessionManager getGenerationSessions() {
        return generationSessions;
    }

    @Override
    public boolean requestSave() {
        IrisContext context = IrisContext.get();
        if (context != null && context.getEngine() == this && context.getGenerationSessionId() != 0L) {
            scheduleWorldSave();
            return true;
        }
        return EngineLifecycleTasks.run(this, "world_save_request", this::scheduleWorldSave);
    }

    private void scheduleWorldSave() {
        backgroundTasks.scheduleAdmittedTask(this, () -> NativeStructureOwnershipStore.flush(this));
        backgroundTasks.scheduleAdmittedTask(this, this::syncGenerationHistory);
        getMantle().save();
        getWorldManager().onSave();
        saveEngineData();
    }

    @Override
    public void saveEngineData() {
        if (!isPreview()) {
            engineDataStore.saveEngineData();
        }
    }

    @Override
    public void syncGenerationHistory() {
        GenerationHistoryRuntimeRouter router = getGenerationHistoryRuntimeRouter().orElse(null);
        if (router == null) {
            return;
        }
        try {
            router.history().sync();
        } catch (IOException failure) {
            throw new IllegalStateException("Unable to force Iris generation history to stable storage for "
                    + getWorld().name() + ".", failure);
        }
    }

    @Override
    public void blockUpdatedMetric() {
        bud.incrementAndGet();
    }

    @Override
    public IrisBiome getFocus() {
        if (getDimension().getFocus() == null || getDimension().getFocus().trim().isEmpty()) {
            return null;
        }

        IrisBiome focus = getData().getBiomeLoader().load(getDimension().getFocus());
        return focus == null || focus.isCompatExcluded() ? null : focus;
    }

    @Override
    public IrisRegion getFocusRegion() {
        if (getDimension().getFocusRegion() == null || getDimension().getFocusRegion().trim().isEmpty()) {
            return null;
        }

        IrisRegion focus = getData().getRegionLoader().load(getDimension().getFocusRegion());
        return focus == null || focus.isCompatExcluded() ? null : focus;
    }

    void fail(String error, Throwable e) {
        failing = true;
        IrisLogging.error(error);
        IrisLogging.reportError(e);
    }

    @Override
    public boolean hasFailed() {
        return failing;
    }

    @Override
    public int getCacheID() {
        EngineThreadState.Frame frame = threadState.current();
        RuntimeAssembly assembly = frame == null ? null : frame.assembly;
        if (assembly != null) {
            return assembly.cacheId;
        }
        GenerationRuntime current = selectedGenerationRuntime(frame);
        return current == null ? -1 : current.cacheId();
    }

    private GenerationRuntime selectedGenerationRuntime() {
        return selectedGenerationRuntime(threadState.current());
    }

    private GenerationRuntime selectedGenerationRuntime(EngineThreadState.Frame frame) {
        GenerationRuntimeBinding scoped = frame == null ? null : frame.binding;
        if (scoped != null && isGenerationRuntimeBindingLive(scoped)) {
            return scoped.runtime;
        }
        EngineRuntime current = runtime;
        return current == null ? null : current.generation();
    }

    public GenerationKernelRegistry.Version getGenerationKernelVersion() {
        RuntimeAssembly assembly = threadState.assembly();
        if (assembly != null) {
            return assembly.kernelVersion;
        }
        return requireSelectedGenerationRuntime("resolve the generation kernel version").kernelVersion();
    }

    public GenerationKernelRegistry.RuntimeKernel getGenerationRuntimeKernel() {
        RuntimeAssembly assembly = threadState.assembly();
        if (assembly != null) {
            return assembly.runtimeKernel;
        }
        return requireSelectedGenerationRuntime("resolve the executable generation kernel").runtimeKernel();
    }

    private boolean isGenerationRuntimeBindingLive(GenerationRuntimeBinding binding) {
        EngineRuntime current = runtime;
        return (current != null && current.generation() == binding.runtime)
                || detachedGenerationRuntimes.contains(binding.runtime);
    }

    private GenerationRuntime requireSelectedGenerationRuntime(String operation) {
        GenerationRuntime current = selectedGenerationRuntime();
        if (current == null) {
            throw new IllegalStateException("Cannot " + operation + " without an active Iris runtime for "
                    + getWorld().name() + ".");
        }
        return current;
    }

    void requireRunning(String operation) {
        if (closed || closing.get() || lifecycleState != LifecycleState.RUNNING || runtime == null) {
            throw new GenerationClosedException("Cannot " + operation + " while Iris engine " + getWorld().name()
                    + " is " + lifecycleState.name().toLowerCase() + ".");
        }
    }

    private void requireGenerationRuntimeMutation(String operation) {
        if (!closed && studio && studioGenerationTransition && lifecycleState == LifecycleState.HOTLOADING
                && generationHistoryRuntimeRouter != null) {
            return;
        }
        requireRunning(operation);
    }

    enum LifecycleState {
        INITIALIZING,
        RUNNING,
        HOTLOADING,
        CLOSING,
        CLOSED,
        FAILED
    }

    public enum InitializationMode {
        RUNTIME(false),
        WORLD_CREATION(false),
        STUDIO(true),
        /** A world that is deleted when it closes. See {@link Engine#isPreview()}. */
        PREVIEW(false);

        private final boolean studio;

        InitializationMode(boolean studio) {
            this.studio = studio;
        }

        public boolean studio() {
            return studio;
        }
    }

    public static final class GenerationRuntimeBinding {
        private final IrisEngine engine;
        private final GenerationRuntime runtime;

        GenerationRuntimeBinding(IrisEngine engine, GenerationRuntime runtime) {
            this.engine = Objects.requireNonNull(engine, "Iris engine");
            this.runtime = Objects.requireNonNull(runtime, "generation runtime");
        }

        public TransitionGenerationPlan transitionPlan() {
            return runtime.transitionPlan();
        }

        public GenerationKernelRegistry.Version kernelVersion() {
            return runtime.kernelVersion();
        }

        public GenerationKernelRegistry.RuntimeKernel runtimeKernel() {
            return runtime.runtimeKernel();
        }

        public EngineTarget target() {
            return runtime.target();
        }

        public Path mantleStorageDirectory() {
            return runtime.mantleStorageDirectory();
        }

        public int runtimeId() {
            return runtime.cacheId();
        }
    }

    public static final class GenerationRuntimeScope implements AutoCloseable {
        private final EngineThreadState state;
        private final Thread owner;
        private final GenerationRuntimeBinding previous;
        private final GenerationRuntimeBinding installed;
        private boolean closed;

        GenerationRuntimeScope(
                EngineThreadState state,
                Thread owner,
                GenerationRuntimeBinding previous,
                GenerationRuntimeBinding installed
        ) {
            this.state = state;
            this.owner = owner;
            this.previous = previous;
            this.installed = installed;
        }

        @Override
        public void close() {
            if (closed) {
                return;
            }
            state.close(owner, previous, installed);
            closed = true;
        }
    }


    final class BiomeEnvironmentBinding implements BiomeEnvironment.Scope {
        private final BiomeEnvironment environment;
        private final BiomeEnvironmentBinding previous;
        private final Thread owner = Thread.currentThread();
        private boolean closed;

        private BiomeEnvironmentBinding(BiomeEnvironment environment, BiomeEnvironmentBinding previous) {
            this.environment = environment;
            this.previous = previous;
        }

        @Override
        public void close() {
            if (Thread.currentThread() != owner) {
                throw new IllegalStateException("Biome environment scope must close on its owning thread.");
            }
            if (closed) {
                return;
            }
            if (threadState.environment() != this) {
                throw new IllegalStateException("Biome environment scopes must close in reverse order.");
            }
            threadState.setEnvironment(previous);
            closed = true;
        }
    }

    private record SubterrainGate(IrisDimension dimension, boolean admitted) {
    }
}
