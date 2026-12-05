package art.arcane.iris.world.lifecycle;

import art.arcane.iris.world.lifecycle.IrisWorldRemovalService.ConfigurationDisposition;
import art.arcane.iris.world.lifecycle.IrisWorldRemovalService.DeleteDisposition;
import art.arcane.iris.world.lifecycle.IrisWorldRemovalService.RemovalBackend;
import art.arcane.iris.world.lifecycle.IrisWorldRemovalService.RemovalStatus;
import art.arcane.iris.world.lifecycle.IrisWorldRemovalService.ResolvedWorld;
import art.arcane.iris.world.IrisWorldStorage;
import art.arcane.iris.world.IrisWorlds;
import art.arcane.iris.world.SnapshotDirectoryTreeDeleter;
import art.arcane.iris.world.WorldRemovalPathPolicy;
import art.arcane.iris.integration.MultiverseCoreLink;
import art.arcane.iris.world.runtime.WorldDeletionQueue;
import art.arcane.iris.world.IrisToolbelt;
import art.arcane.iris.platform.generation.PlatformChunkGenerator;
import art.arcane.iris.platform.bukkit.BukkitPlatform;
import art.arcane.iris.spi.IrisLogging;
import art.arcane.iris.spi.IrisServices;
import art.arcane.iris.platform.bootstrap.ServerProperties;
import art.arcane.iris.world.task.Scheduler;
import art.arcane.volmlib.util.bukkit.WorldIdentity;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;

import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

final class BukkitWorldRemovalBackend implements RemovalBackend {
    private final Executor ioExecutor;

    BukkitWorldRemovalBackend(Executor ioExecutor) {
        this.ioExecutor = Objects.requireNonNull(ioExecutor, "ioExecutor");
    }

    static String bukkitConfigurationWorldName(WorldRemovalPathPolicy.Target target) {
        WorldRemovalPathPolicy.Target requiredTarget = Objects.requireNonNull(target, "target");
        Path levelName = requiredTarget.levelRoot().getFileName();
        if (levelName == null || levelName.toString().isBlank()) {
            throw new IllegalArgumentException("Level root must have a Bukkit startup name.");
        }
        return IrisWorldStorage.configuredWorldName(requiredTarget.worldKey(), levelName.toString());
    }

    static String bukkitGenerator(
            YamlConfiguration configuration,
            WorldRemovalPathPolicy.Target target
    ) {
        ConfigurationSection worlds = Objects.requireNonNull(configuration, "configuration")
                .getConfigurationSection("worlds");
        if (worlds == null) {
            return null;
        }
        ConfigurationSection world = worlds.getConfigurationSection(bukkitConfigurationWorldName(target));
        return world == null ? null : world.getString("generator");
    }

    @Override
    public WorldRemovalPathPolicy.Target resolveTarget(String identifier) {
        String currentMainWorld = IrisWorldStorage.levelRoot().getName();
        String configuredMainWorld = IrisWorldStorage.configuredLevelName();
        return WorldRemovalPathPolicy.resolve(
                identifier,
                currentMainWorld,
                List.of(currentMainWorld, configuredMainWorld),
                IrisWorldStorage.levelRoot().toPath()
        );
    }

    @Override
    public CompletableFuture<ResolvedWorld> resolve(WorldRemovalPathPolicy.Target target) {
        CompletableFuture<BukkitInspection> runtimeInspection = onGlobal(() -> inspectRuntime(target));
        CompletableFuture<DiskInspection> diskInspection = CompletableFuture.supplyAsync(
                () -> inspectDisk(target),
                ioExecutor
        );
        return runtimeInspection.thenCombine(diskInspection, (runtime, disk) -> new ResolvedWorld(
                target,
                runtime.world(),
                runtime.generator(),
                disk.configurationManaged(),
                disk.conflictingConfiguration(),
                runtime.registryManaged(),
                disk.directoryPresent()
        ));
    }

    @Override
    public CompletableFuture<Void> beginMaintenance(ResolvedWorld resolvedWorld) {
        World world = resolvedWorld.loadedWorld();
        if (world != null) {
            IrisToolbelt.beginWorldMaintenance(world, "world-remove", true);
        }
        return CompletableFuture.completedFuture(null);
    }

    @Override
    public CompletableFuture<Void> endMaintenance(ResolvedWorld resolvedWorld) {
        World world = resolvedWorld.loadedWorld();
        if (world != null) {
            IrisToolbelt.endWorldMaintenance(world, "world-remove", true);
        }
        return CompletableFuture.completedFuture(null);
    }

    @Override
    public CompletableFuture<Void> evacuatePlayers(ResolvedWorld resolvedWorld) {
        World world = resolvedWorld.loadedWorld();
        if (world == null) {
            return CompletableFuture.completedFuture(null);
        }

        return onGlobal(() -> createEvacuationPlan(world)).thenCompose(plan -> {
            if (plan.players().isEmpty()) {
                return CompletableFuture.completedFuture(null);
            }
            if (plan.destination() == null) {
                return CompletableFuture.failedFuture(new IllegalStateException(
                        "No destination world is available for " + plan.players().size() + " player(s)."
                ));
            }

            List<CompletableFuture<Void>> teleports = new ArrayList<>(plan.players().size());
            for (Player player : plan.players()) {
                teleports.add(teleport(player, world, plan.destination()));
            }
            return CompletableFuture.allOf(teleports.toArray(CompletableFuture[]::new));
        });
    }

    @Override
    public CompletableFuture<Void> closeGenerator(ResolvedWorld resolvedWorld) {
        PlatformChunkGenerator generator = resolvedWorld.generator();
        if (generator == null) {
            return CompletableFuture.completedFuture(null);
        }
        CompletableFuture<Void> closeFuture = generator.closeAsync();
        if (closeFuture == null) {
            return CompletableFuture.failedFuture(new IllegalStateException(
                    "Iris generator returned no close completion future."
            ));
        }
        return closeFuture;
    }

    @Override
    public CompletableFuture<Boolean> unloadWorld(ResolvedWorld resolvedWorld) {
        World world = resolvedWorld.loadedWorld();
        if (world == null) {
            return CompletableFuture.completedFuture(true);
        }
        return WorldLifecycleService.get().unloadAsync(world, true);
    }

    @Override
    public CompletableFuture<ConfigurationDisposition> unregister(
            WorldRemovalPathPolicy.Target target,
            BooleanSupplier terminal
    ) {
        return onGlobal(() -> {
            requireNotTerminal(terminal, "Multiverse unregistration");
            return IrisServices.get(MultiverseCoreLink.class).removeFromConfig(
                    bukkitConfigurationWorldName(target)
            );
        }).thenCompose(multiverseChanged -> {
            if (terminal.getAsBoolean()) {
                return CompletableFuture.failedFuture(new IllegalStateException(
                        "World removal stopped before Bukkit configuration unregistration."));
            }
            return CompletableFuture.supplyAsync(() -> {
                requireNotTerminal(terminal, "Bukkit configuration unregistration");
                try {
                    boolean bukkitChanged = BukkitWorldConfiguration.remove(
                            ServerProperties.BUKKIT_YML,
                            bukkitConfigurationWorldName(target)
                    );
                    return new ConfigurationDisposition(multiverseChanged || bukkitChanged, null);
                } catch (Throwable failure) {
                    return new ConfigurationDisposition(multiverseChanged, IrisWorldRemovalService.unwrap(failure));
                }
            }, ioExecutor);
        });
    }

    @Override
    public CompletableFuture<Boolean> unregisterRegistry(
            WorldRemovalPathPolicy.Target target,
            BooleanSupplier terminal
    ) {
        return CompletableFuture.supplyAsync(
                () -> {
                    requireNotTerminal(terminal, "Iris registry unregistration");
                    return IrisWorlds.get().remove(target.worldKey().toString());
                },
                ioExecutor
        );
    }

    @Override
    public CompletableFuture<DeleteDisposition> delete(
            WorldRemovalPathPolicy.Target target,
            BooleanSupplier terminal
    ) {
        Path quarantine = target.levelRoot()
                .resolve("dimensions/iris/.iris-delete-" + UUID.randomUUID())
                .toAbsolutePath()
                .normalize();
        return CompletableFuture.supplyAsync(
                        () -> {
                            requireNotTerminal(terminal, "deletion intent");
                            return queueDeletionIntent(target, quarantine);
                        },
                        ioExecutor
                )
                .thenCompose(queuedQuarantine -> {
                    if (queuedQuarantine == null) {
                        return CompletableFuture.completedFuture(null);
                    }
                    if (terminal.getAsBoolean()) {
                        return CompletableFuture.failedFuture(new IllegalStateException(
                                "World removal stopped after recording its deletion intent."));
                    }
                    return onGlobal(() -> {
                        requireNotTerminal(terminal, "world quarantine");
                        return quarantineWorld(target, queuedQuarantine);
                    });
                })
                .thenCompose(quarantined -> {
                    if (quarantined == null) {
                        return CompletableFuture.completedFuture(new DeleteDisposition(false, null));
                    }
                    if (terminal.getAsBoolean()) {
                        return CompletableFuture.failedFuture(new IllegalStateException(
                                "World removal stopped after quarantining its directory."));
                    }
                    return CompletableFuture.supplyAsync(() -> {
                        requireNotTerminal(terminal, "quarantine deletion");
                        return deleteQuarantine(quarantined);
                    }, ioExecutor);
                });
    }

    private static void requireNotTerminal(BooleanSupplier terminal, String stage) {
        if (terminal.getAsBoolean()) {
            throw new IllegalStateException("World removal stopped before " + stage + ".");
        }
    }

    private BukkitInspection inspectRuntime(WorldRemovalPathPolicy.Target target) {
        World world = WorldIdentity.resolve(target.worldKey()).orElse(null);
        PlatformChunkGenerator generator = null;
        if (world != null) {
            Path loadedDirectory = world.getWorldFolder().toPath().toAbsolutePath().normalize();
            WorldRemovalPathPolicy.validateStorageRoot(target.levelRoot(), target.worldKey(), loadedDirectory);
            generator = IrisToolbelt.access(world);
        }
        boolean registryManaged = IrisWorlds.get().getWorlds().containsKey(target.worldKey().toString());
        return new BukkitInspection(world, generator, registryManaged);
    }

    private DiskInspection inspectDisk(WorldRemovalPathPolicy.Target target) {
        WorldRemovalPathPolicy.validateStoragePath(
                target.levelRoot(),
                target.worldKey(),
                target.worldDirectory()
        );
        WorldRemovalPathPolicy.validateStorageRoot(
                target.levelRoot(),
                target.worldKey(),
                target.storageDirectory()
        );
        boolean directoryPresent = Files.isDirectory(target.storageDirectory(), LinkOption.NOFOLLOW_LINKS);
        YamlConfiguration configuration = YamlConfiguration.loadConfiguration(ServerProperties.BUKKIT_YML);
        String generator = bukkitGenerator(configuration, target);
        boolean configurationManaged = generator != null
                && (generator.equalsIgnoreCase("Iris") || generator.regionMatches(true, 0, "Iris:", 0, 5));
        boolean conflictingConfiguration = generator != null && !configurationManaged;
        return new DiskInspection(configurationManaged, conflictingConfiguration, directoryPresent);
    }

    private EvacuationPlan createEvacuationPlan(World source) {
        List<Player> players = List.copyOf(source.getPlayers());
        Location destination = null;
        for (World candidate : Bukkit.getWorlds()) {
            if (!WorldIdentity.key(candidate).equals(WorldIdentity.key(source))) {
                destination = candidate.getSpawnLocation().clone();
                break;
            }
        }
        return new EvacuationPlan(players, destination);
    }

    private CompletableFuture<Void> teleport(Player player, World source, Location destination) {
        CompletableFuture<Void> result = new CompletableFuture<>();
        Runnable operation = () -> {
            try {
                if (!WorldIdentity.key(player.getWorld()).equals(WorldIdentity.key(source))) {
                    result.complete(null);
                    return;
                }
                CompletableFuture<Boolean> teleportFuture = BukkitPlatform.teleportAsync(player, destination);
                if (teleportFuture == null) {
                    result.completeExceptionally(new IllegalStateException(
                            "No teleport completion future was returned for " + player.getName() + "."
                    ));
                    return;
                }
                teleportFuture.whenComplete((success, throwable) -> {
                    if (throwable != null) {
                        result.completeExceptionally(throwable);
                    } else if (!Boolean.TRUE.equals(success)) {
                        result.completeExceptionally(new IllegalStateException(
                                "Player evacuation was refused for " + player.getName() + "."
                        ));
                    } else {
                        result.complete(null);
                    }
                });
            } catch (Throwable failure) {
                result.completeExceptionally(failure);
            }
        };
        boolean scheduled = Scheduler.runEntity(player, operation, 0, () -> result.completeExceptionally(
                new IllegalStateException("Player retired before evacuation: " + player.getName() + ".")
        ));
        if (!scheduled) {
            result.completeExceptionally(new IllegalStateException(
                    "Failed to schedule evacuation for " + player.getName() + "."
            ));
        }
        return result;
    }

    private Path queueDeletionIntent(WorldRemovalPathPolicy.Target target, Path quarantine) {
        WorldRemovalPathPolicy.validateStoragePath(
                target.levelRoot(),
                target.worldKey(),
                target.worldDirectory()
        );
        WorldRemovalPathPolicy.validateStorageRoot(
                target.levelRoot(),
                target.worldKey(),
                target.storageDirectory()
        );
        Path storageDirectory = target.storageDirectory();
        if (!Files.exists(storageDirectory, LinkOption.NOFOLLOW_LINKS)) {
            return null;
        }
        if (!Files.isDirectory(storageDirectory, LinkOption.NOFOLLOW_LINKS)) {
            throw new RemovalFailure(
                    RemovalStatus.QUARANTINE_FAILED,
                    new IOException("Iris world target is not a directory: " + storageDirectory)
            );
        }

        requireSafeQuarantineParent(target, quarantine);

        WorldDeletionQueue deletionQueue = IrisServices.getOrNull(WorldDeletionQueue.class);
        if (deletionQueue == null) {
            throw new RemovalFailure(
                    RemovalStatus.QUARANTINE_FAILED,
                    new IOException("World deletion queue is unavailable; no files were moved.")
            );
        }
        try {
            deletionQueue.queueExactForStartupDeletion(List.of(quarantine.getFileName().toString()));
            return quarantine;
        } catch (IOException failure) {
            throw new RemovalFailure(RemovalStatus.QUARANTINE_FAILED, failure);
        }
    }

    private Path quarantineWorld(WorldRemovalPathPolicy.Target target, Path quarantine) {
        if (WorldIdentity.resolve(target.worldKey()).isPresent()) {
            throw new RemovalFailure(
                    RemovalStatus.QUARANTINE_FAILED,
                    new IllegalStateException("World became loaded again before quarantine: "
                            + target.worldKey() + ".")
            );
        }
        WorldRemovalPathPolicy.validateStoragePath(
                target.levelRoot(),
                target.worldKey(),
                target.worldDirectory()
        );
        WorldRemovalPathPolicy.validateStorageRoot(
                target.levelRoot(),
                target.worldKey(),
                target.storageDirectory()
        );
        Path storageDirectory = target.storageDirectory();
        if (!Files.exists(storageDirectory, LinkOption.NOFOLLOW_LINKS)) {
            return null;
        }
        if (!Files.isDirectory(storageDirectory, LinkOption.NOFOLLOW_LINKS)) {
            throw new RemovalFailure(
                    RemovalStatus.QUARANTINE_FAILED,
                    new IOException("Iris world target is not a directory: " + storageDirectory)
            );
        }
        try {
            try {
                Files.move(storageDirectory, quarantine, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException unsupported) {
                Files.move(storageDirectory, quarantine);
            }
            return quarantine;
        } catch (IOException failure) {
            throw new RemovalFailure(RemovalStatus.QUARANTINE_FAILED, failure);
        }
    }

    private static void requireSafeQuarantineParent(
            WorldRemovalPathPolicy.Target target,
            Path quarantine
    ) {
        Path expectedParent = target.levelRoot().resolve("dimensions/iris").toAbsolutePath().normalize();
        if (!Objects.equals(quarantine.getParent(), expectedParent)) {
            throw new RemovalFailure(
                    RemovalStatus.QUARANTINE_FAILED,
                    new IOException("Iris quarantine path is outside its exact namespace root: " + quarantine)
            );
        }
        try {
            Path current = target.levelRoot().toAbsolutePath().normalize();
            for (Path segment : target.levelRoot().relativize(expectedParent)) {
                current = current.resolve(segment);
                if (Files.isSymbolicLink(current)) {
                    throw new IOException("Iris quarantine storage contains a symbolic link: " + current);
                }
            }
            Files.createDirectories(expectedParent);
        } catch (IOException failure) {
            throw new RemovalFailure(RemovalStatus.QUARANTINE_FAILED, failure);
        }
    }

    private DeleteDisposition deleteQuarantine(Path quarantine) {
        try {
            SnapshotDirectoryTreeDeleter.delete(quarantine);
            return new DeleteDisposition(false, quarantine);
        } catch (Exception deletionFailure) {
            IrisLogging.reportError(
                    "Immediate Iris world deletion failed; startup cleanup remains queued for " + quarantine + ".",
                    deletionFailure
            );
            return new DeleteDisposition(true, quarantine);
        }
    }

    private static <T> CompletableFuture<T> onGlobal(Supplier<T> supplier) {
        CompletableFuture<T> result = new CompletableFuture<>();
        boolean scheduled = Scheduler.runGlobal(() -> {
            try {
                result.complete(supplier.get());
            } catch (Throwable failure) {
                result.completeExceptionally(failure);
            }
        });
        if (!scheduled) {
            result.completeExceptionally(new IllegalStateException("Failed to schedule world removal on the global thread."));
        }
        return result;
    }

    private record BukkitInspection(
            World world,
            PlatformChunkGenerator generator,
            boolean registryManaged
    ) {
    }

    private record DiskInspection(
            boolean configurationManaged,
            boolean conflictingConfiguration,
            boolean directoryPresent
    ) {
    }

    private record EvacuationPlan(List<Player> players, Location destination) {
        private EvacuationPlan {
            Objects.requireNonNull(players, "players");
        }
    }
}
