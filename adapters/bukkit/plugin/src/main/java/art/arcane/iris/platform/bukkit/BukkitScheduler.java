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

package art.arcane.iris.platform.bukkit;

import art.arcane.iris.spi.IrisLogging;
import art.arcane.iris.spi.PlatformScheduler;
import art.arcane.iris.world.task.Scheduler;
import art.arcane.iris.world.task.SchedulingBackend;
import art.arcane.volmlib.nativelib.terrain.NativeWorld;
import art.arcane.volmlib.util.scheduling.FoliaScheduler;
import org.bukkit.Bukkit;
import org.bukkit.World;
import org.bukkit.plugin.Plugin;

/**
 * Bukkit adapter dispatching platform tasks through Bukkit's scheduler, or Folia's global, region and async
 * schedulers on a regionized server. It stops accepting work once the hosting plugin is disabled.
 */
public final class BukkitScheduler implements PlatformScheduler, SchedulingBackend {
    @Override
    public void global(Runnable task) {
        Scheduler.runOnServerThread(task);
    }

    @Override
    public void region(NativeWorld world, int chunkX, int chunkZ, Runnable task) {
        World bukkitWorld = (World) world.nativeHandle();
        if (!Scheduler.runRegion(bukkitWorld, chunkX, chunkZ, task)) {
            Scheduler.runOnServerThread(task);
        }
    }

    @Override
    public void async(Runnable task) {
        Scheduler.runAsync(task);
    }

    @Override
    public void laterGlobal(Runnable task, int ticks) {
        Scheduler.runOnServerThreadLater(task, ticks);
    }

    @Override
    public void laterRegion(NativeWorld world, int chunkX, int chunkZ, Runnable task, int ticks) {
        World bukkitWorld = (World) world.nativeHandle();
        if (!Scheduler.runRegion(bukkitWorld, chunkX, chunkZ, task, ticks)) {
            Scheduler.runOnServerThreadLater(task, ticks);
        }
    }

    @Override
    public boolean acceptsTasks() {
        return BukkitPlatform.hasPlugin() && BukkitPlatform.plugin().isEnabled();
    }

    @Override
    public boolean isRegionized() {
        return FoliaScheduler.isFolia(Bukkit.getServer());
    }

    @Override
    public boolean isServerThread() {
        return FoliaScheduler.isPrimaryThread();
    }

    @Override
    public void runOnServerThread(Runnable task) {
        if (isRegionized()) {
            if (runGlobalImmediate(task)) {
                return;
            }

            throw new IllegalStateException("Failed to schedule sync task on Folia runtime.");
        }

        try {
            Bukkit.getScheduler().scheduleSyncDelayedTask(plugin(), task);
        } catch (UnsupportedOperationException e) {
            FoliaScheduler.forceFoliaThreading(Bukkit.getServer());
            if (runGlobalImmediate(task)) {
                return;
            }

            throw new IllegalStateException("Failed to schedule sync task (Folia scheduler unavailable, BukkitScheduler unsupported).", e);
        }
    }

    @Override
    public boolean runOnServerThreadLater(Runnable task, int delayTicks) {
        if (delayTicks <= 0) {
            runOnServerThread(task);
            return true;
        }

        if (isRegionized()) {
            return runGlobalDelayed(task, delayTicks);
        }

        try {
            Bukkit.getScheduler().scheduleSyncDelayedTask(plugin(), task, delayTicks);
        } catch (UnsupportedOperationException e) {
            FoliaScheduler.forceFoliaThreading(Bukkit.getServer());
            if (runGlobalDelayed(task, delayTicks)) {
                return true;
            }

            throw new IllegalStateException("Failed to schedule delayed sync task (Folia scheduler unavailable, BukkitScheduler unsupported).", e);
        } catch (Exception e) {
            IrisLogging.reportError(e);
        }
        return true;
    }

    @Override
    public boolean runGlobal(Runnable task) {
        if (isRegionized()) {
            return FoliaScheduler.runGlobal(plugin(), task);
        }

        if (Bukkit.isPrimaryThread()) {
            task.run();
            return true;
        }

        try {
            Bukkit.getScheduler().runTask(plugin(), task);
            return true;
        } catch (UnsupportedOperationException e) {
            FoliaScheduler.forceFoliaThreading(Bukkit.getServer());
            return FoliaScheduler.runGlobal(plugin(), task);
        }
    }

    @Override
    public boolean runOnPlatformPool(Runnable task, int delayTicks) {
        if (!acceptsTasks()) {
            return false;
        }

        if (isRegionized()) {
            return delayTicks <= 0
                    ? FoliaScheduler.runAsync(plugin(), task)
                    : FoliaScheduler.runAsync(plugin(), task, delayTicks);
        }

        try {
            if (delayTicks <= 0) {
                Bukkit.getScheduler().runTaskAsynchronously(plugin(), task);
            } else {
                Bukkit.getScheduler().runTaskLaterAsynchronously(plugin(), task, delayTicks);
            }
            return true;
        } catch (Exception e) {
            IrisLogging.reportError(e);
            return false;
        }
    }

    @Override
    public void cancelPlatformTasks() {
        if (!BukkitPlatform.hasPlugin()) {
            return;
        }

        FoliaScheduler.cancelTasks(plugin());

        try {
            Bukkit.getScheduler().cancelTasks(plugin());
        } catch (UnsupportedOperationException ex) {
            // Folia blocks BukkitScheduler usage.
            IrisLogging.debug("Skipping BukkitScheduler#cancelTasks for Iris on this server.");
        }
    }

    private static Plugin plugin() {
        return BukkitPlatform.plugin();
    }

    private boolean runGlobalImmediate(Runnable task) {
        if (!isRegionized()) {
            return false;
        }

        if (isServerThread()) {
            task.run();
            return true;
        }

        return FoliaScheduler.runGlobal(plugin(), task);
    }

    private boolean runGlobalDelayed(Runnable task, int delayTicks) {
        if (!isRegionized()) {
            return false;
        }

        return FoliaScheduler.runGlobal(plugin(), task, delayTicks);
    }
}
