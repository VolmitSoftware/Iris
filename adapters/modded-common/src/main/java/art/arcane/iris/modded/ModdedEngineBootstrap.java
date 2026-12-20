/*
 * Iris is a World Generator for Minecraft Servers
 * Copyright (c) 2026 Arcane Arts (Volmit Software)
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

package art.arcane.iris.modded;

import art.arcane.iris.studio.map.StudioResources;
import art.arcane.volmlib.nativelib.minecraft26_2.modded.NativeServerResources;
import art.arcane.volmlib.nativelib.minecraft26_2.modded.NativeServerSpawn;

import art.arcane.volmlib.nativelib.minecraft26_2.modded.NativeWorldGenerators;

import art.arcane.volmlib.nativelib.terrain.NativeBlockPoint;

import art.arcane.volmlib.nativelib.terrain.NativeWorld;

import art.arcane.volmlib.nativelib.minecraft26_2.modded.NativeModdedServer;
import art.arcane.volmlib.nativelib.minecraft26_2.modded.NativeEntityLoot;


import art.arcane.volmlib.nativelib.minecraft26_2.modded.NativeDimensionRuntime;

import art.arcane.volmlib.nativelib.minecraft26_2.modded.ModdedServerLevels;

import art.arcane.volmlib.nativelib.minecraft26_2.modded.NativeModdedLoader;

import art.arcane.volmlib.nativelib.minecraft26_2.modded.NativeBlockDropHooks;

import art.arcane.volmlib.nativelib.minecraft26_2.modded.NativeTileReader;
import art.arcane.volmlib.nativelib.minecraft26_2.modded.NativeProtocolServer;
import art.arcane.volmlib.nativelib.modded.EntityBehaviorTags;
import art.arcane.volmlib.nativelib.minecraft26_2.modded.NativeEntityBehavior;

import art.arcane.volmlib.nativelib.minecraft26_2.modded.NativeStateMerger;
import art.arcane.volmlib.nativelib.minecraft26_2.modded.ModdedServerAccess;

import art.arcane.iris.studio.view.GuiHost;
import art.arcane.iris.localization.IrisLanguage;
import art.arcane.iris.generation.decoration.DecoratorPlatformHooks;
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.generation.runtime.EngineEffectsProvider;
import art.arcane.iris.generation.runtime.EnginePlatformHooks;
import art.arcane.iris.generation.runtime.EngineWorldManagerProvider;
import art.arcane.iris.generation.runtime.PreservationRegistry;
import art.arcane.iris.generation.block.BlockDataMergeSupport;
import art.arcane.iris.structure.object.IrisObjectRotation;
import art.arcane.iris.generation.block.TileData;
import art.arcane.iris.modded.api.ModdedCustomContentRegistry;
import art.arcane.iris.modded.catalog.ModdedWorldgenCatalogs;
import art.arcane.iris.modded.command.IrisModdedCommands;
import art.arcane.iris.modded.command.ModdedGuiHost;
import art.arcane.iris.modded.command.ModdedObjectUndo;
import art.arcane.iris.modded.command.ModdedPregenBossBar;
import art.arcane.iris.modded.command.ModdedPregenJob;
import art.arcane.iris.modded.command.ModdedStudioCommands;
import art.arcane.iris.modded.command.ModdedWandService;
import art.arcane.iris.modded.service.ModdedChunkUpdateService;
import art.arcane.iris.modded.service.ModdedEngineMaintenanceService;
import art.arcane.iris.modded.service.ModdedEntitySpawnService;
import art.arcane.iris.modded.service.ModdedLogFilterService;
import art.arcane.iris.modded.service.ModdedPreservationService;
import art.arcane.iris.modded.service.ModdedPackUpdateService;
import art.arcane.iris.modded.service.ModdedSettingsHotloadService;
import art.arcane.iris.modded.service.ModdedStudioHotloadService;
import art.arcane.iris.modded.service.ModdedTreeFellerService;
import art.arcane.iris.spi.IrisPlatform;
import art.arcane.iris.spi.IrisPlatforms;
import art.arcane.iris.spi.IrisServices;
import art.arcane.iris.generation.concurrent.MultiBurst;

import java.util.ArrayDeque;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

public final class ModdedEngineBootstrap {
    private static final String[] CORE_SELF_TEST_CLASSES = {
        "art.arcane.iris.generation.runtime.IrisEngine",
        "art.arcane.iris.generation.block.B",
        "art.arcane.iris.pack.loading.IrisData"
    };
    private static final Object LOCK = new Object();
    private static final Object STOP_LOCK = new Object();
    private static final AtomicBoolean EXIT_FLUSH_REGISTERED = new AtomicBoolean();
    private static final long EXIT_FLUSH_SERVER_WAIT_SECONDS = 30L;
    private static final ModdedServiceManager UNBOUND_SERVICE_MANAGER = new ModdedServiceManager();
    private static volatile NativeModdedLoader loader;
    private static volatile BoundRuntime runtime;
    private static volatile NativeModdedServer currentServer;
    private static volatile NativeModdedServer spawnCaptureServer;
    private static volatile boolean initialSpawnWasDefault;
    private static volatile boolean stoppedPending;
    private static volatile Thread stoppingThread;

    private ModdedEngineBootstrap() {
    }

    public static ModdedServiceManager services() {
        BoundRuntime bound = runtime;
        return bound == null ? UNBOUND_SERVICE_MANAGER : bound.services();
    }

    public static ModdedScheduler schedulerOrNull() {
        BoundRuntime bound = runtime;
        return bound == null ? null : bound.platform().moddedScheduler();
    }

    public static void tick(NativeModdedServer server) {
        // First thing in the Iris tick body: keep the off-thread level snapshot current for levels registered
        // outside ModdedServerAccess (vanilla boot, other mods) before the rest of the tick reads it.
        ModdedScheduler.tick(server.refreshWorlds());
        ModdedStartup.runOnce(server);
        ModdedPrimaryWorldRouter.tick(server);
        services().tick(server);
        ModdedPregenBossBar.tick();
        ModdedProtocolHandler.tickDimensionSync();
    }

    public static void start(NativeModdedServer server) {
        finishPreviousServer("server start");
        registerExitFlush();
        captureInitialSpawn(server);
        currentServer = server;
        StudioResources.bindServer((assets, namespace, path) ->
                NativeServerResources.open(currentServer, assets, namespace, path),
                NativeServerResources.worldPack(server), NativeServerResources::mapColor);
        bind();
        // Pair of the stopped() burst-pools stage. Load-bearing on integrated servers: once
        // closed, MultiBurst falls back to a same-thread executor, so a second world load
        // without reopen() would silently run every burst inline.
        MultiBurst.burst.reopen();
        MultiBurst.hydrology.reopen();
        MultiBurst.ioBurst.reopen();
        ModdedScheduler scheduler = schedulerOrNull();
        if (scheduler != null) {
            scheduler.reset();
        }
        IrisModdedCommands.openDownloadAdmission();
        ModdedStartup.prepareForStartup();
        ModdedStartup.prepareDimensionRestore(server);
        IrisModdedChunkGenerator.startGenPool();
        bindWorldGenerators(server);
        services().enableAll();
        ModdedProtocolHandler.start(NativeProtocolServer.fromServer(server));
    }

    private static void bindWorldGenerators(NativeModdedServer server) {
        server.forEachLiveWorld((NativeWorld world) -> {
            IrisModdedChunkGenerator generator = NativeWorldGenerators.find(world, IrisModdedChunkGenerator.class);
            if (generator != null) {
                generator.bindLevel(world);
            }
        });
    }

    public static void serverAboutToStart(NativeModdedServer server) {
        finishPreviousServer("server start");
        captureInitialSpawn(server);
        ModdedStartup.prepareForStartup();
        ModdedStartup.prepareDimensionRestore(server);
    }

    public static void levelsReady(NativeModdedServer server) {
        server.refreshWorlds();
        bindWorldGenerators(server);
        ModdedStartup.reinjectPersistentDimensions(server);
    }

    public static void serverStarted(NativeModdedServer server) {
        // Prime the off-thread level snapshot before anything can read it; the per-tick refresh in
        // ModdedScheduler.tick has not run yet at this point.
        server.refreshWorlds();
        bindWorldGenerators(server);
        ModdedStartup.runOnce(server);
        boolean replacedOverworld = !loader().clientEnvironment() && ModdedReplacementEntry.prepare(server);
        reconcileSpawn(server, replacedOverworld);
        if (!loader().clientEnvironment()) {
            ModdedReplacementReconciler.recordApplied(server);
            ModdedReplacementReconciler.stopUnpublishedEngines(server);
            ModdedReplacementEntry.retireIfComplete();
        }
        ModdedWorldCheck.serverStarted(server);
        ModdedWorldgenCatalogs.capture(server);
        IrisLanguage.checkUpstream();
    }

    public static void levelLoaded(NativeWorld world) {
        IrisModdedChunkGenerator generator = NativeWorldGenerators.find(world, IrisModdedChunkGenerator.class);
        if (generator != null) {
            generator.bindLevel(world);
        }
    }

    public static void levelUnloaded(NativeWorld world) {
        IrisModdedChunkGenerator generator = NativeWorldGenerators.find(world, IrisModdedChunkGenerator.class);
        if (generator == null) {
            return;
        }

        try {
            generator.unbindEngine(world);
        } catch (Throwable exception) {
            // Never propagate into the loader's unload loop: a throw there skips closing every later level. A
            // runtime dimension removal retries the eviction itself and fails with the retained mapping.
            ModdedIrisLog.error("Iris engine unload failed for {}", world.name(), exception);
        }
    }

    public static void stop() {
        NativeModdedServer stoppingServer = currentServer;
        stoppingThread = Thread.currentThread();
        stoppedPending = true;
        Throwable failure = null;
        failure = runStopStage(failure, "pack downloads", IrisModdedCommands::shutdownDownloads);
        failure = runStopStage(failure, "dimension creations", ModdedDimensionCreations::cancelAll);
        failure = runStopStage(failure, "world check", () -> ModdedWorldCheck.serverStopped(stoppingServer));
        failure = runStopStage(failure, "protocol", ModdedProtocolHandler::stop);
        failure = runStopStage(failure, "pregenerator", ModdedPregenJob::shutdown);
        failure = runStopStage(failure, "object undo", ModdedObjectUndo::clearAll);
        failure = runStopStage(failure, "wand service", ModdedWandService::clearAll);
        failure = runStopStage(failure, "block break handler", ModdedBlockBreakHandler::clear);
        failure = runStopStage(failure, "studio commands", ModdedStudioCommands::clear);
        failure = runStopStage(failure, "gui windows", GuiHost::shutdown);
        failure = runStopStage(failure, "gui host", ModdedGuiHost::clear);
        failure = runStopStage(failure, "services", () -> services().disableAll());
        reportStopFailure("stopping", failure);
    }

    /**
     * The loaders still drain queued chunk generation after server stopping and only close levels afterwards, so
     * engines, their mantle and generation history, and the generation pools stay open until the server stopped.
     * Engines of unloaded levels are already closed by {@link #levelUnloaded}; this closes whatever remains.
     * Fabric fires it at the tail of stopServer, so a throw there skips it: the next server start or the JVM
     * exit runs it instead.
     */
    public static void stopped() {
        synchronized (STOP_LOCK) {
            stoppedPending = false;
            stoppingThread = null;
            closeStoppedServer();
        }
    }

    private static void finishPreviousServer(String trigger) {
        synchronized (STOP_LOCK) {
            if (!stoppedPending) {
                return;
            }
            ModdedIrisLog.warn("Iris closing the engines the previous server left open ({})", trigger);
            stopped();
        }
    }

    private static void registerExitFlush() {
        if (EXIT_FLUSH_REGISTERED.compareAndSet(false, true)) {
            Runtime.getRuntime().addShutdownHook(new Thread(ModdedEngineBootstrap::flushAtExit, "Iris Exit Flush"));
        }
    }

    private static void flushAtExit() {
        if (!stoppedPending) {
            return;
        }
        Thread serverThread = stoppingThread;
        if (serverThread != null && serverThread != Thread.currentThread()) {
            try {
                serverThread.join(TimeUnit.SECONDS.toMillis(EXIT_FLUSH_SERVER_WAIT_SECONDS));
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                return;
            }
            if (serverThread.isAlive()) {
                ModdedIrisLog.warn("Iris skipped its exit flush: the server thread is still stopping");
                return;
            }
        }
        finishPreviousServer("JVM exit");
    }

    private static void closeStoppedServer() {
        Throwable failure = null;
        failure = runStopStage(failure, "world engines", ModdedWorldEngines::shutdown);
        failure = runStopStage(failure, "primary world router", ModdedPrimaryWorldRouter::clear);
        failure = runStopStage(failure, "replacement entry guard", ModdedReplacementEntry::clear);
        failure = runStopStage(failure, "dimension manager", ModdedDimensionManager::clear);
        ModdedScheduler scheduler = schedulerOrNull();
        if (scheduler != null) {
            failure = runStopStage(failure, "scheduler", scheduler::shutdown);
        } else {
            // No bound runtime: the scheduler shutdown that normally drops the level snapshot never runs, and a
            // static snapshot of a stopped server keeps its whole level graph alive.
            failure = runStopStage(failure, "level snapshot", ModdedServerLevels::forget);
        }
        failure = runStopStage(failure, "generation pool", IrisModdedChunkGenerator::shutdownGenPool);
        failure = runStopStage(failure, "generation burst pool", MultiBurst.burst::close);
        failure = runStopStage(failure, "hydrology burst pool", MultiBurst.hydrology::close);
        failure = runStopStage(failure, "I/O burst pool", MultiBurst.ioBurst::close);
        failure = runStopStage(failure, "startup state", ModdedStartup::reset);
        failure = runStopStage(failure, "server state", () -> {
            StudioResources.bindServer(null, null, null);
            currentServer = null;
            spawnCaptureServer = null;
            initialSpawnWasDefault = false;
        });
        reportStopFailure("stopped", failure);
    }

    private static void reportStopFailure(String phase, Throwable failure) {
        if (failure != null) {
            // The shutdown path must not propagate: propagating aborts the remaining loader stop handlers and
            // can leave the level unsaved. Every stage already logged its own failure.
            ModdedIrisLog.error("Iris modded shutdown ({}) completed with failures", phase, failure);
        }
    }

    private static Throwable runStopStage(Throwable failure, String stage, StopAction action) {
        try {
            action.run();
            return failure;
        } catch (Throwable stageFailure) {
            ModdedIrisLog.error("Iris modded shutdown stage '{}' failed", stage, stageFailure);
            if (failure == null) {
                return stageFailure;
            }
            if (stageFailure != failure) {
                failure.addSuppressed(stageFailure);
            }
            return failure;
        }
    }

    private static void captureInitialSpawn(NativeModdedServer server) {
        if (spawnCaptureServer != null && spawnCaptureServer.sameServer(server)) {
            return;
        }
        NativeServerSpawn.Respawn respawn = new NativeServerSpawn(server).current();
        initialSpawnWasDefault = respawn == null || respawn.initialDefault();
        spawnCaptureServer = server;
    }

    private static void reconcileSpawn(NativeModdedServer server, boolean replacedOverworld) {
        NativeServerSpawn spawn = new NativeServerSpawn(server);
        NativeServerSpawn.Respawn current = spawn.current();
        if (current == null || current.world() == null) {
            return;
        }
        NativeWorld level = current.world();
        if (NativeWorldGenerators.find(level, IrisModdedChunkGenerator.class) == null) {
            return;
        }
        String dimensionId = level.name();
        boolean studio = dimensionId.startsWith("irisworldgen:studio_");
        if (!shouldReconcileSpawn(initialSpawnWasDefault || replacedOverworld, studio,
                current.position().x(), current.position().z())) {
            return;
        }
        int surfaceY = spawn.surfaceAtOrigin(level);
        NativeBlockPoint position = reconciledSpawnPosition(surfaceY, level.minHeight(), level.maxHeight() - level.minHeight());
        spawn.update(new NativeServerSpawn.Respawn(level, position, current.yaw(), current.pitch(), false));
        ModdedIrisLog.info("Iris spawn reconciled for {} at {},{},{}", dimensionId,
                position.x(), position.y(), position.z());
    }

    static boolean shouldReconcileSpawn(boolean initialDefault, boolean studio, int currentX, int currentZ) {
        return initialDefault || studio || currentX == 0 && currentZ == 0;
    }

    static NativeBlockPoint reconciledSpawnPosition(int surfaceY, int minY, int height) {
        int y = Math.max(minY + 1, Math.min(minY + height - 2, surfaceY));
        return new NativeBlockPoint(0, y, 0);
    }

    public static void bootCommon(NativeModdedLoader moddedLoader, String loaderDescription, Runnable chunkGeneratorRegistration) {
        NativeEntityLoot.bind(ModdedDeathLoot::replaceBaseLoot);
        NativeEntityBehavior.bind(new EntityBehaviorTags("iris_non_persistent", "iris_unaware"));
        NativeBlockDropHooks.bind(new NativeBlockDropHooks.Hooks(
                ModdedBlockBreakHandler::clearPlacedProvenance, ModdedBlockBreakHandler::completePrepared,
                ModdedBlockBreakHandler::complete));
        loader = moddedLoader;
        ModdedIrisLog.info("Iris " + moddedLoader.modVersion() + " bootstrapping on Minecraft " + moddedLoader.minecraftVersion() + " (" + loaderDescription + ")");
        selfTest(moddedLoader.getClass().getClassLoader());
        bind();
        IrisLanguage.initialize();
        if (!moddedLoader.clientEnvironment()) {
            ModdedReplacementReconciler.reconcileEarly();
        }
        ModdedStartup.prefetchStartupDatapack();
        if (!moddedLoader.clientEnvironment()) {
            MainWorldService.reconcileEarly();
        }
        chunkGeneratorRegistration.run();
        ModdedIrisLog.info("Iris chunk generator registered as irisworldgen:iris");
        armParityProbe();
        armWorldCheck();
    }

    private static void armParityProbe() {
        String parity = System.getProperty("iris.parity");
        if (parity == null) {
            return;
        }
        ModdedIrisLog.info("Iris parity probe armed: " + parity);
        ModdedParityProbe.schedule(parity);
    }

    private static void armWorldCheck() {
        if (System.getProperty("iris.worldcheck") == null) {
            return;
        }
        ModdedIrisLog.info("Iris world check armed");
        ModdedWorldCheck.schedule();
    }

    public static NativeModdedLoader loader() {
        NativeModdedLoader bound = loader;
        if (bound == null) {
            throw new IllegalStateException("Iris modded loader is not initialized; the loader bootstrap must call ModdedEngineBootstrap.bootCommon first");
        }
        return bound;
    }

    public static NativeModdedServer currentServer() {
        NativeModdedServer tracked = currentServer;
        return tracked != null ? tracked : loader().currentServer();
    }

    private static void selfTest(ClassLoader classLoader) {
        int loadedClasses = 0;
        for (String className : CORE_SELF_TEST_CLASSES) {
            try {
                Class.forName(className, true, classLoader);
                loadedClasses++;
            } catch (Throwable error) {
                ModdedIrisLog.error("Iris core self-test failed to initialize {}", className, error);
            }
        }

        if (loadedClasses != CORE_SELF_TEST_CLASSES.length) {
            throw new IllegalStateException("Iris core self-test failed: only " + loadedClasses + " of " + CORE_SELF_TEST_CLASSES.length + " engine classes initialized");
        }

        ModdedIrisLog.info("Iris core loaded (" + loadedClasses + " classes ok)");
    }

    public static ModdedPlatform bind() {
        BoundRuntime bound = runtime;
        if (bound != null) {
            return bound.platform();
        }
        synchronized (LOCK) {
            BoundRuntime synchronizedBound = runtime;
            if (synchronizedBound != null) {
                return synchronizedBound.platform();
            }
            NativeModdedLoader boundLoader = loader();
            ModdedPlatform created = new ModdedPlatform(boundLoader);
            ModdedServiceManager createdServices = new ModdedServiceManager();
            BindRollback rollback = new BindRollback();
            try {
                boolean previousDesktopSuppression = GuiHost.isDesktopSuppressed();
                GuiHost.suppressDesktop(boundLoader.clientEnvironment());
                rollback.add(() -> GuiHost.suppressDesktop(previousDesktopSuppression));

                IrisPlatform previousPlatform = IrisPlatforms.isBound() ? IrisPlatforms.get() : null;
                IrisPlatforms.bind(created);
                rollback.add(() -> restorePlatform(previousPlatform));

                NativeDimensionRuntime previousServerAccess = ModdedDimensionManager.bindAccess(
                        boundLoader.serverAccess());
                rollback.add(() -> ModdedDimensionManager.restoreAccess(previousServerAccess));

                IrisObjectRotation.StateRotator previousRotator = IrisObjectRotation.bindPlatformRotator(new ModdedStateRotator());
                rollback.add(() -> IrisObjectRotation.restorePlatformRotator(previousRotator));

                BlockDataMergeSupport.StateMerger previousMerger = BlockDataMergeSupport.bindPlatformMerger(new NativeStateMerger(ModdedBlockResolution.BLOCKS)::merge);
                rollback.add(() -> BlockDataMergeSupport.restorePlatformMerger(previousMerger));

                NativeTileReader nativeTileReader = NativeModdedServer.tileReader(boundLoader::currentServer);
                TileData.TileReader previousTileReader = TileData.bindPlatformReader(in -> ModdedTileData.wrap(nativeTileReader.read(in)));
                rollback.add(() -> TileData.restorePlatformReader(previousTileReader));

                TileData.TileFactory previousTileFactory = TileData.bindPlatformFactory(ModdedTileData::fromProperties);
                rollback.add(() -> TileData.restorePlatformFactory(previousTileFactory));

                GuiHost.Provider previousGuiHost = GuiHost.get();
                ModdedGuiHost.install();
                rollback.add(() -> GuiHost.set(previousGuiHost));

                ModdedDecoratorHooks decoratorHooks = new ModdedDecoratorHooks();
                DecoratorPlatformHooks.Bindings previousDecoratorBindings = DecoratorPlatformHooks.bind(decoratorHooks, decoratorHooks);
                rollback.add(() -> DecoratorPlatformHooks.restore(previousDecoratorBindings));

                ModdedPreservationService preservation = createdServices.register(
                        ModdedPreservationService.class, new ModdedPreservationService());
                createdServices.register(ModdedLogFilterService.class, new ModdedLogFilterService());
                createdServices.register(ModdedEngineMaintenanceService.class, new ModdedEngineMaintenanceService());
                createdServices.register(ModdedSettingsHotloadService.class, new ModdedSettingsHotloadService());
                createdServices.register(ModdedPackUpdateService.class, new ModdedPackUpdateService());
                ModdedStudioHotloadService studioHotloadService = createdServices.register(
                        ModdedStudioHotloadService.class, new ModdedStudioHotloadService());
                createdServices.register(ModdedChunkUpdateService.class, new ModdedChunkUpdateService());
                createdServices.register(ModdedEntitySpawnService.class, new ModdedEntitySpawnService());
                createdServices.register(ModdedTreeFellerService.class, new ModdedTreeFellerService());

                bindService(PreservationRegistry.class, preservation, rollback);
                bindService(EngineEffectsProvider.class,
                        (EngineEffectsProvider) ModdedEngineEffects::new, rollback);
                bindService(EnginePlatformHooks.class, studioHotloadService, rollback);
                bindService(EngineWorldManagerProvider.class,
                        (EngineWorldManagerProvider) (Engine engine) -> new ModdedWorldManager(engine), rollback);

                ModdedCustomContentRegistry.Discovery customContentDiscovery =
                        ModdedCustomContentRegistry.discover();
                rollback.add(customContentDiscovery::rollback);
                try {
                    ModdedIrisSplash.print(boundLoader);
                } catch (Throwable splashFailure) {
                    // A cosmetic banner must never roll back the platform bind.
                    ModdedIrisLog.warn("Iris splash could not be printed", splashFailure);
                }
                createdServices.enableAll();
                runtime = new BoundRuntime(created, createdServices);
                rollback.clear();
                return created;
            } catch (Throwable failure) {
                createdServices.rollback(failure);
                rollback.restore(failure);
                ModdedIrisLog.error("Iris modded platform binding failed", failure);
                if (failure instanceof RuntimeException runtimeException) {
                    throw runtimeException;
                }
                if (failure instanceof Error fatalError) {
                    throw fatalError;
                }
                throw new IllegalStateException("Iris modded platform binding failed", failure);
            }
        }
    }

    private static <T> void bindService(Class<T> type, T service, BindRollback rollback) {
        T previous = IrisServices.getOrNull(type);
        IrisServices.register(type, service);
        rollback.add(() -> restoreService(type, previous));
    }

    private static <T> void restoreService(Class<T> type, T service) {
        if (service == null) {
            IrisServices.remove(type);
            return;
        }
        IrisServices.register(type, service);
    }

    private static void restorePlatform(IrisPlatform platform) {
        IrisLanguage.shutdown();
        art.arcane.iris.pack.loading.UnknownFieldReport.shutdown();
        IrisPlatforms.unbind();
        if (platform != null) {
            IrisPlatforms.bind(platform);
        }
    }

    private record BoundRuntime(ModdedPlatform platform, ModdedServiceManager services) {
    }

    @FunctionalInterface
    private interface RollbackAction {
        void restore() throws Throwable;
    }

    @FunctionalInterface
    private interface StopAction {
        void run() throws Throwable;
    }

    private static final class BindRollback {
        private final ArrayDeque<RollbackAction> actions = new ArrayDeque<>();

        void add(RollbackAction action) {
            actions.push(action);
        }

        void restore(Throwable failure) {
            while (!actions.isEmpty()) {
                try {
                    actions.pop().restore();
                } catch (Throwable rollbackFailure) {
                    if (rollbackFailure != failure) {
                        failure.addSuppressed(rollbackFailure);
                    }
                }
            }
        }

        void clear() {
            actions.clear();
        }
    }
}
