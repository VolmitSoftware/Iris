/*
 * Iris is a World Generator for Minecraft Bukkit Servers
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

package art.arcane.iris.studio;

import art.arcane.iris.platform.generation.PlatformChunkGenerator;
import art.arcane.iris.spi.IrisLogging;
import art.arcane.iris.spi.TaskBoundary;
import art.arcane.iris.studio.workspace.IrisProject;
import art.arcane.iris.world.GeneratedWorlds;
import art.arcane.iris.world.IrisCreator;
import art.arcane.iris.world.IrisWorldStorage;
import art.arcane.iris.world.WorldEvacuation;
import art.arcane.iris.world.lifecycle.WorldLifecycleService;
import art.arcane.iris.world.runtime.TransientWorldCleanupSupport;
import art.arcane.iris.world.runtime.WorldDeletionQueue;
import art.arcane.volmlib.util.bukkit.WorldIdentity;
import org.bukkit.Bukkit;
import org.bukkit.World;

import java.io.IOException;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.concurrent.CompletableFuture;

/**
 * Closes the Studio worlds when the plugin disables and queues their folders for deletion on the next startup,
 * since a world that is still loaded cannot be deleted now.
 */
public final class StudioWorldShutdown {
    private static final String MAINTENANCE_REASON = "studio-disable";

    private final GeneratedWorlds worlds;
    private final WorldEvacuation evacuation;
    private final WorldDeletionQueue deletions;

    public StudioWorldShutdown(GeneratedWorlds worlds, WorldEvacuation evacuation, WorldDeletionQueue deletions) {
        this.deletions = deletions;
        this.worlds = worlds;
        this.evacuation = evacuation;
    }

    /** Closes every Studio world and returns the names of the world folders to delete. */
    LinkedHashSet<String> closeStudioWorlds(IrisProject activeProject, boolean stopping) {
        LinkedHashSet<String> worldNamesToDelete = new LinkedHashSet<>(
                TransientWorldCleanupSupport.collectTransientStudioWorldNames(IrisWorldStorage.levelRoot()));
        addActiveProjectWorld(activeProject, worldNamesToDelete);
        for (World world : Bukkit.getWorlds()) {
            if (!worlds.isIrisWorld(world) || !worlds.isStudio(world)) {
                continue;
            }
            worldNamesToDelete.add(IrisWorldStorage.logicalName(world));
            closeStudioWorld(world, worlds.access(world), stopping);
        }
        return worldNamesToDelete;
    }

    void scheduleDeletion(LinkedHashSet<String> worldNamesToDelete) {
        unregisterTransientWorlds();
        queueDeletionOnStartup(worldNamesToDelete);
    }

    private static void addActiveProjectWorld(IrisProject activeProject, LinkedHashSet<String> worldNames) {
        StudioWorldRuntime activeProvider = activeProject == null ? null : activeProject.getActiveProvider();
        if (activeProvider == null) {
            return;
        }
        String activeWorldName = IrisWorldStorage.logicalName(
                WorldIdentity.parse(activeProvider.getTarget().getWorld().identity()));
        if (activeWorldName != null && !activeWorldName.isBlank()) {
            worldNames.add(activeWorldName);
        }
    }

    private void closeStudioWorld(World world, PlatformChunkGenerator generator, boolean stopping) {
        if (!stopping) {
            destroyStudioWorld(world, generator);
            return;
        }
        if (generator != null) {
            TaskBoundary.run("Failed to close studio generator for \"" + world.getName() + "\" during shutdown.",
                    generator::close);
        }
    }

    private void destroyStudioWorld(World world, PlatformChunkGenerator generator) {
        TaskBoundary.run("Failed to evacuate studio world \"" + world.getName() + "\" during shutdown cleanup.",
                () -> evacuation.evacuate(world));
        // Entered after the evacuation: maintenance that forbids mantle stages refuses every chunk, and Folia
        // treats a refused chunk as a chunk system failure.
        worlds.beginMaintenance(world, MAINTENANCE_REASON, true);
        boolean unloadStarted = TaskBoundary.run(
                "Failed to unload studio world \"" + world.getName() + "\" during shutdown cleanup.",
                () -> unloadAndClose(world, generator));
        if (!unloadStarted) {
            worlds.endMaintenance(world, MAINTENANCE_REASON, true);
        }
    }

    private void unloadAndClose(World world, PlatformChunkGenerator generator) {
        WorldLifecycleService.get().unloadAsync(world, false)
                .thenCompose(unloaded -> {
                    if (!Boolean.TRUE.equals(unloaded) || generator == null) {
                        return CompletableFuture.completedFuture(Boolean.TRUE.equals(unloaded));
                    }
                    return generator.closeAsync().thenApply(ignored -> true);
                })
                .whenComplete((unloaded, throwable) -> {
                    worlds.endMaintenance(world, MAINTENANCE_REASON, true);
                    if (throwable != null) {
                        IrisLogging.reportError("Failed to unload studio world \"" + world.getName()
                                + "\" during disable cleanup; startup deletion remains queued.", throwable);
                    } else if (!Boolean.TRUE.equals(unloaded)) {
                        IrisLogging.warn("Studio world \"" + world.getName()
                                + "\" remained loaded during disable cleanup; startup deletion remains queued.");
                    }
                });
    }

    private static void unregisterTransientWorlds() {
        try {
            IrisCreator.removeTransientStudioWorldsFromBukkitYml();
        } catch (IOException | RuntimeException e) {
            IrisLogging.reportError("Failed to unregister transient studio worlds from bukkit.yml during shutdown.", e);
        }
    }

    private void queueDeletionOnStartup(LinkedHashSet<String> worldNamesToDelete) {
        LinkedHashSet<String> normalizedNames = new LinkedHashSet<>();
        for (String worldName : worldNamesToDelete) {
            String baseWorldName = TransientWorldCleanupSupport.transientStudioBaseWorldName(worldName);
            if (baseWorldName != null) {
                normalizedNames.add(baseWorldName);
            } else if (worldName != null && !worldName.isBlank()) {
                normalizedNames.add(worldName);
            }
        }
        if (normalizedNames.isEmpty()) {
            return;
        }
        try {
            deletions.queueFamilyForStartupDeletion(List.copyOf(normalizedNames));
        } catch (IOException e) {
            IrisLogging.reportError("Failed to queue studio world deletion on startup.", e);
        }
    }
}
