package art.arcane.iris.world;

import art.arcane.iris.integration.MultiverseCoreLink;
import art.arcane.iris.pack.AtomicDirectoryPublisher;
import art.arcane.iris.pack.datapack.ServerConfigurator;
import art.arcane.iris.platform.generation.PlatformChunkGenerator;
import art.arcane.iris.spi.CleanupFailures;
import art.arcane.iris.spi.IrisServices;
import art.arcane.iris.world.lifecycle.BukkitWorldConfiguration;
import art.arcane.iris.world.lifecycle.WorldLifecycleService;
import art.arcane.iris.world.runtime.WorldDeletionQueue;
import art.arcane.iris.world.task.Scheduler;
import art.arcane.volmlib.util.bukkit.WorldIdentity;
import org.bukkit.NamespacedKey;
import org.bukkit.World;

import java.io.File;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import static art.arcane.iris.platform.bootstrap.ServerProperties.BUKKIT_YML;

/**
 * Undoes a world creation that failed: releases the world or the generator staged for it, forgets the world's
 * registrations, then deletes its storage now or, when a release step failed or timed out, at the next startup.
 * Every step runs even after an earlier one fails, and each failure is attached to the creation failure.
 */
final class WorldCreationRollback {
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
        Throwable cause = IrisCreator.unwrapFailure(phaseFailure);
        failure.addSuppressed(cause);
        safeToDelete = false;
        if (cause instanceof TimeoutException) {
            ServerConfigurator.restart("World creation rollback timed out for \"" + worldName + "\".");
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
            ServerConfigurator.restart("Multiverse rollback timed out for \"" + worldName + "\".");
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
