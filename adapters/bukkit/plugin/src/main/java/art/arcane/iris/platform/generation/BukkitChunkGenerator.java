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

package art.arcane.iris.platform.generation;


import art.arcane.iris.platform.bukkit.plugin.VolmitPlugin;
import art.arcane.iris.spi.FailurePropagation;
import org.bukkit.Bukkit;
import org.bukkit.Chunk;
import org.bukkit.HeightMap;
import org.bukkit.Location;
import org.bukkit.World;
import java.util.concurrent.CompletableFuture;
import art.arcane.iris.platform.bukkit.BukkitWorldGenerator;
import art.arcane.iris.configuration.IrisSettings;
import art.arcane.iris.studio.view.PregeneratorJob;
import art.arcane.iris.world.IrisWorlds;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.platform.bukkit.nms.INMS;
import art.arcane.iris.studio.object.ObjectStudioActivation;
import art.arcane.iris.studio.object.ObjectStudioLayout;
import art.arcane.iris.studio.object.ObjectStudioSaveService;
import art.arcane.iris.world.IrisToolbelt;
import art.arcane.iris.generation.runtime.IrisEngine;
import art.arcane.volmlib.util.cache.AtomicCache;
import art.arcane.iris.generation.chunk.LinkedTerrainChunk;
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.generation.runtime.EngineTarget;
import art.arcane.iris.generation.runtime.GenerationSessionException;
import art.arcane.iris.generation.runtime.GenerationSessionLease;
import art.arcane.iris.generation.runtime.MulticoreGeneration;
import art.arcane.iris.world.history.GenerationHistory;
import art.arcane.iris.world.history.GenerationAdmission;
import art.arcane.iris.world.history.GenerationHistoryRuntimeRouter;
import art.arcane.iris.generation.hydrology.engine.HydrologyRuntime;
import art.arcane.iris.generation.terrain.IrisDimension;
import art.arcane.iris.generation.terrain.IrisDimensionRuntimeContract;
import art.arcane.iris.generation.runtime.IrisWorld;
import art.arcane.iris.studio.StudioMode;
import art.arcane.iris.studio.generation.StudioGenerator;
import art.arcane.iris.studio.generation.JigsawStudioGenerator;
import art.arcane.iris.platform.bukkit.BukkitWorldBinding;
import art.arcane.iris.spi.FutureCompletion;
import art.arcane.iris.spi.IrisLogging;
import art.arcane.volmlib.nativelib.terrain.NativeBiome;
import art.arcane.volmlib.util.bukkit.WorldIdentity;
import art.arcane.volmlib.util.collection.KList;
import art.arcane.volmlib.util.math.M;
import art.arcane.volmlib.util.hunk.Hunk;
import art.arcane.iris.generation.chunk.ColumnBiomeHunk;
import art.arcane.iris.platform.bukkit.BukkitBiome;
import art.arcane.iris.platform.bukkit.BukkitPlatform;
import art.arcane.iris.generation.chunk.ChunkDataOutput;
import art.arcane.iris.generation.chunk.SectionBuffer;
import art.arcane.iris.generation.context.IrisContext;
import art.arcane.volmlib.util.io.ReactiveFolder;
import art.arcane.volmlib.util.scheduling.ChronoLatch;
import art.arcane.iris.world.task.Scheduler;
import art.arcane.iris.world.runtime.WorldRuntimeControlService;
import art.arcane.volmlib.util.scheduling.Looper;
import art.arcane.iris.spi.CleanupFailures;
import io.papermc.lib.PaperLib;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.Setter;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.world.WorldInitEvent;
import org.bukkit.block.Biome;
import org.bukkit.generator.BiomeProvider;
import org.bukkit.generator.BlockPopulator;
import org.bukkit.generator.ChunkGenerator;
import org.bukkit.generator.WorldInfo;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.File;
import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;
import java.util.Random;
import java.util.UUID;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Supplier;
import art.arcane.iris.world.task.RegionScheduler;

@EqualsAndHashCode(callSuper = true)
@Data
public final class BukkitChunkGenerator extends ChunkGenerator implements BukkitWorldGenerator, Listener {
    private static final int LOAD_LOCKS = Runtime.getRuntime().availableProcessors() * 4;
    private static final long HOTLOAD_LOOP_DELAY_MS = 250L;
    private static final long HOTLOAD_MAINTENANCE_DELAY_MS = 4000L;
    private final GenerationStageGate loadLock;
    private final IrisWorld world;
    private final File dataLocation;
    private final String dimensionKey;
    private final @Nullable GenerationHistory generationHistory;
    private final RegionScheduler scheduler;
    private final Supplier<WorldRuntimeControlService> runtimeControl;
    private volatile ReactiveFolder folder;
    private volatile VolmitPlugin listenerOwner;
    private final ReentrantLock lock = new ReentrantLock();
    private final KList<BlockPopulator> populators;
    private final ChronoLatch hotloadChecker;
    private final AtomicBoolean setup;
    private final boolean studio;
    private final AtomicBoolean studioEntryBootstrapActive;
    private final AtomicInteger a = new AtomicInteger(0);
    private final CompletableFuture<Integer> spawnChunks = new CompletableFuture<>();
    private final CompletableFuture<Void> initialSpawnReady = new CompletableFuture<>();
    private final AtomicCache<EngineTarget> targetCache = new AtomicCache<>();
    private final AtomicReference<CompletableFuture<Void>> closeFuture = new AtomicReference<>();
    private final AtomicReference<CompletableFuture<Void>> watcherHotload = new AtomicReference<>();
    private volatile Engine engine;
    private volatile Looper hotloader;
    private volatile boolean studioUpdatesPaused;
    private volatile StudioMode lastMode;
    private volatile UUID lastJigsawStudioRequestId;
    private volatile boolean jigsawStudioActive;
    private volatile boolean objectStudioActive;
    private volatile DummyBiomeProvider dummyBiomeProvider;
    private volatile Throwable initializationFailure;
    private volatile IrisDimension validatedDimension;
    private volatile IrisDimensionRuntimeContract validatedWorldContract;
    private volatile EngineTarget startupTarget;
    private volatile CompletableFuture<Void> startupContentReady = CompletableFuture.completedFuture(null);
    private volatile CompletableFuture<Void> startupReady = CompletableFuture.completedFuture(null);
    private volatile boolean closing;
    private volatile boolean initialEntryPending;
    private volatile boolean initialPlayerEntryPending;
    @Setter
    private volatile StudioGenerator studioGenerator;

    BukkitChunkGenerator(
            IrisWorld world,
            boolean studio,
            File dataLocation,
            String dimensionKey,
            @Nullable GenerationHistory generationHistory,
            RegionScheduler scheduler
    ) {
        this(world, studio, dataLocation, dimensionKey, generationHistory, scheduler, WorldRuntimeControlService::get);
    }

    BukkitChunkGenerator(
            IrisWorld world,
            boolean studio,
            File dataLocation,
            String dimensionKey,
            @Nullable GenerationHistory generationHistory,
            RegionScheduler scheduler,
            Supplier<WorldRuntimeControlService> runtimeControl
    ) {
        this.scheduler = scheduler;
        this.runtimeControl = runtimeControl;
        setup = new AtomicBoolean(false);
        studioGenerator = null;
        populators = new KList<>();
        loadLock = new GenerationStageGate(LOAD_LOCKS, () -> closing);
        this.world = world;
        this.hotloadChecker = new ChronoLatch(1000, false);
        this.studio = studio;
        this.studioEntryBootstrapActive = new AtomicBoolean(studio);
        this.dataLocation = dataLocation;
        this.dimensionKey = dimensionKey;
        this.generationHistory = generationHistory;
        this.initializationFailure = null;
        this.jigsawStudioActive = false;
        this.validatedDimension = null;
        this.validatedWorldContract = null;
        this.closing = false;
    }

    /**
     * Starts watching the pack folder for hotloads and listens for the world's init event, which attaches the engine.
     * {@link BukkitChunkGeneratorFactory} calls this once, before Bukkit initializes the world.
     */
    BukkitChunkGenerator start(VolmitPlugin owner) {
        folder = new ReactiveFolder(
                dataLocation,
                (_a, _b, _c) -> hotloadFromWatcher(),
                new KList<>(".iob", ".json", ".png"),
                new KList<>(".iris"),
                new KList<>()
        );
        listenerOwner = owner;
        owner.registerListener(this);
        return this;
    }

    private void stopListening() {
        VolmitPlugin owner = listenerOwner;
        if (owner != null) {
            owner.unregisterListener(this);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onWorldInit(WorldInitEvent event) {
        if (!Objects.equals(world.identity(), WorldIdentity.key(event.getWorld()).toString())) return;
        if (event.getWorld().getGenerator() != this) {
            // A generator leaked by an earlier failed creation of a same-key world; only the
            // instance Bukkit actually bound may attach an engine to this world.
            stopListening();
            return;
        }
        stopListening();
        world.setRawWorldSeed(event.getWorld().getSeed());
        if (startupTarget != null) {
            startupContentReady.whenComplete((ignored, failure) ->
                    scheduler.runOnServerThread(() -> resumeDeferredStartup(event.getWorld(), failure)));
            return;
        }
        if (initialize(event.getWorld())) return;

        IrisLogging.warn("Failed to get Engine for " + event.getWorld().getName() + " re-trying...");
        scheduler.runOnServerThreadLater(() -> {
            if (!initialize(event.getWorld())) {
                IrisLogging.error("Failed to get Engine for " + event.getWorld().getName() + "!");
            }
        }, 10);
    }

    public void deferStartup(EngineTarget target, CompletableFuture<Void> contentReady) {
        if (setup.get() || startupTarget != null) {
            throw new IllegalStateException("Iris generator startup has already begun.");
        }
        startupTarget = Objects.requireNonNull(target);
        startupContentReady = Objects.requireNonNull(contentReady);
        startupReady = new CompletableFuture<>();
    }

    private void resumeDeferredStartup(World runtimeWorld, Throwable failure) {
        lock.lock();
        try {
            closeStartupTarget();
            if (closing) {
                startupReady.completeExceptionally(new IllegalStateException("Iris generator closed during startup."));
                return;
            }
            if (failure != null) {
                initializationFailure = failure;
                spawnChunks.completeExceptionally(failure);
                initialSpawnReady.completeExceptionally(failure);
                startupReady.completeExceptionally(failure);
                IrisLogging.reportError("External block providers did not become available for Iris world '"
                        + world.name() + "'; generation remains locked.", failure);
                Bukkit.shutdown();
                return;
            }
            if (!initialize(runtimeWorld)) {
                throw new IllegalStateException("Iris engine initialization did not complete for '" + world.name() + "'.");
            }
            startupReady.complete(null);
        } catch (RuntimeException | Error initializationError) {
            initializationFailure = initializationError;
            spawnChunks.completeExceptionally(initializationError);
            initialSpawnReady.completeExceptionally(initializationError);
            startupReady.completeExceptionally(initializationError);
            Bukkit.shutdown();
            throw initializationError;
        } finally {
            lock.unlock();
        }
    }

    private void closeCachedWorldPacks() {
        if (world == null) {
            return;
        }
        IrisData.closeLoadedUnder(world.worldFolder());
    }

    private void closeStartupTarget() {
        EngineTarget target = startupTarget;
        startupTarget = null;
        if (target != null) {
            target.getData().close();
        }
    }

    private void requireStartupContentReady() {
        if (startupReady.isCompletedExceptionally()) {
            startupReady.join();
        }
        boolean initializationPending = startupTarget != null
                || !startupReady.isDone() && !lock.isHeldByCurrentThread();
        requireStartupContentReady(startupContentReady, initializationPending);
    }

    static void requireStartupContentReady(CompletableFuture<Void> ready, boolean initializationPending) {
        if (!ready.isDone() || initializationPending) {
            throw new IllegalStateException("Iris generation is waiting for external block providers to initialize.");
        }
        ready.join();
    }

    private boolean initialize(World world) {
        try {
            Engine engine = getEngine(world);
            if (engine == null) {
                return false;
            }
            INMS.get().inject(world.getSeed(), engine, world);
            engine.getPlatformHooks().applyWorldBoundary(engine);
            IrisLogging.debug("Injected Iris Biome Source into " + world.getName());
            prefetchSpawnHydrology(engine, world);
            if (!studio) {
                Scheduler.completeOnServerThreadLater(() -> updateSpawnLocation(world), 1)
                        .whenComplete((ignored, failure) -> {
                            if (failure != null) {
                                initialSpawnReady.completeExceptionally(failure);
                            }
                        });
            } else {
                initialSpawnReady.complete(null);
            }
        } catch (Throwable e) {
            initializationFailure = e;
            spawnChunks.completeExceptionally(e);
            initialSpawnReady.completeExceptionally(e);
            IrisLogging.reportError(e);
            IrisLogging.error("Failed to initialize Iris generator for " + world.getName());
            throw FailurePropagation.unchecked(e, checked ->
                    new IllegalStateException("Failed to initialize Iris for world '" + world.getName() + "'", checked));
        }
        spawnChunks.complete(INMS.get().getSpawnChunkCount(world));
        stopListening();
        if (StudioGenerationRules.shouldPersistWorldRegistration(studio)) {
            IrisWorlds.get().put(WorldIdentity.serialize(world), dimensionKey);
        }
        return true;
    }

    @Nullable
    @Override
    public Location getFixedSpawnLocation(@NotNull World world, @NotNull Random random) {
        return getInitialSpawnLocation(world);
    }

    @Override
    public Location getInitialSpawnLocation(World world) {
        int minY = world.getMinHeight() + 1;
        int maxY = world.getMaxHeight() - 2;
        int y = Math.max(minY, Math.min(maxY, 96));
        return new Location(world, 0.5D, y, 0.5D);
    }

    /** Starts nearest-first hydrology planning around a new world's initial spawn. */
    private CompletableFuture<Void> prefetchSpawnHydrology(Engine engine, World world) {
        if (usesFlatStudioTerrain()) {
            return CompletableFuture.completedFuture(null);
        }
        HydrologyRuntime hydrology = SpawnHydrology.enabledRuntime(engine);
        if (hydrology == null) {
            return CompletableFuture.completedFuture(null);
        }
        Location spawn = getInitialSpawnLocation(world);
        return requestChunkAsync(world, spawn.getBlockX() >> 4, spawn.getBlockZ() >> 4, false)
                .exceptionally(failure -> {
                    if (closing || this.engine != engine || engine.isClosing() || engine.isClosed()) {
                        return null;
                    }
                    throw new CompletionException(failure);
                })
                .thenAcceptAsync(chunk -> {
                    if (chunk == null) {
                        startSpawnHydrology(engine, hydrology, spawn);
                    }
                })
                .whenComplete((ignored, failure) -> {
                    if (failure != null) {
                        IrisLogging.reportError("Failed to prefetch spawn hydrology for " + world.getName(), failure);
                    }
                });
    }

    private void startSpawnHydrology(Engine expectedEngine, HydrologyRuntime hydrology, Location spawn) {
        if (closing) {
            return;
        }
        GenerationStagePermit permit;
        try {
            permit = acquireGenerationStage("spawn_hydrology_prefetch");
        } catch (IllegalStateException failure) {
            if (closing && failure.getCause() == null) {
                return;
            }
            throw failure;
        }
        try (permit) {
            if (engine != expectedEngine || expectedEngine.isClosing() || expectedEngine.isClosed() || usesFlatStudioTerrain()
                    || !SpawnHydrology.isServedBy(expectedEngine, hydrology)) {
                return;
            }
            boolean entryHydrology = initialEntryPending
                    || studio && expectedEngine.getDimension().getStudioMode() == StudioMode.NORMAL;
            SpawnHydrology.prepareAround(expectedEngine, hydrology, spawn.getBlockX(), spawn.getBlockZ(), entryHydrology);
        }
    }

    private void updateSpawnLocation(World world) {
        FutureCompletion.handOff(initialSpawnReady, () -> {
            Location initialSpawn = getInitialSpawnLocation(world);
            CompletableFuture<Chunk> chunkFuture = requestInitialSpawnChunks(world, initialSpawn);
            if (chunkFuture == null) {
                initialSpawnReady.completeExceptionally(new IllegalStateException(
                        "Initial spawn chunk request returned no completion future for world \""
                                + world.getName() + "\"."));
                return;
            }

            chunkFuture.whenComplete((chunk, failure) -> {
                try {
                    if (failure != null) {
                        initialSpawnReady.completeExceptionally(failure);
                        return;
                    }
                    if (chunk == null) {
                        throw new IllegalStateException(
                                "Initial spawn chunk request completed without a chunk for world \""
                                        + world.getName() + "\".");
                    }
                    scheduler.completeInRegion(
                            chunk.getWorld(),
                            chunk.getX(),
                            chunk.getZ(),
                            () -> completeSpawnLocation(chunk.getWorld(), initialSpawn))
                            .whenComplete((ignored, scheduleFailure) -> {
                                if (scheduleFailure != null) {
                                    initialSpawnReady.completeExceptionally(scheduleFailure);
                                }
                            });
                } catch (Throwable callbackFailure) {
                    initialSpawnReady.completeExceptionally(new IllegalStateException(
                            "Initial spawn preparation failed for world \""
                                    + world.getName() + "\".",
                            callbackFailure));
                }
            });
        });
    }

    private CompletableFuture<Chunk> requestInitialSpawnChunks(World world, Location initialSpawn) {
        int chunkX = initialSpawn.getBlockX() >> 4;
        int chunkZ = initialSpawn.getBlockZ() >> 4;
        if (!initialEntryPending) {
            return requestChunkAsync(world, chunkX, chunkZ, true);
        }
        WorldRuntimeControlService runtime = runtimeControl.get();
        CompletableFuture<Chunk> canonical = runtime.requestChunkAsync(world, chunkX, chunkZ, true, true);
        if (canonical == null || !initialPlayerEntryPending) {
            return canonical;
        }
        return EntryChunkRequests.withMoveReach(canonical, initialSpawn.getBlockX(), initialSpawn.getBlockZ(), world.getName(),
                (x, z) -> runtime.requestChunkAsync(world, x, z, true, true));
    }

    private void completeSpawnLocation(World world, Location initialSpawn) {
        FutureCompletion.run(initialSpawnReady, () -> applySpawnLocation(world, initialSpawn));
    }

    private void applySpawnLocation(World world, Location initialSpawn) {
        Location currentSpawn = world.getSpawnLocation();
        if (currentSpawn == null) {
            return;
        }

        if (!studio && (currentSpawn.getBlockX() != initialSpawn.getBlockX() || currentSpawn.getBlockZ() != initialSpawn.getBlockZ())) {
            return;
        }

        int minY = world.getMinHeight() + 1;
        int maxY = world.getMaxHeight() - 2;
        int y = resolveInitialSpawnY(world, initialSpawn, minY, maxY);
        world.setSpawnLocation(new Location(world, initialSpawn.getX(), y, initialSpawn.getZ(), initialSpawn.getYaw(), initialSpawn.getPitch()));
    }

    private int resolveInitialSpawnY(World world, Location initialSpawn, int minY, int maxY) {
        return Math.max(minY, Math.min(maxY, world.getHighestBlockYAt(initialSpawn) + 1));
    }

    @Override
    public CompletableFuture<Void> getInitialSpawnReady() {
        return initialSpawnReady;
    }

    @SuppressWarnings("unchecked")
    private CompletableFuture<Chunk> requestChunkAsync(World world, int chunkX, int chunkZ, boolean generate) {
        try {
            Object result = World.class
                    .getMethod("getChunkAtAsync", int.class, int.class, boolean.class)
                    .invoke(world, chunkX, chunkZ, generate);
            if (result instanceof CompletableFuture<?>) {
                return (CompletableFuture<Chunk>) result;
            }
            if (PaperLib.isPaper()) {
                return CompletableFuture.failedFuture(new IllegalStateException("Paper World#getChunkAtAsync returned a non-future result."));
            }
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            if (PaperLib.isPaper()) {
                return CompletableFuture.failedFuture(new IllegalStateException("Paper World#getChunkAtAsync is unavailable.", e));
            }
        }

        return PaperLib.getChunkAtAsync(world, chunkX, chunkZ, generate);
    }

    private void setupEngine() {
        try (GenerationAdmission.RuntimeLease _ = generationHistory == null ? null : generationHistory.retainRuntime();
             GenerationHistory.StartupPreparation preparation = generationHistory == null ? null
                     : prepareGenerationHistoryTarget(IrisSettings.get().getGenerator().getGenerationTransitionWidthBlocks())) {
            lastMode = StudioMode.NORMAL;
            lastJigsawStudioRequestId = null;
            EngineTarget engineTarget = getTarget();
            String packKey = engineTarget.getDimension().getLoadKey();
            jigsawStudioActive = studio && StudioGenerationRules.activeJigsawStudio(packKey) != null;
            objectStudioActive = studio && ObjectStudioActivation.isActive(packKey);
            IrisEngine createdEngine = createEngine(engineTarget);
            if (generationHistory != null) {
                GeneratorEngines.attachHistory(createdEngine, preparation);
            }
            createdEngine.setNativeStructureVolumeQueriesEnabled(StudioGenerationRules.shouldGenerateNativeStructures(
                    isAuthoringStudio(),
                    studioEntryBootstrapActive.get(),
                    initializationFailure != null));
            publishInitializedEngine(createdEngine);
            populators.clear();
            targetCache.reset();
        } catch (IOException failure) {
            throw new IllegalStateException("Unable to prepare saved Iris terrain for the current generator.", failure);
        }
    }

    synchronized void publishInitializedEngine(IrisEngine initializedEngine) {
        engine = initializedEngine;
    }

    GenerationHistory.StartupPreparation prepareGenerationHistoryTarget(int transitionWidthBlocks) throws IOException {
        GenerationHistory.StartupPreparation preparation = generationHistory.prepareStartup(transitionWidthBlocks);
        try {
            EngineTarget cachedTarget = targetCache.getIfPresent();
            if (cachedTarget == null) {
                return preparation;
            }
            Path activePackRoot = generationHistory.activePackRoot();
            IrisData cachedData = cachedTarget.getData();
            if (GeneratorTargets.servesPackRoot(cachedData, activePackRoot)) {
                return preparation;
            }
            targetCache.reset();
            GeneratorTargets.closeIfUnowned(cachedData, startupTarget, engine);
            return preparation;
        } catch (IOException | RuntimeException | Error failure) {
            preparation.close();
            throw failure;
        }
    }

    private EngineTarget loadActiveGenerationHistoryTarget() throws IOException {
        return GeneratorTargets.loadHistoryTarget(world, generationHistory.activePackRoot(), dimensionKey);
    }

    private IrisEngine createEngine(EngineTarget engineTarget) {
        IrisEngine.InitializationMode mode = StudioGenerationRules.selectInitializationMode(studio, jigsawStudioActive, objectStudioActive,
                initialEntryPending);
        return GeneratorEngines.create(engineTarget, mode, generationHistory, studio ? dataLocation : null);
    }

    @NotNull
    @Override
    public EngineTarget getTarget() {
        if (engine != null) return engine.getTarget();
        EngineTarget pendingTarget = startupTarget;
        if (pendingTarget != null) {
            return pendingTarget;
        }

        return targetCache.aquireOrThrow(() -> {
            if (generationHistory != null) {
                try {
                    return loadActiveGenerationHistoryTarget();
                } catch (IOException failure) {
                    throw new IllegalStateException("Unable to load the active Iris generation pack.", failure);
                }
            }
            return GeneratorTargets.loadInstalledTarget(world, dataLocation, dimensionKey, BukkitPlatform::console);
        });
    }

    private Engine getEngine(WorldInfo world) {
        throwIfInitializationFailed();
        requireStartupContentReady();
        validateAndBindWorld(world);
        if (setup.get()) {
            return getEngine();
        }

        lock.lock();

        try {
            throwIfInitializationFailed();
            if (setup.get()) {
                return getEngine();
            }


            getWorld().setRawWorldSeed(world.getSeed());
            setupEngine();
            try {
                computeStudioGenerator();
            } catch (Throwable failure) {
                initializationFailure = failure;
                CleanupFailures.run(failure, engine::close);
                throw GeneratorFailures.engineSetupFailure(failure);
            }
            setup.set(true);
            this.hotloader = StudioGenerationRules.shouldRunStudioHotload(studio, closing, jigsawStudioActive) ? new Looper() {
                @Override
                protected long loop() {
                    Engine activeEngine = engine;
                    if (initialEntryPending || activeEngine instanceof IrisEngine irisEngine
                            && irisEngine.isGenerationCacheWarmPending()) {
                        return HOTLOAD_LOOP_DELAY_MS;
                    }
                    if (isMaintenanceActive()) {
                        return HOTLOAD_MAINTENANCE_DELAY_MS;
                    }

                    ReactiveFolder watched = folder;
                    if (hotloadChecker.flip() && watched != null) {
                        watched.check();
                    }

                    return HOTLOAD_LOOP_DELAY_MS;
                }

                @Override
                protected void onError(Throwable failure) {
                    if (failure instanceof CancellationException && (closing || isInterrupted())) {
                        return;
                    }
                    super.onError(failure);
                }
            } : null;

            if (hotloader != null) {
                hotloader.setPriority(Thread.MIN_PRIORITY);
                hotloader.start();
                hotloader.setName(getTarget().getWorld().name() + " Hotloader");
            }

            return engine;
        } finally {
            lock.unlock();
        }
    }

    private void throwIfInitializationFailed() {
        Throwable failure = initializationFailure;
        if (failure == null) {
            return;
        }
        throw FailurePropagation.unchecked(failure, checked ->
                new IllegalStateException("Iris initialization previously failed for world '" + world.name() + "'", checked));
    }

    private void validateAndBindWorld(WorldInfo worldInfo) {
        IrisDimension dimension = getTarget().getDimension();
        IrisDimensionRuntimeContract activeContract = validatedWorldContract;
        if (activeContract == null || validatedDimension != dimension) {
            IrisDimensionRuntimeContract expected = IrisDimensionRuntimeContract.expected(dimension, "iris");
            if (activeContract != null) {
                expected.requireExact("Bukkit world '" + worldInfo.getName() + "'", activeContract);
            }
            int runtimeHeight = worldInfo.getMaxHeight() - worldInfo.getMinHeight();
            expected.requireHeight("Bukkit world '" + worldInfo.getName() + "'", worldInfo.getMinHeight(), runtimeHeight);
            BukkitWorldBinding.bind(world, worldInfo);
            validatedWorldContract = expected;
            validatedDimension = dimension;
            return;
        }
        if (!world.hasPlatformWorld() && worldInfo instanceof World) {
            BukkitWorldBinding.bind(world, worldInfo);
        }
    }

    @Override
    public void close() {
        closeAsync();
    }

    @Override
    public CompletableFuture<Void> closeAsync() {
        // Outside the exclusive-control block so every close path detaches the WorldInit
        // listener, including a rollback where the world never materialized.
        stopListening();
        CompletableFuture<Void> future = new CompletableFuture<>();
        while (!closeFuture.compareAndSet(null, future)) {
            CompletableFuture<Void> existing = closeFuture.get();
            if (existing != null) {
                return existing;
            }
        }

        boolean alreadyClosing = closing;
        closing = true;
        cancelWatcherHotload();
        AtomicBoolean dispatchAccepted = new AtomicBoolean();
        CompletableFuture<Void> operation;
        try {
            CompletableFuture<Void> preservedDrops = GeneratorEngines.flushPendingBlockDropsAsync(engine);
            operation = preservedDrops.thenCompose(ignored -> {
                CompletableFuture<Void> dispatched = withExclusiveControlFuture(() -> {
                    Looper activeHotloader = hotloader;
                    hotloader = null;
                    if (isStudio() && activeHotloader != null) {
                        activeHotloader.interrupt();
                        try {
                            activeHotloader.join(1000L);
                        } catch (InterruptedException e) {
                            Thread.currentThread().interrupt();
                            IrisLogging.reportError(e);
                        }
                    }

                    Engine currentEngine = engine;
                    if (currentEngine != null && !currentEngine.isClosed()) {
                        currentEngine.close();
                    }
                    ReactiveFolder watched = folder;
                    if (watched != null) {
                        watched.clear();
                    }
                    populators.clear();
                    closeStartupTarget();
                    closeCachedWorldPacks();
                    startupReady.completeExceptionally(new IllegalStateException("Iris generator closed during startup."));
                });
                dispatchAccepted.set(true);
                return dispatched;
            });
        } catch (Throwable throwable) {
            if (!alreadyClosing) {
                // A failed close must stay retryable; leaving closing latched would permanently
                // reject generation for a world that may still be loaded.
                closing = false;
            }
            completeInitialEntry();
            closeFuture.compareAndSet(future, null);
            future.completeExceptionally(throwable);
            return future;
        }

        operation.whenComplete((ignored, throwable) -> {
            completeInitialEntry();
            if (throwable == null) {
                future.complete(null);
            } else {
                // An accepted close may have torn the engine down. Reset the gate only when
                // exclusive cleanup was never dispatched, or a CLOSED or FAILED engine would
                // be advertised as a healthy generator.
                if (!alreadyClosing && !dispatchAccepted.get()) {
                    closing = false;
                }
                closeFuture.compareAndSet(future, null);
                future.completeExceptionally(throwable);
            }
        });
        return future;
    }

    @Override
    public CompletableFuture<Void> quiesceStudioUpdatesAsync() {
        studioUpdatesPaused = true;
        cancelWatcherHotload();
        Looper activeHotloader = hotloader;
        hotloader = null;
        if (activeHotloader != null) {
            activeHotloader.interrupt();
        }
        return withExclusiveControlFuture(() -> { });
    }

    @Override
    public void quiesceForServerShutdown() {
        cancelWatcherHotload();
        Looper activeHotloader = hotloader;
        hotloader = null;
        if (activeHotloader != null) {
            activeHotloader.interrupt();
        }
    }

    @Override
    public boolean isStudio() {
        return studio;
    }

    @Override
    public synchronized void beginInitialEntry(boolean playerEntry) {
        if (closing || engine != null) {
            throw new IllegalStateException("Initial world entry must begin before the generator initializes.");
        }
        initialEntryPending = true;
        initialPlayerEntryPending = playerEntry;
    }

    @Override
    public synchronized void completeInitialEntry() {
        if (!initialEntryPending) {
            return;
        }
        initialEntryPending = false;
        initialPlayerEntryPending = false;
    }

    @Override
    public void endStudioEntryBootstrap() {
        Engine activeEngine = engine;
        if (activeEngine instanceof IrisEngine irisEngine) {
            irisEngine.setNativeStructureVolumeQueriesEnabled(StudioGenerationRules.shouldGenerateNativeStructures(
                    isAuthoringStudio(),
                    false,
                    initializationFailure != null));
        }
        studioEntryBootstrapActive.set(false);
    }

    @Override
    public boolean isStudioEntryBootstrapActive() {
        return studioEntryBootstrapActive.get();
    }

    @Override
    public boolean isJigsawStudioActive() {
        return jigsawStudioActive;
    }

    @Override
    public boolean isAuthoringStudio() {
        return jigsawStudioActive || objectStudioActive;
    }

    @Override
    public boolean usesFlatStudioTerrain() {
        Engine activeEngine = engine;
        return StudioGenerationRules.usesFlatStudioTerrain(studio, isAuthoringStudio(),
                activeEngine == null ? null : activeEngine.getDimension().getStudioMode());
    }

    @Override
    public int getAuthoringFloorY() {
        return Math.max(engine.getMinHeight(), ObjectStudioLayout.FLOOR_Y);
    }

    @Override
    public int getAuthoringBaseHeight() {
        return StudioGenerationRules.authoringBaseHeight(engine.getMinHeight(), engine.getMaxHeight());
    }

    @Override
    public void hotload() {
        if (studioUpdatesBlocked()) {
            return;
        }

        withExclusiveControl(() -> {
            if (!studioUpdatesPaused && !closing) {
                hotloadEngine();
            }
        });
    }

    private void hotloadEngine() {
        Engine activeEngine = getEngine();
        long started = M.ms();
        activeEngine.hotload();
        IrisLogging.info("Hotloaded " + packKeyOf(activeEngine) + " in " + (M.ms() - started) + "ms");
    }

    private static String packKeyOf(Engine activeEngine) {
        IrisDimension dimension = activeEngine.getDimension();
        return dimension == null ? "unknown pack" : dimension.getLoadKey();
    }

    @Override
    public CompletableFuture<Void> hotloadAsync() {
        if (!canHotloadStudio()) {
            return CompletableFuture.failedFuture(new IllegalStateException("Studio is not ready for hotload."));
        }
        return withExclusiveControlFuture(() -> {
            if (!canHotloadStudio()) {
                throw new IllegalStateException("Studio is not ready for hotload.");
            }
            hotloadEngine();
        });
    }

    private boolean canHotloadStudio() {
        return !studioUpdatesBlocked() && getEngine() != null;
    }

    private boolean studioUpdatesBlocked() {
        return initialEntryPending || studioUpdatesPaused
                || !StudioGenerationRules.shouldRunStudioHotload(isStudio(), closing, jigsawStudioActive);
    }

    private void hotloadFromWatcher() {
        if (studioUpdatesBlocked()) {
            return;
        }
        CompletableFuture<Void> pending = new CompletableFuture<>();
        long queuedAt = System.nanoTime();
        watcherHotload.set(pending);
        try {
            if (studioUpdatesBlocked() || Thread.currentThread().isInterrupted()) {
                pending.cancel(true);
            } else {
                scheduler.runAsync(() -> loadLock.completeExclusively(() -> {
                    if (!studioUpdatesBlocked()) {
                        IrisLogging.debug("Studio update admission: world=%s wait=%dms",
                                getTarget().getWorld().name(), TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - queuedAt));
                        hotloadEngine();
                    }
                }, pending));
            }
            pending.get();
        } catch (InterruptedException failure) {
            pending.cancel(true);
            Thread.currentThread().interrupt();
            throw new CancellationException("Studio hotload watcher interrupted.");
        } catch (ExecutionException failure) {
            throw new CompletionException(failure.getCause());
        } finally {
            watcherHotload.compareAndSet(pending, null);
        }
    }

    private void cancelWatcherHotload() {
        CompletableFuture<Void> pending = watcherHotload.getAndSet(null);
        if (pending != null) {
            pending.cancel(true);
        }
    }

    @Override
    public CompletableFuture<Void> hotloadComplexAsync(long acquisitionTimeout, TimeUnit unit) {
        Engine activeEngine = getEngine();
        if (activeEngine == null) {
            return CompletableFuture.completedFuture(null);
        }
        return withExclusiveControlFuture(activeEngine::hotloadComplex, acquisitionTimeout, unit);
    }

    @Override
    public GenerationStagePermit acquireGenerationStage(String operation) {
        return loadLock.acquireStage(operation);
    }

    public void withExclusiveControl(Runnable r) {
        scheduler.runAsync(() -> loadLock.runExclusively(r));
    }

    public CompletableFuture<Void> withExclusiveControlFuture(Runnable r) {
        CompletableFuture<Void> future = new CompletableFuture<>();
        scheduler.runAsync(() -> loadLock.completeExclusively(r, future));
        return future;
    }

    CompletableFuture<Void> withExclusiveControlFuture(
            Runnable operation,
            long acquisitionTimeout,
            TimeUnit unit
    ) {
        CompletableFuture<Void> future = new CompletableFuture<>();
        scheduler.runAsync(() -> loadLock.completeExclusively(operation, future, acquisitionTimeout, unit));
        return future;
    }

    @Override
    public void touch(World world) {
        if (!startupReady.isDone() || startupReady.isCompletedExceptionally()) {
            return;
        }
        getEngine(world);
    }

    @Override
    public void generateNoise(@NotNull WorldInfo world, @NotNull Random random, int x, int z, @NotNull ChunkGenerator.ChunkData d) {
        try {
            generateNoiseChunk(world, random, x, z, d);
        } catch (Throwable e) {
            PregeneratorJob.reportChunkGenerationFailure(this.world.identity(), x, z, e);
            throw e;
        }
    }

    private void generateNoiseChunk(WorldInfo world, Random random, int x, int z, ChunkGenerator.ChunkData d) {
        if (closing) {
            throw new IllegalStateException("Iris chunk generation was rejected while the generator is closing.");
        }
        throwIfInitializationFailed();

        try {
            Engine engine = getEngine(world);
            StudioGenerator selected = computeStudioGenerator();
            if (selected != null) {
                selected.generateChunk(engine, new LinkedTerrainChunk(d), x, z);
            } else {
                SectionBuffer blocks = new SectionBuffer(d.getMaxHeight() - d.getMinHeight());
                Hunk<NativeBiome> biomes = new ColumnBiomeHunk(d.getMaxHeight() - d.getMinHeight(), () -> BukkitBiome.of(Biome.PLAINS), LinkedTerrainChunk::canonicalBiome);
                try (GenerationHistoryRuntimeRouter.CoordinateScope historyScope =
                             openGenerationHistoryCoordinateScope(engine, x << 4, z << 4);
                     GenerationSessionLease lease = engine.acquireGenerationLease("bukkit_terrain_stage");
                    IrisContext.Scope _ = IrisContext.open(engine, lease.sessionId(), null)) {
                    engine.generate(x << 4, z << 4, blocks, biomes,
                            initialEntryPending || studioEntryBootstrapActive.get() || MulticoreGeneration.appliesTo(engine));
                    ChunkDataOutput.apply(d, blocks, INMS.get());
                    if (historyScope != null) {
                        historyScope.claimGeneratedSemantics();
                    }
                }
            }

            IrisLogging.debug("Generated " + x + " " + z);
        } catch (Throwable e) {
            throw GeneratorFailures.chunkGenerationFailure(e, x, z, () -> closing || isExpectedTeardown(engine, e));
        }
    }

    private @Nullable GenerationHistoryRuntimeRouter.CoordinateScope openGenerationHistoryCoordinateScope(
            Engine currentEngine,
            int blockX,
            int blockZ
    ) throws IOException {
        if (generationHistory == null) {
            return null;
        }
        if (!(currentEngine instanceof IrisEngine irisEngine)) {
            throw new IllegalStateException("Persistent Iris generation requires an IrisEngine runtime.");
        }
        GenerationHistoryRuntimeRouter router = irisEngine.getGenerationHistoryRuntimeRouter()
                .orElseThrow(() -> new IllegalStateException(
                        "Persistent Iris generation has no generation-history runtime router."));
        return router.openCoordinateScope(blockX, blockZ);
    }

    private boolean isExpectedTeardown(Engine currentEngine, Throwable throwable) {
        return GeneratorFailures.isEngineTeardown(currentEngine, throwable) || isMaintenanceActive();
    }

    private boolean isMaintenanceActive() {
        World realWorld = BukkitWorldBinding.world(this.world);
        return realWorld != null && IrisToolbelt.isWorldMaintenanceActive(realWorld);
    }

    @Override
    public int getBaseHeight(@NotNull WorldInfo worldInfo, @NotNull Random random, int x, int z, @NotNull HeightMap heightMap) {
        Engine currentEngine = getEngine(worldInfo);
        if (usesFlatStudioTerrain()) {
            return getAuthoringBaseHeight();
        }

        boolean ignoreFluid = switch (heightMap) {
            case OCEAN_FLOOR, OCEAN_FLOOR_WG -> true;
            default -> false;
        };

        try (GenerationHistoryRuntimeRouter.CoordinateScope _ =
                     openGenerationHistoryCoordinateScope(currentEngine, x, z);
             GenerationSessionLease lease = currentEngine.acquireGenerationLease("bukkit_base_height");
             IrisContext.Scope _ = IrisContext.open(currentEngine, lease.sessionId(), null)) {
            return currentEngine.getMinHeight() + currentEngine.getHeight(x, z, ignoreFluid) + 1;
        } catch (GenerationSessionException | IOException e) {
            throw new IllegalStateException("Iris base height query was rejected for world '"
                    + worldInfo.getName() + "'.", e);
        }
    }

    private StudioGenerator computeStudioGenerator() {
        if (!studio) {
            return studioGenerator;
        }
        return computeStudioGeneratorForStudio();
    }

    private synchronized StudioGenerator computeStudioGeneratorForStudio() {
        String packKey = getEngine().getDimension().getLoadKey();
        StudioGenerationRules.ActiveJigsawStudio jigsawStudio = StudioGenerationRules.activeJigsawStudio(packKey);
        if (jigsawStudio != null) {
            if (!jigsawStudio.request().requestId().equals(lastJigsawStudioRequestId)) {
                setStudioGenerator(new JigsawStudioGenerator(getEngine(), jigsawStudio.request(), jigsawStudio.session()));
                lastJigsawStudioRequestId = jigsawStudio.request().requestId();
                lastMode = null;
            }
            return studioGenerator;
        }
        if (lastJigsawStudioRequestId != null) {
            lastJigsawStudioRequestId = null;
            lastMode = null;
        }
        StudioMode desired = StudioGenerationRules.declaredStudioMode(getEngine().getDimension());
        if (ObjectStudioActivation.isActive(getEngine().getDimension().getLoadKey())) {
            desired = StudioMode.OBJECT_BUFFET;
        }
        if (!desired.equals(lastMode)) {
            setStudioGenerator(desired.createStudioGenerator(getEngine(), ObjectStudioSaveService.live()));
            lastMode = desired;
        }
        return studioGenerator;
    }

    @NotNull
    @Override
    public List<BlockPopulator> getDefaultPopulators(@NotNull World world) {
        return populators;
    }

    @Override
    public boolean shouldGenerateCaves() {
        return false;
    }

    @Override
    public boolean shouldGenerateDecorations() {
        return false;
    }

    @Override
    public boolean shouldGenerateMobs() {
        return false;
    }

    @Override
    public boolean shouldGenerateStructures() {
        return StudioGenerationRules.shouldGenerateNativeStructures(
                isAuthoringStudio(),
                studioEntryBootstrapActive.get(),
                initializationFailure != null || startupTarget != null);
    }

    @Override
    public boolean shouldGenerateNoise() {
        return false;
    }

    @Override
    public boolean shouldGenerateSurface() {
        return false;
    }

    @Override
    public void generateBedrock(@NotNull WorldInfo worldInfo, @NotNull Random random, int x, int z, @NotNull ChunkData chunkData) {

    }

    @Nullable
    @Override
    public BiomeProvider getDefaultBiomeProvider(@NotNull WorldInfo worldInfo) {
        DummyBiomeProvider provider = dummyBiomeProvider;
        if (provider == null) {
            provider = new DummyBiomeProvider();
            dummyBiomeProvider = provider;
        }
        return provider;
    }
}
