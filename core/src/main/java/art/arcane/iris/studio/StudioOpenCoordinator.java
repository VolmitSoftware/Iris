package art.arcane.iris.studio;

import art.arcane.iris.generation.runtime.IrisEngine;
import art.arcane.iris.localization.PlayerIdentity;
import art.arcane.iris.localization.ProgressFeedback;
import art.arcane.iris.pack.AtomicDirectoryPublisher;
import art.arcane.iris.spi.CleanupFailures;
import art.arcane.iris.spi.FutureCompletion;
import art.arcane.iris.spi.IrisLogging;
import art.arcane.iris.studio.workspace.IrisCodeWorkspace;
import art.arcane.iris.studio.workspace.IrisProject;
import art.arcane.iris.generation.runtime.IrisWorld;
import art.arcane.iris.world.lifecycle.LifecycleOperationCoordinator;
import art.arcane.iris.world.runtime.TransientWorldCleanupSupport;
import art.arcane.iris.world.runtime.WorldDeletionQueue;
import art.arcane.iris.world.task.TaskScheduler;
import art.arcane.volmlib.nativelib.terrain.NativeWorld;
import art.arcane.volmlib.util.exceptions.IrisException;

import java.io.File;
import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * The order in which a studio world opens and closes: admission of the dimension, world creation, entry bootstrap,
 * player hand-off, rollback of a failed open, and the staged close. The platform performs each step through
 * {@link StudioWorldPort}.
 */
public final class StudioOpenCoordinator {
    private static final long STUDIO_CLOSE_WARNING_SECONDS = 120L;

    private final StudioWorldPort worlds;
    private final Executor openWorker;
    private final Executor storageWorker;
    private final TaskScheduler scheduler;
    private final WorldDeletionQueue deletions;

    /**
     * @param openWorker    runs an open from admission to hand-off
     * @param storageWorker deletes the folders of a closed world
     * @param deletions     takes the worlds whose folders could not be deleted now and deletes them at the next startup
     */
    public StudioOpenCoordinator(StudioWorldPort worlds, Executor openWorker, Executor storageWorker, TaskScheduler scheduler,
                                 WorldDeletionQueue deletions) {
        this.worlds = Objects.requireNonNull(worlds, "Studio world port");
        this.openWorker = Objects.requireNonNull(openWorker, "Studio open worker");
        this.storageWorker = Objects.requireNonNull(storageWorker, "Studio storage worker");
        this.scheduler = Objects.requireNonNull(scheduler, "Studio scheduler");
        this.deletions = Objects.requireNonNull(deletions, "Studio world deletion queue");
    }

    public CompletableFuture<StudioOpenResult> open(StudioOpenRequest request) {
        CompletableFuture<StudioOpenResult> future = new CompletableFuture<>();
        openWorker.execute(() -> executeOpen(request, future));
        return future;
    }

    public CompletableFuture<StudioCloseResult> closeProject(IrisProject project) {
        if (project == null) {
            return CompletableFuture.completedFuture(StudioCloseResult.nothingToClose());
        }

        StudioWorldRuntime provider = project.getActiveProvider();
        if (provider == null) {
            return CompletableFuture.completedFuture(StudioCloseResult.nothingToClose());
        }

        IrisWorld target = provider.getTarget().getWorld();
        return closeWorldCoordinated(provider, worlds.logicalWorldName(target), loadedWorldOf(target), true, project);
    }

    public CompletableFuture<Boolean> teleportPlayerToProject(IrisProject project, UUID playerId) {
        if (project == null || playerId == null) {
            return CompletableFuture.completedFuture(false);
        }
        StudioWorldRuntime provider = project.getActiveProvider();
        if (provider == null) {
            return CompletableFuture.failedFuture(new IllegalStateException(
                    "Studio runtime provider is unavailable."));
        }
        NativeWorld world = loadedWorldOf(provider.getTarget().getWorld());
        if (world == null) {
            return CompletableFuture.failedFuture(new IllegalStateException(
                    "Studio world is not loaded."));
        }
        StudioEntryPoint entry = worlds.resolveEntry(world, provider).orElse(null);
        if (entry == null) {
            return CompletableFuture.failedFuture(new IllegalStateException(
                    "Studio entry point could not be resolved."));
        }
        StudioArrival arrival = project.getActiveOpenKind().teleportThroughStandardEntry()
                ? StudioArrival.SPECTATOR
                : StudioArrival.CURRENT_GAME_MODE;
        CompletableFuture<Boolean> teleport = worlds.teleport(playerId, world, entry, arrival);
        if (teleport == null) {
            return CompletableFuture.failedFuture(new IllegalStateException(
                    "Studio native teleport returned no completion future."));
        }
        return teleport;
    }

    private static NativeWorld loadedWorldOf(IrisWorld target) {
        return target != null && target.hasPlatformWorld() ? target.platformWorld() : null;
    }

    private void executeOpen(StudioOpenRequest request, CompletableFuture<StudioOpenResult> future) {
        NativeWorld world = null;
        StudioWorldRuntime provider = null;
        CompletableFuture<Void> entryBootstrap = null;
        try {
            long openStart = System.nanoTime();
            long t = openStart;
            updateStage(request, "resolve_dimension", 0.04D);
            if (!worlds.isInstalledDimension(request.dimensionKey())) {
                throw new IrisException("Dimension cannot be found for id " + request.dimensionKey() + ".");
            }

            updateStage(request, "prepare_world_pack", 0.10D);
            cleanupStaleTransientWorlds(request.worldName());
            t = logStudioPhase(request, "resolve_dimension_and_cleanup", t, openStart);

            updateStage(request, "install_datapacks", 0.18D);
            world = worlds.createWorld(new StudioWorldCreation(
                    request.worldName(),
                    request.dimensionKey(),
                    request.seed(),
                    request.requester(),
                    request.openKind().datapackPreparation(),
                    (progress, stage) -> updateStage(request, mapCreatorStage(stage), progress),
                    (phase, duration) -> logMeasuredStudioPhase(request, phase, duration)));
            t = logStudioPhase(request, "create_world_total", t, openStart);
            provider = worlds.generatorOf(world).orElse(null);
            if (provider == null) {
                throw new IllegalStateException("Studio runtime provider is unavailable for world \"" + request.worldName() + "\".");
            }
            entryBootstrap = worlds.finishEntryBootstrap(world, provider);

            updateStage(request, "apply_world_rules", 0.72D);
            CompletableFuture<Boolean> rulesApplied = worlds.applyStudioRules(world);
            if (rulesApplied != null) {
                rulesApplied.get();
            }
            t = logStudioPhase(request, "apply_world_rules", t, openStart);

            updateStage(request, "prepare_generator", 0.78D);
            if (request.openKind().prepareGeneratorState()) {
                worlds.prepareGenerator(world);
            }
            t = logStudioPhase(request, "prepare_generator", t, openStart);

            StudioEntryPoint entry = worlds.resolveEntry(world, provider).orElse(null);
            if (entry == null) {
                throw new IllegalStateException("Studio entry anchor could not be resolved.");
            }
            t = logStudioPhase(request, "resolve_entry_anchor", t, openStart);

            updateStage(request, "prepare_structure_rings", 0.79D);
            entryBootstrap.get();
            t = logStudioPhase(request, "prepare_structure_rings", t, openStart);

            updateStage(request, "prepare_generation_caches", 0.88D);
            if (provider.getEngine() instanceof IrisEngine irisEngine) {
                irisEngine.awaitGenerationCacheWarm();
            }
            t = logStudioPhase(request, "prepare_generation_caches", t, openStart);

            if (request.openKind().teleportThroughStandardEntry()
                    && request.playerName() != null
                    && !request.playerName().isBlank()) {
                updateStage(request, "teleport_player", 0.96D);
                PlayerIdentity player = sendPlayerToEntry(request.playerName(), world, entry);
                t = logStudioPhase(request, "teleport_standard_entry", t, openStart);
                IrisLogging.info("Studio player %s arrived in %dms: dimension=%s world=%s",
                        player.name(),
                        elapsedMillis(request.requestedAtNanos()),
                        request.dimensionKey(),
                        world.name());
            }

            updateStage(request, "finalize_open", 1.00D);
            if (request.project() != null) {
                request.project().setActiveOpenKind(request.openKind());
                request.project().setActiveProvider(provider);
            }
            if (request.openKind().openWorkspace() && request.project() != null) {
                new IrisCodeWorkspace(request.project()).openVSCode();
            }
            runOpenFinalizer(request.onDone(), world);
            t = logStudioPhase(request, "finalize_open", t, openStart);

            IrisLogging.debug("Studio open: " + world.name() + " ready in "
                    + elapsedMillis(openStart) + "ms");
            provider.completeInitialEntry();
            future.complete(new StudioOpenResult(world, entry));
        } catch (Throwable e) {
            if (provider != null) {
                CleanupFailures.run(e, provider::completeInitialEntry);
            }
            if (entryBootstrap != null) {
                entryBootstrap.handle((ignored, failure) -> null).join();
            }
            if (world != null) {
                worlds.abandonEntryBootstrap(world, e);
            }
            IrisLogging.reportError("Studio open failed for world \"" + request.worldName() + "\".", e);
            if (!request.retainOnFailure()) {
                updateStage(request, "cleanup", 1.00D);
                if (LifecycleOperationCoordinator.get()
                        .active(LifecycleOperationCoordinator.Domain.SERVER_LIFECYCLE)
                        .isPresent()) {
                    deferFailedOpenCleanupToRestart(
                            provider,
                            request.worldName(),
                            world);
                } else {
                    try {
                        CompletableFuture<Void> cleanup = cleanupFailedOpen(
                                provider,
                                request.worldName(),
                                world,
                                request.project());
                        cleanup.get();
                    } catch (Throwable cleanupError) {
                        IrisLogging.reportError("Studio cleanup failed for world \""
                                + request.worldName() + "\".", unwrapFailure(cleanupError));
                    }
                }
            }
            future.completeExceptionally(e);
        }
    }

    private PlayerIdentity sendPlayerToEntry(String playerName, NativeWorld world, StudioEntryPoint entry)
            throws InterruptedException {
        PlayerIdentity player = worlds.findOnlinePlayer(playerName).orElse(null);
        if (player == null) {
            throw new IllegalStateException("Player \"" + playerName + "\" is not online.");
        }
        Boolean teleported;
        try {
            CompletableFuture<Boolean> nativeTeleportFuture =
                    worlds.teleport(player.id(), world, entry, StudioArrival.SPECTATOR);
            if (nativeTeleportFuture == null) {
                throw new IllegalStateException(
                        "Studio native teleport returned no completion future.");
            }
            teleported = nativeTeleportFuture.get();
        } catch (ExecutionException e) {
            Throwable failure = unwrapFailure(e);
            throw new IllegalStateException("Studio teleport failed.", failure);
        }
        if (!Boolean.TRUE.equals(teleported)) {
            throw new IllegalStateException("Studio teleport did not complete successfully.");
        }
        return player;
    }

    private void deferFailedOpenCleanupToRestart(
            StudioWorldRuntime provider,
            String worldName,
            NativeWorld world
    ) {
        if (provider != null || world != null || transientWorldStorageExists(worldName)) {
            queueStartupCleanup(
                    worldName,
                    new IllegalStateException("Studio cleanup deferred across the queued server restart."));
        }
    }

    private boolean transientWorldStorageExists(String worldName) {
        if (worldName == null || worldName.isBlank()) {
            return false;
        }
        try {
            File root = worlds.managedStorageRoot(worldName);
            return Files.exists(root.toPath(), LinkOption.NOFOLLOW_LINKS);
        } catch (RuntimeException failure) {
            return true;
        }
    }

    private long logStudioPhase(StudioOpenRequest request, String phase, long t, long openStart) {
        long now = System.nanoTime();
        IrisLogging.debug("[Studio timing] world=%s kind=%s phase=%s duration=%dms cumulative=%dms",
                request.worldName(),
                request.openKind().name().toLowerCase(Locale.ROOT),
                phase,
                TimeUnit.NANOSECONDS.toMillis(now - t),
                TimeUnit.NANOSECONDS.toMillis(now - openStart));
        return now;
    }

    private void runOpenFinalizer(Consumer<NativeWorld> finalizer, NativeWorld world)
            throws InterruptedException, ExecutionException {
        if (finalizer == null) {
            return;
        }
        if (scheduler.isPrimaryThread()) {
            finalizer.accept(world);
            return;
        }

        CompletableFuture<Void> completion = scheduler.completeOnServerThread(() -> finalizer.accept(world));
        completion.get();
    }

    private long elapsedMillis(long startedAtNanos) {
        return TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startedAtNanos);
    }

    private void logMeasuredStudioPhase(StudioOpenRequest request, String phase, long duration) {
        IrisLogging.debug("[Studio timing] world=%s kind=%s phase=%s duration=%dms",
                request.worldName(),
                request.openKind().name().toLowerCase(Locale.ROOT),
                phase,
                duration);
    }

    private CompletableFuture<Void> cleanupFailedOpen(
            StudioWorldRuntime provider,
            String worldName,
            NativeWorld world,
            IrisProject project
    ) {
        return closeWorldCoordinated(provider, worldName, world, true, project)
                .thenCompose(result -> result.failureCause() == null
                        ? CompletableFuture.completedFuture(null)
                        : CompletableFuture.failedFuture(result.failureCause()));
    }

    CompletableFuture<StudioCloseResult> closeWorldCoordinated(
            StudioWorldRuntime provider,
            String worldName,
            NativeWorld world,
            boolean deleteFolder,
            IrisProject project
    ) {
        String operationTarget = worldName == null || worldName.isBlank() ? "unknown-studio-world" : worldName;
        LifecycleOperationCoordinator.Lease lease;
        try {
            lease = LifecycleOperationCoordinator.get().acquire(
                    LifecycleOperationCoordinator.Domain.WORLD_MUTATION,
                    LifecycleOperationCoordinator.OperationKind.STUDIO_CLOSE,
                    operationTarget
            );
        } catch (Throwable failure) {
            boolean queued = deleteFolder && queueStartupCleanup(worldName, failure);
            return CompletableFuture.completedFuture(new StudioCloseResult(
                    worldName,
                    false,
                    false,
                    queued,
                    failure
            ));
        }

        CompletableFuture<StudioCloseResult> closeFuture;
        try {
            closeFuture = closeWorldReserved(provider, worldName, world, deleteFolder, project);
        } catch (Throwable failure) {
            boolean queued = deleteFolder && queueStartupCleanup(worldName, failure);
            closeFuture = CompletableFuture.completedFuture(new StudioCloseResult(
                    worldName,
                    false,
                    false,
                    queued,
                    failure
            ));
        }
        return closeFuture.whenComplete((result, throwable) -> {
            Throwable failure = throwable != null ? unwrapFailure(throwable)
                    : result == null ? new IllegalStateException("Studio cleanup completed without a result.")
                    : result.failureCause();
            if (failure == null) {
                lease.close();
            } else {
                IrisLogging.reportError("Studio cleanup remains incomplete for \"" + operationTarget
                        + "\" (unloadCompletedLive=" + (result != null && result.unloadCompletedLive())
                        + ", folderDeletionCompletedLive=" + (result != null && result.folderDeletionCompletedLive())
                        + ", startupCleanupQueued=" + (result != null && result.startupCleanupQueued())
                        + "). Further Iris world operations are blocked. Resolve the reported failure "
                        + "and restart the server manually before opening another world.", failure);
            }
        }).copy();
    }


    private CompletableFuture<StudioCloseResult> closeWorldReserved(
            StudioWorldRuntime provider,
            String worldName,
            NativeWorld world,
            boolean deleteFolder,
            IrisProject project
    ) {
        AtomicBoolean unloadConfirmed = new AtomicBoolean(false);
        AtomicBoolean folderDeleted = new AtomicBoolean(!deleteFolder);

        CompletableFuture<Void> sequence = sequenceStudioClose(
                () -> evacuateWorldFamily(worldName, world),
                () -> {
                    if (world != null) {
                        worlds.beginCloseMaintenance(world);
                    }
                },
                () -> provider == null ? CompletableFuture.completedFuture(null) : provider.quiesceStudioUpdatesAsync(),
                () -> unloadWorldFamily(worldName, world).thenRun(() -> unloadConfirmed.set(true)),
                () -> provider == null ? CompletableFuture.completedFuture(null) : provider.closeAsync(),
                () -> deleteFolder
                        ? deleteWorldFamily(worldName).thenRun(() -> folderDeleted.set(true))
                        : CompletableFuture.completedFuture(null)
        );
        warnOnSlowClose(sequence, worldName,
                CompletableFuture.delayedExecutor(STUDIO_CLOSE_WARNING_SECONDS, TimeUnit.SECONDS));
        return sequence.thenApply(ignored -> {
                    if (project != null) {
                        project.setActiveProvider(null);
                        project.setActiveOpenKind(null);
                    }
                    if (world != null) {
                        worlds.endCloseMaintenance(world);
                    }
                    return new StudioCloseResult(worldName, true, folderDeleted.get(), false, null);
                })
                .exceptionally(throwable -> {
                    Throwable failure = unwrapFailure(throwable);
                    boolean queued = deleteFolder && queueStartupCleanup(worldName, failure);
                    return new StudioCloseResult(
                            worldName, unloadConfirmed.get(), folderDeleted.get(), queued, failure);
                });
    }

    /**
     * Maintenance that forbids mantle stages refuses every chunk, and Folia treats a refused chunk as a chunk
     * system failure, so it is entered only once no player is left to request one.
     */
    static CompletableFuture<Void> sequenceStudioClose(
            Supplier<CompletableFuture<Void>> evacuate,
            Runnable enterMaintenance,
            Supplier<CompletableFuture<Void>> quiesceUpdates,
            Supplier<CompletableFuture<Void>> unload,
            Supplier<CompletableFuture<Void>> closeGenerator,
            Supplier<CompletableFuture<Void>> deleteFolders
    ) {
        return invokePhase(evacuate)
                .thenCompose(ignored -> {
                    enterMaintenance.run();
                    return invokePhase(quiesceUpdates);
                })
                .thenCompose(ignored -> invokePhase(unload))
                .thenCompose(ignored -> invokePhase(closeGenerator))
                .thenCompose(ignored -> invokePhase(deleteFolders));
    }

    private static CompletableFuture<Void> invokePhase(Supplier<CompletableFuture<Void>> phase) {
        return FutureCompletion.start(() -> Objects.requireNonNull(phase.get(), "Studio close phase completion"));
    }

    static void warnOnSlowClose(CompletableFuture<Void> completion, String worldName, Executor warningExecutor) {
        warningExecutor.execute(() -> {
            if (!completion.isDone()) {
                IrisLogging.warn("Studio cleanup is still running for \"" + worldName
                        + "\". Iris is waiting for active work before releasing world resources.");
            }
        });
    }

    private CompletableFuture<Void> evacuateWorldFamily(String worldName, NativeWorld primaryWorld) {
        List<NativeWorld> loadedWorlds = loadedWorldFamily(worldName, primaryWorld);
        if (loadedWorlds.isEmpty()) {
            return CompletableFuture.completedFuture(null);
        }

        ArrayList<CompletableFuture<Void>> evacuations = new ArrayList<>(loadedWorlds.size());
        for (NativeWorld loadedWorld : loadedWorlds) {
            CompletableFuture<Void> evacuation = worlds.evacuate(loadedWorld)
                    .thenCompose(evacuated -> Boolean.TRUE.equals(evacuated)
                            ? CompletableFuture.completedFuture(null)
                            : CompletableFuture.failedFuture(new IllegalStateException(
                                    "Studio player evacuation failed for \"" + loadedWorld.name() + "\".")));
            evacuations.add(evacuation);
        }
        return CompletableFuture.allOf(evacuations.toArray(CompletableFuture[]::new));
    }

    private CompletableFuture<Void> unloadWorldFamily(String worldName, NativeWorld primaryWorld) {
        List<NativeWorld> loadedWorlds = loadedWorldFamily(worldName, primaryWorld);
        ArrayList<CompletableFuture<Boolean>> unloads = new ArrayList<>(loadedWorlds.size());
        for (NativeWorld loadedWorld : loadedWorlds) {
            unloads.add(worlds.unload(loadedWorld));
        }

        return CompletableFuture.allOf(unloads.toArray(CompletableFuture[]::new)).thenApply(ignored -> {
            for (CompletableFuture<Boolean> unload : unloads) {
                if (!Boolean.TRUE.equals(unload.join())) {
                    throw new CompletionException(new IllegalStateException(
                            "Studio world family unload returned false for \"" + worldName + "\"."));
                }
            }
            if (isWorldFamilyLoaded(worldName)) {
                throw new CompletionException(new IllegalStateException(
                        "Studio world family remained loaded after confirmed unload for \"" + worldName + "\"."));
            }
            return null;
        });
    }

    private List<NativeWorld> loadedWorldFamily(String worldName, NativeWorld primaryWorld) {
        Map<Object, NativeWorld> worldsByHandle = new LinkedHashMap<>();
        if (primaryWorld != null) {
            worldsByHandle.put(primaryWorld.nativeHandle(), primaryWorld);
        }
        if (worldName == null || worldName.isBlank()) {
            return List.copyOf(worldsByHandle.values());
        }
        for (String familyWorldName : TransientWorldCleanupSupport.worldFamilyNames(worldName)) {
            worlds.loadedWorld(familyWorldName)
                    .ifPresent(loaded -> worldsByHandle.putIfAbsent(loaded.nativeHandle(), loaded));
        }
        return List.copyOf(worldsByHandle.values());
    }

    private CompletableFuture<Void> deleteWorldFamily(String worldName) {
        if (worldName == null || worldName.isBlank()) {
            return CompletableFuture.completedFuture(null);
        }
        if (isWorldFamilyLoaded(worldName)) {
            return CompletableFuture.failedFuture(new IllegalStateException(
                    "Refusing to delete a loaded studio world family for \"" + worldName + "\"."));
        }

        return CompletableFuture.runAsync(() -> {
            for (String familyWorldName : TransientWorldCleanupSupport.worldFamilyNames(worldName)) {
                try {
                    if (isWorldFamilyLoaded(worldName)) {
                        throw new IOException("Studio world family became loaded before deletion for \""
                                + worldName + "\".");
                    }
                    File folder = worlds.managedStorageRoot(familyWorldName);
                    AtomicDirectoryPublisher.deleteTree(folder.toPath());
                } catch (IOException | IllegalArgumentException failure) {
                    throw new CompletionException(failure);
                }
            }
        }, storageWorker);
    }

    private boolean queueStartupCleanup(String worldName, Throwable failure) {
        if (worldName == null || worldName.isBlank()) {
            return false;
        }
        try {
            deletions.queueFamilyForStartupDeletion(Collections.singleton(worldName));
            return true;
        } catch (Throwable queueFailure) {
            if (failure != null) {
                failure.addSuppressed(queueFailure);
            }
            IrisLogging.reportError("Failed to queue deferred deletion for world \"" + worldName + "\".", queueFailure);
            return false;
        }
    }

    private void cleanupStaleTransientWorlds(String worldName) {
        LinkedHashSet<String> staleWorldNames = collectSafeTransientWorldNames();
        String requestedBaseName = TransientWorldCleanupSupport.transientStudioBaseWorldName(worldName);
        if (requestedBaseName != null) {
            staleWorldNames.add(requestedBaseName);
        }

        for (String staleWorldName : staleWorldNames) {
            try {
                StudioCloseResult cleanupResult = closeWorldCoordinated(
                        null,
                        staleWorldName,
                        null,
                        true,
                        null
                ).get();
                if (cleanupResult.failureCause() != null) {
                    IrisLogging.reportError("Stale studio world cleanup failed for \"" + staleWorldName + "\".", cleanupResult.failureCause());
                }
            } catch (Exception failure) {
                IrisLogging.reportError("Stale studio world cleanup failed for \"" + staleWorldName + "\".", unwrapFailure(failure));
            }
        }
    }

    private LinkedHashSet<String> collectSafeTransientWorldNames() {
        LinkedHashSet<String> worldNames = new LinkedHashSet<>();
        Path irisNamespace = worlds.levelRoot()
                .toAbsolutePath()
                .normalize()
                .resolve("dimensions")
                .resolve("iris");
        if (!Files.exists(irisNamespace, LinkOption.NOFOLLOW_LINKS)) {
            return worldNames;
        }
        if (Files.isSymbolicLink(irisNamespace) || !Files.isDirectory(irisNamespace, LinkOption.NOFOLLOW_LINKS)) {
            IrisLogging.warn("Skipping stale studio cleanup because Iris dimension storage is unsafe: " + irisNamespace);
            return worldNames;
        }

        try (DirectoryStream<Path> children = Files.newDirectoryStream(irisNamespace)) {
            for (Path child : children) {
                if (Files.isSymbolicLink(child) || !Files.isDirectory(child, LinkOption.NOFOLLOW_LINKS)) {
                    continue;
                }
                String transientName = TransientWorldCleanupSupport.transientStudioBaseWorldName(
                        child.getFileName().toString());
                if (transientName != null) {
                    worldNames.add(transientName);
                }
            }
        } catch (IOException failure) {
            IrisLogging.reportError("Failed to inspect stale studio worlds in \"" + irisNamespace + "\".", failure);
        }
        return worldNames;
    }

    private void updateStage(StudioOpenRequest request, String stage, double progress) {
        if (request.progressConsumer() != null) {
            request.progressConsumer().accept(new StudioOpenProgress(progress, stage));
        }
    }

    private String mapCreatorStage(String stage) {
        if (stage == null || stage.isBlank()) {
            return "create_world";
        }

        String normalized = stage.trim().toLowerCase();
        return switch (normalized) {
            case "resolve_dimension", "resolving dimension" -> "resolve_dimension";
            case "prepare_world_pack", "preparing world pack" -> "prepare_world_pack";
            case "install_datapacks", "installing datapacks", "datapacks ready" -> "install_datapacks";
            case "create_world", "creating world", "world created" -> "create_world";
            default -> normalized.replace(' ', '_');
        };
    }

    private static Throwable unwrapFailure(Throwable throwable) {
        Throwable cursor = throwable;
        while (cursor instanceof CompletionException || cursor instanceof ExecutionException) {
            if (cursor.getCause() == null) {
                break;
            }

            cursor = cursor.getCause();
        }

        return cursor;
    }

    private boolean isWorldFamilyLoaded(String worldName) {
        if (worldName == null || worldName.isBlank()) {
            return false;
        }

        for (String familyWorldName : TransientWorldCleanupSupport.worldFamilyNames(worldName)) {
            if (worlds.loadedWorld(familyWorldName).isPresent()) {
                return true;
            }
        }

        return false;
    }

    public record StudioOpenRequest(
            String dimensionKey,
            IrisProject project,
            ProgressFeedback requester,
            long seed,
            String worldName,
            String playerName,
            StudioOpenKind openKind,
            boolean retainOnFailure,
            Consumer<StudioOpenProgress> progressConsumer,
            Consumer<NativeWorld> onDone,
            long requestedAtNanos
    ) {
        public StudioOpenRequest {
            openKind = Objects.requireNonNull(openKind, "Studio open kind");
            if (requestedAtNanos <= 0L) {
                throw new IllegalArgumentException("Studio request time must be positive.");
            }
        }

        public static StudioOpenRequest studioProject(
                IrisProject project,
                ProgressFeedback requester,
                long seed,
                StudioOpenKind openKind,
                Consumer<StudioOpenProgress> progressConsumer,
                Consumer<NativeWorld> onDone
        ) {
            return studioProject(
                    project,
                    requester,
                    seed,
                    openKind,
                    progressConsumer,
                    onDone,
                    System.nanoTime());
        }

        public static StudioOpenRequest studioProject(
                IrisProject project,
                ProgressFeedback requester,
                long seed,
                StudioOpenKind openKind,
                Consumer<StudioOpenProgress> progressConsumer,
                Consumer<NativeWorld> onDone,
                long requestedAtNanos
        ) {
            String playerName = requester == null
                    ? null
                    : requester.viewer().map(PlayerIdentity::name).orElse(null);
            return new StudioOpenRequest(
                    project.getName(),
                    project,
                    requester,
                    seed,
                    "iris-" + UUID.randomUUID(),
                    playerName,
                    openKind,
                    false,
                    progressConsumer,
                    onDone,
                    requestedAtNanos
            );
        }
    }

    public record StudioOpenProgress(double progress, String stage) {
    }

    public record StudioOpenResult(NativeWorld world, StudioEntryPoint entry) {
    }

    public record StudioCloseResult(
            String worldName,
            boolean unloadCompletedLive,
            boolean folderDeletionCompletedLive,
            boolean startupCleanupQueued,
            Throwable failureCause
    ) {
        public static StudioCloseResult nothingToClose() {
            return new StudioCloseResult(null, true, true, false, null);
        }

        public boolean successful() {
            return failureCause == null;
        }
    }
}
