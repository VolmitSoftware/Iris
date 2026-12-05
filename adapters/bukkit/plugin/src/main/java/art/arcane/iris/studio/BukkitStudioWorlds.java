package art.arcane.iris.studio;

import art.arcane.iris.integration.MultiverseCoreLink;
import art.arcane.iris.localization.PlayerIdentity;
import art.arcane.iris.localization.ProgressFeedback;
import art.arcane.iris.platform.bukkit.BukkitPlatform;
import art.arcane.iris.platform.bukkit.BukkitWorld;
import art.arcane.iris.platform.bukkit.BukkitWorldBinding;
import art.arcane.iris.platform.bukkit.BukkitWorldGenerator;
import art.arcane.iris.platform.bukkit.nms.INMSBinding;
import art.arcane.iris.platform.bukkit.plugin.VolmitSender;
import art.arcane.iris.platform.generation.PlatformChunkGenerator;
import art.arcane.iris.spi.CleanupFailures;
import art.arcane.iris.world.GeneratedWorlds;
import art.arcane.iris.world.IrisCreator;
import art.arcane.iris.world.IrisToolbelt;
import art.arcane.iris.generation.runtime.IrisWorld;
import art.arcane.iris.world.IrisWorldStorage;
import art.arcane.iris.world.WorldEvacuation;
import art.arcane.iris.world.lifecycle.WorldLifecycleService;
import art.arcane.iris.world.runtime.WorldRuntimeControl;
import art.arcane.iris.world.runtime.WorldRuntimeControlAccess;
import art.arcane.iris.world.task.Scheduler;
import art.arcane.volmlib.nativelib.terrain.NativeWorld;
import art.arcane.volmlib.util.bukkit.WorldIdentity;
import art.arcane.volmlib.util.exceptions.IrisException;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Player;

import java.io.File;
import java.nio.file.Path;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutionException;
import java.util.function.Supplier;

/** Creates, enters and tears down studio worlds on a Bukkit server for the studio open coordinator. */
public final class BukkitStudioWorlds implements StudioWorldPort {
    private static final String CLOSE_MAINTENANCE_REASON = "studio-close";

    private final Supplier<INMSBinding> nms;
    private final GeneratedWorlds worlds;
    private final WorldEvacuation evacuation;
    private final MultiverseCoreLink multiverse;
    private final WorldRuntimeControlAccess runtimeControl;

    public BukkitStudioWorlds(Supplier<INMSBinding> nms, GeneratedWorlds worlds, WorldEvacuation evacuation,
                              MultiverseCoreLink multiverse, WorldRuntimeControlAccess runtimeControl) {
        this.multiverse = multiverse;
        this.runtimeControl = runtimeControl;
        this.nms = nms;
        this.worlds = worlds;
        this.evacuation = evacuation;
    }

    @Override
    public boolean isInstalledDimension(String dimensionKey) {
        return IrisToolbelt.getDimension(dimensionKey) != null;
    }

    @Override
    public NativeWorld createWorld(StudioWorldCreation creation) throws IrisException {
        World world = new IrisCreator()
                .seed(creation.seed())
                .sender(requestingSender(creation.requester()))
                .studio(true)
                .name(creation.worldName())
                .dimension(creation.dimensionKey())
                .datapackPreparation(creation.datapackPreparation())
                .studioProgressConsumer(creation.stageProgress())
                .studioTimingConsumer(creation.phaseTimings())
                .create();
        return new BukkitWorld(world);
    }

    private static VolmitSender requestingSender(ProgressFeedback requester) {
        return requester instanceof VolmitSender sender ? sender : null;
    }

    @Override
    public Optional<StudioWorldRuntime> generatorOf(NativeWorld world) {
        return Optional.ofNullable(worlds.access(bukkitWorld(world)));
    }

    @Override
    public CompletableFuture<Void> finishEntryBootstrap(NativeWorld world, StudioWorldRuntime generator) {
        if (!(generator instanceof BukkitWorldGenerator bukkitGenerator)) {
            return CompletableFuture.failedFuture(new IllegalStateException(
                    "Studio runtime provider cannot finish its entry bootstrap."));
        }
        World bukkitWorld = bukkitWorld(world);
        CompletableFuture<CompletableFuture<Void>> scheduledActivation = Scheduler.supplyOnServerThread(() -> {
            try {
                return Objects.requireNonNull(nms.get().completeStudioStructureBootstrap(bukkitWorld),
                        "Studio native structure activation completion");
            } catch (ReflectiveOperationException e) {
                return CompletableFuture.failedFuture(new IllegalStateException(
                        "Studio native structure state could not be activated after entry bootstrap.", e));
            }
        });
        return scheduledActivation
                .thenCompose(nativeActivation -> nativeActivation)
                .thenCompose(ignored -> Scheduler.completeOnServerThread(bukkitGenerator::endStudioEntryBootstrap));
    }

    @Override
    public void abandonEntryBootstrap(NativeWorld world, Throwable failure) {
        World bukkitWorld = bukkitWorld(world);
        if (Scheduler.isPrimaryThread()) {
            CleanupFailures.run(failure, () -> nms.get().abandonStudioStructureBootstrap(bukkitWorld));
            return;
        }
        CompletableFuture<Void> abandonment = Scheduler.completeOnServerThread(
                () -> nms.get().abandonStudioStructureBootstrap(bukkitWorld));
        try {
            abandonment.get();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            failure.addSuppressed(new IllegalStateException(
                    "Studio native structure abandonment was interrupted.", e));
        } catch (ExecutionException e) {
            failure.addSuppressed(new IllegalStateException(
                    "Studio native structure abandonment did not complete.", unwrapFailure(e)));
        }
    }

    @Override
    public CompletableFuture<Boolean> applyStudioRules(NativeWorld world) {
        World bukkitWorld = bukkitWorld(world);
        return Scheduler.supplyOnServerThread(() -> currentRuntimeControl().applyStudioWorldRules(bukkitWorld));
    }

    @Override
    public void prepareGenerator(NativeWorld world) {
        currentRuntimeControl().prepareGenerator(bukkitWorld(world));
    }

    @Override
    public Optional<StudioEntryPoint> resolveEntry(NativeWorld world, StudioWorldRuntime generator) {
        if (!(generator instanceof PlatformChunkGenerator platformGenerator)) {
            return Optional.empty();
        }
        Location anchor = currentRuntimeControl().resolveGeneratorEntryAnchor(bukkitWorld(world), platformGenerator);
        if (anchor == null) {
            return Optional.empty();
        }
        return Optional.of(new StudioEntryPoint(
                anchor.getX(), anchor.getY(), anchor.getZ(), anchor.getYaw(), anchor.getPitch()));
    }

    @Override
    public Optional<PlayerIdentity> findOnlinePlayer(String playerName) {
        Player exact = Bukkit.getPlayerExact(playerName);
        if (exact != null) {
            return Optional.of(identityOf(exact));
        }

        for (Player player : Bukkit.getOnlinePlayers()) {
            if (player.getName().equalsIgnoreCase(playerName)) {
                return Optional.of(identityOf(player));
            }
        }

        return Optional.empty();
    }

    private static PlayerIdentity identityOf(Player player) {
        return new PlayerIdentity(player.getUniqueId(), player.getName());
    }

    @Override
    public CompletableFuture<Boolean> teleport(
            UUID playerId,
            NativeWorld world,
            StudioEntryPoint entry,
            StudioArrival arrival
    ) {
        Player player = Bukkit.getPlayer(playerId);
        if (player == null) {
            return CompletableFuture.completedFuture(false);
        }
        Location location = new Location(
                bukkitWorld(world), entry.x(), entry.y(), entry.z(), entry.yaw(), entry.pitch());
        return switch (arrival) {
            case SPECTATOR -> currentRuntimeControl().teleportInMode(player, location, GameMode.SPECTATOR);
            case CURRENT_GAME_MODE -> currentRuntimeControl().teleport(player, location);
        };
    }

    @Override
    public String logicalWorldName(IrisWorld target) {
        World world = BukkitWorldBinding.world(target);
        return world == null
                ? IrisWorldStorage.logicalName(WorldIdentity.parse(target.identity()))
                : IrisWorldStorage.logicalName(world);
    }

    @Override
    public Optional<NativeWorld> loadedWorld(String worldName) {
        return WorldIdentity.resolve(IrisWorldStorage.keyFromName(worldName)).map(BukkitWorld::new);
    }

    @Override
    public CompletableFuture<Boolean> evacuate(NativeWorld world) {
        World bukkitWorld = bukkitWorld(world);
        return Scheduler.supplyOnServerThread(() -> evacuation.evacuateAsync(bukkitWorld))
                .thenCompose(evacuation -> evacuation);
    }

    @Override
    public void beginCloseMaintenance(NativeWorld world) {
        worlds.beginMaintenance(bukkitWorld(world), CLOSE_MAINTENANCE_REASON, true);
    }

    @Override
    public void endCloseMaintenance(NativeWorld world) {
        worlds.endMaintenance(bukkitWorld(world), CLOSE_MAINTENANCE_REASON, true);
    }

    @Override
    public CompletableFuture<Boolean> unload(NativeWorld world) {
        World bukkitWorld = bukkitWorld(world);
        return Scheduler.supplyOnServerThread(() -> multiverse.removeIfPresent(bukkitWorld))
                .thenCompose(ignored -> WorldLifecycleService.get().unloadSettledAsync(bukkitWorld, false));
    }

    @Override
    public File managedStorageRoot(String worldName) {
        return IrisWorldStorage.requireSafeManagedDimensionRoot(IrisWorldStorage.managedKeyFromName(worldName));
    }

    @Override
    public Path levelRoot() {
        return IrisWorldStorage.levelRoot().toPath();
    }

    private static World bukkitWorld(NativeWorld world) {
        return BukkitPlatform.unwrapWorld(world);
    }

    private WorldRuntimeControl currentRuntimeControl() {
        return runtimeControl.current();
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
}
