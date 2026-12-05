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

package art.arcane.iris.world;

import art.arcane.volmlib.nativelib.NativeAdapters;
import art.arcane.volmlib.nativelib.server.NativeServerDiagnostics;
import art.arcane.iris.world.runtime.TransientWorldCleanupSupport;
import art.arcane.iris.world.runtime.WorldRuntimeControlService;
import art.arcane.iris.world.history.GenerationHistory;
import com.google.common.util.concurrent.AtomicDouble;
import art.arcane.iris.spi.IrisLogging;
import art.arcane.iris.spi.CleanupFailures;
import art.arcane.iris.spi.IrisServices;
import art.arcane.iris.platform.bukkit.BukkitPlatform;
import art.arcane.iris.integration.MultiverseCoreLink;
import art.arcane.iris.pack.datapack.DatapackInstallResult;
import art.arcane.iris.configuration.IrisSettings;
import art.arcane.iris.pack.datapack.ServerRestart;
import art.arcane.iris.pack.datapack.LoadedDatapackRuntime;
import art.arcane.iris.pack.datapack.InstalledDatapackVerifier;
import art.arcane.iris.pack.datapack.IrisDatapackInstaller;
import art.arcane.iris.world.lifecycle.BukkitWorldConfiguration;
import art.arcane.iris.world.lifecycle.LifecycleOperationCoordinator;
import art.arcane.iris.world.lifecycle.WorldLifecycleCaller;
import art.arcane.iris.world.lifecycle.WorldLifecycleRequest;
import art.arcane.iris.world.lifecycle.WorldLifecycleService;
import art.arcane.iris.localization.IrisLanguage;
import art.arcane.iris.localization.ProgressBar;
import art.arcane.iris.localization.RuntimeProgressMessages;
import art.arcane.iris.platform.bukkit.nms.INMS;
import art.arcane.iris.world.pregen.PregenTask;
import art.arcane.iris.pack.AtomicDirectoryPublisher;
import art.arcane.iris.pack.PackValidationRegistry;
import art.arcane.iris.world.runtime.WorldDeletionQueue;
import art.arcane.iris.studio.WorldPackPublishing;
import art.arcane.iris.generation.terrain.IrisDimension;
import art.arcane.iris.platform.generation.PlatformChunkGenerator;
import art.arcane.volmlib.util.exceptions.IrisException;
import art.arcane.iris.localization.LegacyChatColor;
import art.arcane.volmlib.util.format.Form;
import art.arcane.volmlib.util.localization.MessageArgument;
import art.arcane.volmlib.util.bukkit.WorldIdentity;
import art.arcane.iris.platform.bukkit.plugin.VolmitSender;
import art.arcane.iris.world.task.Scheduler;
import art.arcane.volmlib.util.scheduling.FoliaScheduler;
import art.arcane.iris.spi.TaskBoundary;
import lombok.Data;
import lombok.experimental.Accessors;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.WorldCreator;
import org.bukkit.boss.BarColor;
import org.bukkit.boss.BarStyle;
import org.bukkit.entity.Player;

import java.io.IOException;
import java.io.File;
import java.nio.file.Files;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BiConsumer;
import java.util.function.Function;
import java.util.function.IntSupplier;

import static art.arcane.iris.platform.bootstrap.ServerProperties.BUKKIT_YML;

/**
 * Makes it a lot easier to setup an engine, world, studio or whatever
 */
@Data
@Accessors(fluent = true, chain = true)
public class IrisCreator {
    private static final long WORLD_CREATE_TIMEOUT_SECONDS = 120L;
    private static final long MULTIVERSE_REGISTRATION_TIMEOUT_SECONDS = 30L;
    private static final long INITIAL_SPAWN_TIMEOUT_SECONDS = 600L;
    private static final long WORLD_ENTRY_TELEPORT_TIMEOUT_SECONDS = 60L;
    private static final int PLAYER_PROGRESS_INTERVAL_TICKS = 4;
    private static final int CONSOLE_PROGRESS_INTERVAL_TICKS = 20;

    /**
     * Specify an area to pregenerate during creation
     */
    private PregenTask pregen;
    /**
     * Specify a sender to get updates & progress info + tp when world is created.
     */
    private VolmitSender sender;
    /**
     * The seed to use for this generator
     */
    private long seed = 1337;
    /**
     * The dimension to use. This can be any online dimension, or a dimension in the
     * packs folder
     */
    private String dimension = IrisSettings.get().getGenerator().getDefaultWorldType();
    /**
     * The name of this world.
     */
    private String name = "irisworld";
    /**
     * Studio mode snapshots edits from your Iris/packs folder into generation history.
     * Existing chunks retain their generation while new chunks use accepted edits.
     * Studio worlds are deleted when they are unloaded.
     */
    private boolean studio = false;
    /**
     * Benchmark mode
     */
    private boolean benchmark = false;
    private BiConsumer<Double, String> studioProgressConsumer;
    private BiConsumer<String, Long> studioTimingConsumer;
    private DatapackPreparation datapackPreparation = DatapackPreparation.REUSE_LOADED_RUNTIME_IF_READY;

    public static boolean removeFromBukkitYml(NamespacedKey worldKey) throws IOException {
        return BukkitWorldConfiguration.remove(
                BUKKIT_YML,
                IrisWorldStorage.configuredWorldName(worldKey, IrisWorldStorage.levelRoot().getName())
        );
    }

    public static int removeTransientStudioWorldsFromBukkitYml() throws IOException {
        return BukkitWorldConfiguration.removeMatching(
                BUKKIT_YML,
                TransientWorldCleanupSupport::isTransientStudioWorldName);
    }
    public static boolean worldLoaded(){
        return true;
    }

    /**
     * Create the IrisAccess (contains the world)
     *
     * @return the IrisAccess
     * @throws IrisException shit happens
     */

    public World create() throws IrisException {
        if (Bukkit.isPrimaryThread()) {
            throw new IrisException("You cannot invoke create() on the main thread.");
        }
        if (sender == null) {
            sender = BukkitPlatform.console();
        }
        NamespacedKey worldKey;
        try {
            worldKey = IrisWorldStorage.managedKeyFromName(name);
        } catch (RuntimeException e) {
            throw new IrisException(e.getMessage(), e);
        }
        name = IrisWorldStorage.logicalName(worldKey);
        WorldCreationProgressReporter creationReporter = !studio && !benchmark
                ? WorldCreationProgressReporter.start(sender, name)
                : null;

        LifecycleOperationCoordinator coordinator = LifecycleOperationCoordinator.get();
        LifecycleOperationCoordinator.Lease worldLease = null;
        try {
            reportStudioProgress(0.02D, "resolve_dimension");
            reportCreationProgress(creationReporter, 0.02D, "resolve_dimension");
            IrisDimension resolvedDimension = IrisToolbelt.getDimension(dimension());
            if (resolvedDimension == null) {
                throw new IrisException("Dimension cannot be found for id " + dimension());
            }
            reportCreationProgress(creationReporter, 0.06D, "validate_pack");
            IrisServices.get(LoadedDatapackRuntime.class).requireWorldCreationReady(datapackPreparation.forcesLoadedRuntime());
            PackValidationRegistry.requireLoadable(
                    resolvedDimension.getLoader().getDataFolder().getName());
            worldLease = coordinator.acquire(
                    LifecycleOperationCoordinator.Domain.WORLD_MUTATION,
                    LifecycleOperationCoordinator.OperationKind.WORLD_CREATE,
                    worldKey.toString());
            World world = createReserved(worldKey, resolvedDimension, creationReporter);
            reportCreationProgress(creationReporter, 1.0D, "complete");
            if (creationReporter != null) {
                creationReporter.succeed();
            }
            return world;
        } catch (LifecycleOperationCoordinator.BusyException e) {
            if (creationReporter != null) {
                creationReporter.fail();
            }
            throw new IrisException(e.getMessage(), e);
        } catch (Throwable e) {
            if (creationReporter != null) {
                creationReporter.fail();
            }
            if (e instanceof IrisException irisException) {
                throw irisException;
            }
            if (e instanceof RuntimeException runtimeException) {
                throw runtimeException;
            }
            if (e instanceof Error error) {
                throw error;
            }
            throw new IrisException("Failed to create world \"" + name + "\".", e);
        } finally {
            if (worldLease != null) {
                worldLease.close();
            }
        }
    }

    private World createReserved(
            NamespacedKey worldKey,
            IrisDimension resolvedDimension,
            WorldCreationProgressReporter creationReporter
    ) throws IrisException {
        CreationRoots roots = resolveCreationRoots(worldKey);
        if (Files.exists(roots.storageRoot().toPath()) || WorldIdentity.resolve(worldKey).isPresent()) {
            throw new IrisException("World \"" + name + "\" already exists or is loaded.");
        }
        CreationState state = new CreationState();
        try {
            return createWorld(worldKey, resolvedDimension, roots.dimensionRoot(), creationReporter, state);
        } catch (Throwable failure) {
            new WorldCreationRollback(worldKey, name, failure)
                    .undo(state.world, state.stagedGenerator, roots.storageRoot(), state.bukkitRegistered);
            if (failure instanceof IrisException irisException) {
                throw irisException;
            }
            throw new IrisException("Failed to create world \"" + name + "\".", failure);
        } finally {
            completeCreationEntry(state.stagedGenerator, state.studioEntryTransferred);
        }
    }

    private CreationRoots resolveCreationRoots(NamespacedKey worldKey) throws IrisException {
        try {
            if (!studio && !benchmark) {
                return new CreationRoots(
                        WorldCreatorCompat.persistentDimensionRoot(worldKey),
                        WorldCreatorCompat.persistentLevelRoot(worldKey));
            }
            File dimensionRoot = IrisWorldStorage.requireSafeManagedDimensionRoot(worldKey);
            return new CreationRoots(dimensionRoot, dimensionRoot);
        } catch (RuntimeException e) {
            throw new IrisException(e.getMessage(), e);
        }
    }

    private World createWorld(
            NamespacedKey worldKey,
            IrisDimension resolvedDimension,
            File dimensionRoot,
            WorldCreationProgressReporter creationReporter,
            CreationState state
    ) throws IrisException, IOException, InterruptedException, ExecutionException, TimeoutException {
        reportStudioProgress(0.08D, "resolve_dimension");
        reportStudioProgress(0.16D, "prepare_world_pack");
        reportCreationProgress(creationReporter, 0.10D, "install_datapacks");
        requireLoadedDatapacks(resolvedDimension);

        reportCreationProgress(creationReporter, 0.26D, "prepare_world_pack");
        InstalledPack installed = installWorldPack(resolvedDimension, dimensionRoot);
        dimension = installed.dimension().getLoadKey();
        logStudioScheduling();

        reportStudioProgress(0.28D, "install_datapacks");
        reportCreationProgress(creationReporter, 0.36D, "prepare_generator");
        WorldCreator wc = prepareWorldCreator(installed, resolvedDimension);
        PlatformChunkGenerator access = (PlatformChunkGenerator) wc.generator();
        if (access == null) {
            throw new IrisException("Access is null. Something bad happened.");
        }
        state.stagedGenerator = access;
        if (!benchmark) {
            access.beginInitialEntry(sender != null && sender.isPlayer());
        }

        World world = createBukkitWorld(wc, access, creationReporter);
        state.world = world;
        reportStudioProgress(0.86D, "create_world");
        reportCreationProgress(creationReporter, 0.84D, "register_world");
        if (!studio && !benchmark) {
            registerPersistentWorld(worldKey, world, state);
        }
        reportCreationProgress(creationReporter, 0.92D, "teleport_player");
        awaitSenderTeleport(world);
        if (!studio) {
            access.completeInitialEntry();
        }
        if (pregen != null) {
            runInitialPregen(access, creationReporter);
        }
        reportCreationProgress(creationReporter, 0.99D, "finalize");
        state.studioEntryTransferred = studio;
        return world;
    }

    private void requireLoadedDatapacks(IrisDimension resolvedDimension) throws IrisException {
        DatapackInstallResult datapackResult = prepareDatapacks(resolvedDimension);
        if (!datapackResult.succeeded()) {
            throw new IrisException("Failed to compile datapacks for dimension \"" + dimension() + "\".");
        }
        if (!datapackPreparation.forcesLoadedRuntime()
                && (datapackResult.restartRequired()
                || !IrisServices.get(InstalledDatapackVerifier.class).verifyInstalled(resolvedDimension))) {
            throw new IrisException("The dimension types for pack \"" + dimension() + "\" are not loaded yet. "
                    + "Restart the server, then run the command again.");
        }
    }

    private InstalledPack installWorldPack(IrisDimension resolvedDimension, File dimensionRoot) throws IrisException {
        long packPreparationStart = System.nanoTime();
        InstalledPack installed;
        if (benchmark && !studio) {
            installed = new InstalledPack(
                    WorldPackPublishing.installIntoTransientWorld(sender, resolvedDimension, dimensionRoot), null);
        } else {
            WorldPackPublishing.GenerationPublication publication = WorldPackPublishing.installIntoWorld(
                    sender, resolvedDimension, dimensionRoot, seed);
            installed = publication == null
                    ? new InstalledPack(null, null)
                    : new InstalledPack(publication.dimension(), publication.history());
        }
        reportStudioTiming("prepare_world_pack", packPreparationStart);
        if (installed.dimension() == null) {
            throw new IrisException("Failed to install dimension pack for " + dimension());
        }
        return installed;
    }

    private void logStudioScheduling() {
        if (!studio()) {
            return;
        }
        IrisRuntimeSchedulerMode runtimeSchedulerMode = IrisRuntimeSchedulerMode.resolve(IrisSettings.get().getPregen());
        IrisLogging.debug("Studio create scheduling: mode=" + runtimeSchedulerMode.name().toLowerCase(Locale.ROOT)
                + ", regionizedRuntime=" + FoliaScheduler.isRegionizedRuntime(Bukkit.getServer()));
    }

    private WorldCreator prepareWorldCreator(InstalledPack installed, IrisDimension resolvedDimension) {
        long generatorPrepareStart = System.nanoTime();
        IrisWorldCreator worldCreator = new IrisWorldCreator(BukkitPlatform.worldGenerators())
                .dimension(installed.dimension())
                .studioPackSource(resolvedDimension.getLoader().getDataFolder())
                .name(name)
                .seed(seed)
                .studio(studio)
                .persistent(!studio && !benchmark);
        if (installed.history() != null) {
            worldCreator.generationHistory(installed.history());
        }
        WorldCreator wc = worldCreator.create();
        reportStudioTiming("prepare_studio_generator", generatorPrepareStart);
        reportStudioProgress(0.40D, "install_datapacks");
        return wc;
    }

    private World createBukkitWorld(
            WorldCreator wc,
            PlatformChunkGenerator access,
            WorldCreationProgressReporter creationReporter
    ) throws IrisException {
        AtomicBoolean done = new AtomicBoolean(false);
        AtomicInteger createProgressTask = startCreateProgressReporter(access, done, creationReporter);
        reportStudioProgress(0.46D, "create_world");
        reportCreationProgress(creationReporter, 0.44D, "create_world");
        long nmsStartNanos = System.nanoTime();
        try {
            WorldLifecycleRequest request = WorldLifecycleRequest.fromCreator(wc, studio(), benchmark, lifecycleCaller());
            World world = Scheduler.sfut(() -> INMS.get().createWorldAsync(wc, request))
                    .thenCompose(Function.identity())
                    .get(WORLD_CREATE_TIMEOUT_SECONDS, TimeUnit.SECONDS);
            if (!studio && !benchmark) {
                Scheduler.sfut(() -> world.save()).get(WORLD_CREATE_TIMEOUT_SECONDS, TimeUnit.SECONDS);
                awaitInitialSpawnPreparation(access, name);
            }
            return world;
        } catch (InterruptedException | ExecutionException | TimeoutException | RuntimeException e) {
            throw worldCreationFailure(e);
        } finally {
            reportStudioTiming("create_bukkit_world", nmsStartNanos);
            done.set(true);
            cancelRepeatingTask(createProgressTask);
        }
    }

    private WorldLifecycleCaller lifecycleCaller() {
        if (benchmark) {
            return WorldLifecycleCaller.BENCHMARK;
        }
        if (studio() && datapackPreparation.forcesLoadedRuntime()) {
            return WorldLifecycleCaller.FORCED_STUDIO;
        }
        return studio() ? WorldLifecycleCaller.STUDIO : WorldLifecycleCaller.CREATE;
    }

    private IrisException worldCreationFailure(Exception e) {
        if (e instanceof TimeoutException) {
            IrisServices.get(ServerRestart.class).restart("World creation timed out for \"" + name + "\".");
        }
        if (Scheduler.isFolia() && containsCreateWorldUnsupportedOperation(e)) {
            return new IrisException("Runtime world creation is blocked and the selected world lifecycle backend could not create the world.", e);
        }
        if (containsMissingDimensionTypes(e)) {
            return new IrisException("The dimension types for pack \"" + dimension() + "\" are not loaded on this server yet. "
                    + "Restart the server, then run the command again.", e);
        }
        return new IrisException("Failed to create world with backend family " + WorldLifecycleService.get().capabilities().serverFamily().id() + "!", e);
    }

    /** bukkit.yml and Multiverse must agree on the startup name, or Multiverse re-imports the world on the next boot. */
    private void registerPersistentWorld(NamespacedKey worldKey, World world, CreationState state)
            throws IrisException, IOException, InterruptedException, ExecutionException, TimeoutException {
        String registrationName = IrisWorldStorage.configuredWorldName(
                worldKey,
                IrisWorldStorage.levelRoot().getName()
        );
        state.bukkitRegistered = BukkitWorldConfiguration.register(
                BUKKIT_YML,
                registrationName,
                dimension,
                seed
        ) == BukkitWorldConfiguration.Registration.CREATED;
        CompletableFuture<Void> multiverseRegistration = Scheduler.sfut(
                () -> IrisServices.get(MultiverseCoreLink.class)
                        .updateWorld(world, registrationName, dimension)
        );
        if (multiverseRegistration == null) {
            throw new IrisException("Failed to schedule Multiverse registration for world \"" + name + "\".");
        }
        try {
            multiverseRegistration.get(MULTIVERSE_REGISTRATION_TIMEOUT_SECONDS, TimeUnit.SECONDS);
        } catch (TimeoutException e) {
            IrisServices.get(ServerRestart.class).restart("Multiverse registration timed out for \"" + name + "\".");
            throw e;
        }
    }

    private void runInitialPregen(PlatformChunkGenerator access, WorldCreationProgressReporter creationReporter) {
        AtomicDouble progress = new AtomicDouble(0);
        CompletableFuture<Boolean> finished = new CompletableFuture<>();
        IrisToolbelt.pregenerate(pregen, access)
                .onProgress(progress::set)
                .whenDone(() -> finished.complete(true));

        AtomicBoolean pregenDone = new AtomicBoolean(false);
        boolean pregenHud = creationReporter == null && sender.isPlayer();
        AtomicInteger pregenProgressTask = startPregenProgressReporter(progress, pregenDone, pregenHud, creationReporter);
        try {
            finished.get();
        } catch (InterruptedException | ExecutionException e) {
            IrisLogging.reportError(e);
        } finally {
            pregenDone.set(true);
            cancelRepeatingTask(pregenProgressTask);
            hidePregenLane(pregenHud);
        }
    }

    private record CreationRoots(File dimensionRoot, File storageRoot) {
    }

    private record InstalledPack(IrisDimension dimension, GenerationHistory history) {
    }

    /** What a failed creation has to roll back, filled in as each step lands. */
    private static final class CreationState {
        private World world;
        private PlatformChunkGenerator stagedGenerator;
        private boolean bukkitRegistered;
        private boolean studioEntryTransferred;
    }

    static void completeCreationEntry(PlatformChunkGenerator generator, boolean studioEntryTransferred) {
        if (generator != null && !studioEntryTransferred) {
            generator.completeInitialEntry();
        }
    }

    static Player createTeleportTarget(VolmitSender sender, boolean studio, boolean benchmark) {
        if (studio || benchmark || sender == null || !sender.isPlayer()) {
            return null;
        }
        return sender.player();
    }

    static CompletableFuture<Boolean> teleportSenderToCreatedWorld(
            Player player,
            World world,
            WorldRuntimeControlService runtimeControl
    ) {
        Player requiredPlayer = Objects.requireNonNull(player, "player");
        World requiredWorld = Objects.requireNonNull(world, "world");
        WorldRuntimeControlService requiredRuntime = Objects.requireNonNull(runtimeControl, "runtimeControl");
        Location entryAnchor = requiredRuntime.resolveEntryAnchor(requiredWorld);
        if (entryAnchor == null) {
            return CompletableFuture.failedFuture(new IllegalStateException(
                    "Unable to resolve the entry anchor for world \"" + requiredWorld.getName() + "\"."));
        }

        int chunkX = entryAnchor.getBlockX() >> 4;
        int chunkZ = entryAnchor.getBlockZ() >> 4;
        CompletableFuture<Boolean> result = new CompletableFuture<>();
        AtomicReference<CompletableFuture<Boolean>> activeTeleport = new AtomicReference<>();
        result.whenComplete((ignored, failure) -> {
            CompletableFuture<Boolean> teleport = activeTeleport.get();
            if (result.isCancelled() && teleport != null) {
                teleport.cancel(false);
            }
        });
        requiredRuntime.requestChunkAsync(requiredWorld, chunkX, chunkZ, true)
                .thenCompose(chunk -> result.isCancelled()
                        ? CompletableFuture.failedFuture(new CancellationException())
                        : requiredRuntime.resolveSafeEntry(requiredWorld, entryAnchor))
                .thenCompose(safeEntry -> {
                    if (result.isCancelled()) {
                        return CompletableFuture.failedFuture(new CancellationException());
                    }
                    if (safeEntry == null) {
                        return CompletableFuture.failedFuture(new IllegalStateException(
                                "Unable to resolve a safe entry for world \"" + requiredWorld.getName() + "\"."));
                    }
                    CompletableFuture<Boolean> teleport = requiredRuntime.teleport(requiredPlayer, safeEntry);
                    activeTeleport.set(teleport);
                    if (result.isCancelled()) {
                        teleport.cancel(false);
                    }
                    return teleport;
                }).whenComplete((teleported, failure) -> {
                    if (failure == null) {
                        result.complete(teleported);
                    } else {
                        result.completeExceptionally(unwrapFailure(failure));
                    }
                });
        return result;
    }

    private void awaitSenderTeleport(World world) {
        Player player = createTeleportTarget(sender, studio, benchmark);
        if (player == null) {
            return;
        }

        CompletableFuture<Boolean> teleportFuture;
        try {
            teleportFuture = teleportSenderToCreatedWorld(player, world, WorldRuntimeControlService.get());
        } catch (Exception e) {
            reportSenderTeleportFailure(player, world, e);
            return;
        }

        Throwable failure = awaitTeleportFailure(
                teleportFuture,
                player.getName(),
                WORLD_ENTRY_TELEPORT_TIMEOUT_SECONDS,
                TimeUnit.SECONDS
        );
        if (failure != null) {
            reportSenderTeleportFailure(player, world, failure);
        }
    }

    static Throwable awaitTeleportFailure(
            CompletableFuture<Boolean> teleportFuture,
            String playerName,
            long timeout,
            TimeUnit unit
    ) {
        CompletableFuture<Boolean> requiredFuture = Objects.requireNonNull(teleportFuture, "teleportFuture");
        String requiredPlayerName = Objects.requireNonNull(playerName, "playerName");
        TimeUnit requiredUnit = Objects.requireNonNull(unit, "unit");
        try {
            Boolean teleported = requiredFuture.get(timeout, requiredUnit);
            return Boolean.TRUE.equals(teleported)
                    ? null
                    : new IllegalStateException(
                    "The runtime teleport operation returned false for player \"" + requiredPlayerName + "\".");
        } catch (TimeoutException e) {
            requiredFuture.cancel(false);
            return e;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return e;
        } catch (ExecutionException e) {
            return e.getCause() == null ? e : e.getCause();
        } catch (Throwable e) {
            return e;
        }
    }

    private void reportSenderTeleportFailure(Player player, World world, Throwable throwable) {
        IrisLogging.reportError("World \"" + world.getName()
                + "\" was created, but automatic teleport failed for player \"" + player.getName() + "\".", throwable);
        Scheduler.runEntity(player, () -> new VolmitSender(player).sendMessage(IrisLanguage.text(
                RuntimeProgressMessages.WORLD_CREATE_TELEPORT_FAILED,
                MessageArgument.untrusted("world", IrisWorldStorage.logicalName(world))
        )));
    }

    private void reportStudioProgress(double progress, String stage) {
        BiConsumer<Double, String> consumer = studioProgressConsumer;
        if (consumer == null) {
            return;
        }

        double clamped = Math.max(0D, Math.min(1D, progress));
        TaskBoundary.run("Studio progress consumer failed for world \"" + name() + "\".",
                () -> consumer.accept(clamped, stage));
    }

    private void reportCreationProgress(
            WorldCreationProgressReporter reporter,
            double progress,
            String stage
    ) {
        if (reporter != null) {
            reporter.update(progress, stage);
        }
    }

    private void reportStudioTiming(String phase, long startedAtNanos) {
        BiConsumer<String, Long> consumer = studioTimingConsumer;
        if (consumer == null) {
            return;
        }

        long duration = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startedAtNanos);
        TaskBoundary.run("Studio timing consumer failed for world \"" + name() + "\".",
                () -> consumer.accept(phase, duration));
    }

    private DatapackInstallResult prepareDatapacks(IrisDimension resolvedDimension) {
        DatapackPreparation preparation = Objects.requireNonNull(
                datapackPreparation,
                "Datapack preparation mode");
        boolean runtimeReady = preparation == DatapackPreparation.REUSE_LOADED_RUNTIME_IF_READY
                && IrisServices.get(LoadedDatapackRuntime.class).isReadyFor(resolvedDimension);
        if (!preparation.requiresInstall(runtimeReady)) {
            long reuseStart = System.nanoTime();
            reportStudioTiming("datapack_reuse_loaded_runtime", reuseStart);
            return DatapackInstallResult.unchangedResult();
        }
        return IrisServices.get(IrisDatapackInstaller.class).installDataPacksIfChanged(true, studioTimingConsumer);
    }

    private AtomicInteger startCreateProgressReporter(
            PlatformChunkGenerator access,
            AtomicBoolean done,
            WorldCreationProgressReporter creationReporter
    ) {
        AtomicInteger taskId = new AtomicInteger(-1);
        if (benchmark) {
            return taskId;
        }

        IntSupplier generatedSupplier = () -> {
            if (access.getEngine() == null) {
                return 0;
            }
            return access.getEngine().getGenerated();
        };
        access.getSpawnChunks().whenComplete((required, throwable) -> {
            if (throwable != null) {
                IrisLogging.reportError("Failed to resolve spawn chunk target for world \"" + name() + "\".", throwable);
                return;
            }

            if (done.get() || required == null || required <= 0) {
                return;
            }

            int interval = studioProgressConsumer != null || creationReporter != null && sender.isPlayer()
                    ? PLAYER_PROGRESS_INTERVAL_TICKS
                    : CONSOLE_PROGRESS_INTERVAL_TICKS;
            taskId.set(Scheduler.ar(() -> {
                if (done.get()) {
                    cancelRepeatingTask(taskId);
                    return;
                }

                int generated = generatedSupplier.getAsInt();
                if (generated >= required) {
                    cancelRepeatingTask(taskId);
                    return;
                }

                double progress = (double) generated / required;
                if (studioProgressConsumer != null) {
                    reportStudioProgress(0.40D + (0.42D * progress), "create_world");
                }

                if (creationReporter != null) {
                    creationReporter.update(
                            0.44D + (0.38D * progress),
                            "create_world",
                            LegacyChatColor.DARK_GRAY + " (" + Form.f(generated) + "/" + Form.f(required) + " chunks)"
                    );
                }
            }, interval));
        });
        return taskId;
    }

    static void awaitInitialSpawnPreparation(
            PlatformChunkGenerator generator,
            String worldName
    ) throws InterruptedException, ExecutionException, TimeoutException {
        CompletableFuture<Void> initialSpawnReady = Objects.requireNonNull(
                generator.getInitialSpawnReady(),
                "Initial spawn preparation future");
        try {
            initialSpawnReady.get(INITIAL_SPAWN_TIMEOUT_SECONDS, TimeUnit.SECONDS);
        } catch (TimeoutException failure) {
            throw new TimeoutException("Initial spawn preparation timed out for world \""
                    + worldName + "\".");
        }
    }

    private AtomicInteger startPregenProgressReporter(
            AtomicDouble progress,
            AtomicBoolean done,
            boolean showLoaderHud,
            WorldCreationProgressReporter creationReporter
    ) {
        AtomicInteger taskId = new AtomicInteger(-1);
        int interval = sender.isPlayer() ? PLAYER_PROGRESS_INTERVAL_TICKS : CONSOLE_PROGRESS_INTERVAL_TICKS;
        taskId.set(Scheduler.ar(() -> {
            if (done.get()) {
                cancelRepeatingTask(taskId);
                return;
            }

            double p = progress.get();
            int percent = (int) Math.round(p * 100.0D);
            if (creationReporter != null) {
                creationReporter.update(0.94D + (0.05D * p), "pregenerate");
                return;
            }
            if (showLoaderHud) {
                if (IrisSettings.get().getGeneral().isProgressBossBar()) {
                    BukkitPlatform.hudLanes().show(sender.player(), "iris:pregen", IrisLanguage.text(
                            RuntimeProgressMessages.WORLD_PREGEN_ACTION,
                            MessageArgument.trusted("bar", ""),
                            MessageArgument.trusted("percent", percent)
                    ), p, BarColor.GREEN, BarStyle.SOLID, 4000L);
                }
                sender.sendAction(IrisLanguage.text(
                        RuntimeProgressMessages.WORLD_PREGEN_ACTION,
                        MessageArgument.trusted("bar", ProgressBar.player(p)),
                        MessageArgument.trusted("percent", percent)
                ));
                return;
            }

            sender.sendMessage(IrisLanguage.text(
                    RuntimeProgressMessages.WORLD_PREGEN_CONSOLE,
                    MessageArgument.trusted("percent", percent)
            ));
        }, interval));
        return taskId;
    }

    private void hidePregenLane(boolean shown) {
        if (!shown) {
            return;
        }
        BukkitPlatform.hudLanes().hide(sender.player(), "iris:pregen");
        sender.sendAction(" ");
    }

    private void cancelRepeatingTask(AtomicInteger taskId) {
        if (taskId == null) {
            return;
        }

        int id = taskId.getAndSet(-1);
        if (id >= 0) {
            Scheduler.car(id);
        }
    }

    private static boolean containsCreateWorldUnsupportedOperation(Throwable throwable) {
        return NativeAdapters.find(NativeServerDiagnostics.class)
                .map(diagnostics -> diagnostics.isUnsupportedWorldCreation(throwable)).orElse(false);
    }

    private static boolean containsMissingDimensionTypes(Throwable throwable) {
        Throwable cursor = throwable;
        while (cursor != null) {
            if (cursor instanceof IllegalStateException && String.valueOf(cursor.getMessage()).contains("Missing dimension types")) {
                return true;
            }
            cursor = cursor.getCause();
        }
        return false;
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

    public enum DatapackPreparation {
        INSTALL_IF_CHANGED(false, false),
        REUSE_LOADED_RUNTIME_IF_READY(true, false),
        FORCE_REUSE_LOADED_RUNTIME(true, true);

        private final boolean reusesLoadedRuntime;
        private final boolean forcesLoadedRuntime;

        DatapackPreparation(boolean reusesLoadedRuntime, boolean forcesLoadedRuntime) {
            this.reusesLoadedRuntime = reusesLoadedRuntime;
            this.forcesLoadedRuntime = forcesLoadedRuntime;
        }

        boolean requiresInstall(boolean runtimeReady) {
            return !forcesLoadedRuntime && (!reusesLoadedRuntime || !runtimeReady);
        }

        public boolean forcesLoadedRuntime() {
            return forcesLoadedRuntime;
        }
    }

    /**
     * Undoes a world creation that failed: releases the world or the generator staged for it, forgets the world's
     * registrations, then deletes its storage now or, when a release step failed or timed out, at the next startup.
     * Every step runs even after an earlier one fails, and each failure is attached to the creation failure.
     */
    static final class WorldCreationRollback {
        private static final long PHASE_TIMEOUT_SECONDS = 120L;
        private static final long MULTIVERSE_TIMEOUT_SECONDS = 30L;
        private static final String MAINTENANCE_REASON = "world-create-rollback";

        private final NamespacedKey worldKey;
        private final String worldName;
        private final Throwable failure;
        private boolean safeToDelete;
        private boolean maintenanceEntered;

        WorldCreationRollback(NamespacedKey worldKey, String worldName, Throwable failure) {
            this.worldKey = worldKey;
            this.worldName = worldName;
            this.failure = failure;
        }

        void undo(World createdWorld, PlatformChunkGenerator stagedGenerator, File storageRoot, boolean bukkitRegistered) {
            World activeWorld = createdWorld == null ? WorldIdentity.resolve(worldKey).orElse(null) : createdWorld;
            safeToDelete = activeWorld != null || !containsTimeout(failure);
            if (activeWorld == null && stagedGenerator != null) {
                // The world never materialized, so no unload path will ever close the staged
                // generator; without this it stays registered on WorldInitEvent and attaches a
                // second engine when a same-name world is created later.
                runReleasePhase(() -> close(stagedGenerator));
            }
            if (activeWorld != null) {
                runReleasePhase(() -> releaseWorld(activeWorld, stagedGenerator));
                endMaintenanceIfEntered(activeWorld);
            }
            if (bukkitRegistered) {
                attempt(this::removeMultiverseRegistration);
                attempt(() -> BukkitWorldConfiguration.remove(BUKKIT_YML, configuredWorldName()));
            }
            attempt(() -> IrisWorlds.get().remove(worldKey.toString()));
            deleteStorage(storageRoot);
        }

        /** Runs a step whose failure joins the creation failure and leaves the rest of the rollback to run. */
        private void attempt(CleanupFailures.CleanupStep step) {
            CleanupFailures.run(failure, step);
        }

        /** Runs a release step; when it fails the storage is no longer safe to delete, and a timeout also restarts. */
        private void runReleasePhase(CleanupFailures.CleanupStep phase) {
            Throwable phaseFailure = CleanupFailures.run(null, phase);
            if (phaseFailure == null) {
                return;
            }
            Throwable cause = unwrapFailure(phaseFailure);
            failure.addSuppressed(cause);
            safeToDelete = false;
            if (cause instanceof TimeoutException) {
                IrisServices.get(ServerRestart.class).restart("World creation rollback timed out for \"" + worldName + "\".");
            }
        }

        private void releaseWorld(World world, PlatformChunkGenerator stagedGenerator) throws Exception {
            PlatformChunkGenerator generator = IrisToolbelt.access(world);
            evacuateIntoMaintenance(world);
            boolean unloaded = safeToDelete && Boolean.TRUE.equals(WorldLifecycleService.get()
                    .unloadAsync(world, true)
                    .get(PHASE_TIMEOUT_SECONDS, TimeUnit.SECONDS));
            if (!unloaded) {
                safeToDelete = false;
                failure.addSuppressed(new IllegalStateException("Rollback could not unload world \"" + worldName + "\"."));
            }
            if (safeToDelete && generator != null) {
                close(generator);
            }
            // A staged generator the world never bound (e.g. the creation failed after a
            // retry re-staged a fresh one) has no unload path either.
            if (stagedGenerator != null && stagedGenerator != generator) {
                close(stagedGenerator);
            }
        }

        private void evacuateIntoMaintenance(World world) throws Exception {
            boolean evacuated = Boolean.TRUE.equals(IrisToolbelt.evacuateAsync(world)
                    .get(PHASE_TIMEOUT_SECONDS, TimeUnit.SECONDS));
            if (!evacuated) {
                safeToDelete = false;
                failure.addSuppressed(new IllegalStateException("Rollback could not evacuate world \"" + worldName + "\"."));
                return;
            }
            // Maintenance that forbids mantle stages refuses every chunk, and Folia treats a refused chunk
            // as a chunk system failure, so it starts only once no player is left to request one.
            IrisToolbelt.beginWorldMaintenance(world, MAINTENANCE_REASON, true);
            maintenanceEntered = true;
        }

        /** Runs after the release failure is recorded, and unlike the other steps lets its own failure escape. */
        private void endMaintenanceIfEntered(World world) {
            if (maintenanceEntered) {
                IrisToolbelt.endWorldMaintenance(world, MAINTENANCE_REASON, true);
            }
        }

        private static void close(PlatformChunkGenerator generator) throws Exception {
            generator.closeAsync().get(PHASE_TIMEOUT_SECONDS, TimeUnit.SECONDS);
        }

        private void removeMultiverseRegistration() throws Exception {
            CompletableFuture<Boolean> multiverseRemoval = Scheduler.sfut(
                    () -> IrisServices.get(MultiverseCoreLink.class).removeFromConfig(configuredWorldName())
            );
            if (multiverseRemoval == null) {
                throw new IllegalStateException("Failed to schedule Multiverse rollback for \"" + worldName + "\".");
            }
            try {
                multiverseRemoval.get(MULTIVERSE_TIMEOUT_SECONDS, TimeUnit.SECONDS);
            } catch (TimeoutException timeout) {
                IrisServices.get(ServerRestart.class).restart("Multiverse rollback timed out for \"" + worldName + "\".");
                throw timeout;
            }
        }

        private String configuredWorldName() {
            return IrisWorldStorage.configuredWorldName(worldKey, IrisWorldStorage.levelRoot().getName());
        }

        private void deleteStorage(File storageRoot) {
            if (!safeToDelete) {
                queueStartupDeletion();
                return;
            }
            Throwable deletionFailure = CleanupFailures.run(null, () -> AtomicDirectoryPublisher.deleteTree(storageRoot.toPath()));
            if (deletionFailure != null) {
                failure.addSuppressed(deletionFailure);
                queueStartupDeletion();
            }
        }

        private void queueStartupDeletion() {
            attempt(() -> IrisServices.get(WorldDeletionQueue.class).queueExactForStartupDeletion(List.of(worldName)));
        }

        private static boolean containsTimeout(Throwable throwable) {
            Throwable cursor = throwable;
            while (cursor != null) {
                if (cursor instanceof TimeoutException) {
                    return true;
                }
                cursor = cursor.getCause();
            }
            return false;
        }
    }
}
