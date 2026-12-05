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

package art.arcane.iris.world.task;

import art.arcane.iris.platform.bukkit.BukkitPlatform;
import art.arcane.iris.spi.FutureCompletion;
import art.arcane.iris.spi.IrisLogging;
import art.arcane.volmlib.util.function.NastyRunnable;
import art.arcane.volmlib.util.scheduling.FoliaScheduler;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Entity;

import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Future;
import java.util.function.Supplier;

/**
 * {@link Scheduling} for Bukkit code, plus the hops to the thread owning an entity, a chunk or a location, which is
 * that entity's or chunk's region thread on Folia and the server thread elsewhere.
 */
public final class Scheduler {
    private Scheduler() {
    }

    public static void runAsync(Runnable a) {
        Scheduling.runAsync(a);
    }

    public static void runAsyncOnServerScheduler(Runnable a) {
        Scheduling.runAsyncOnServerScheduler(a);
    }

    public static <T> Future<T> submitAsync(Callable<T> a) {
        return Scheduling.submitAsync(a);
    }

    public static void attemptAsync(NastyRunnable r) {
        Scheduling.attemptAsync(r);
    }

    public static boolean sleep(long ms) {
        return Scheduling.sleep(ms);
    }

    public static boolean attempt(NastyRunnable r) {
        return Scheduling.attempt(r);
    }

    public static Throwable attemptCatch(NastyRunnable r) {
        return Scheduling.attemptCatch(r);
    }

    public static <T> T attempt(Supplier<T> t, T i) {
        return Scheduling.attempt(t, i);
    }

    public static boolean isFolia() {
        return Scheduling.isRegionized();
    }

    public static boolean isPrimaryThread() {
        return Scheduling.isPrimaryThread();
    }

    public static boolean isOwnedByCurrentRegion(Entity entity) {
        if (entity == null) {
            return false;
        }

        if (!isFolia()) {
            return isPrimaryThread();
        }

        return FoliaScheduler.isOwnedByCurrentRegion(entity);
    }

    public static boolean isOwnedByCurrentRegion(World world, int chunkX, int chunkZ) {
        if (world == null) {
            return false;
        }

        if (!isFolia()) {
            return isPrimaryThread();
        }

        return FoliaScheduler.isOwnedByCurrentRegion(world, chunkX, chunkZ);
    }

    public static boolean runEntity(Entity entity, Runnable runnable) {
        if (entity == null || runnable == null) {
            return false;
        }

        if (isFolia()) {
            if (isOwnedByCurrentRegion(entity)) {
                runnable.run();
                return true;
            }

            return runEntityImmediate(entity, runnable);
        }

        if (isPrimaryThread()) {
            runnable.run();
            return true;
        }

        runOnServerThread(runnable);
        return true;
    }

    public static boolean runEntity(Entity entity, Runnable runnable, int delayTicks) {
        if (entity == null || runnable == null) {
            return false;
        }

        if (delayTicks <= 0) {
            return runEntity(entity, runnable);
        }

        if (isFolia() && runEntityDelayed(entity, runnable, delayTicks)) {
            return true;
        }

        runOnServerThreadLater(() -> runEntity(entity, runnable), delayTicks);
        return true;
    }

    public static boolean runEntity(Entity entity, Runnable runnable, int delayTicks, Runnable retired) {
        if (retired == null) {
            return runEntity(entity, runnable, delayTicks);
        }

        if (entity == null || runnable == null) {
            return false;
        }

        if (isFolia()) {
            return FoliaScheduler.runEntity(BukkitPlatform.plugin(), entity, runnable, Math.max(0, delayTicks), retired);
        }

        Runnable guarded = () -> {
            if (entity.isValid()) {
                runnable.run();
            } else {
                retired.run();
            }
        };
        return runEntity(entity, guarded, delayTicks);
    }

    public static boolean runRegion(World world, int chunkX, int chunkZ, Runnable runnable) {
        if (world == null || runnable == null) {
            return false;
        }

        if (isFolia() && isOwnedByCurrentRegion(world, chunkX, chunkZ)) {
            runnable.run();
            return true;
        }
        if (!Scheduling.canSchedule()) {
            return false;
        }

        if (runRegionImmediate(world, chunkX, chunkZ, runnable)) {
            return true;
        }

        if (isFolia()) {
            IrisLogging.debug("Failed to schedule immediate region task for " + world.getName() + "@" + chunkX + "," + chunkZ + " on Folia.");
            return false;
        }

        runOnServerThread(runnable);
        return true;
    }

    public static CompletableFuture<Void> completeInRegion(
            World world,
            int chunkX,
            int chunkZ,
            Runnable runnable
    ) {
        if (world == null || runnable == null) {
            return CompletableFuture.failedFuture(new IllegalArgumentException(
                    "Region task world and runnable are required."));
        }

        if (isFolia()) {
            CompletableFuture<Void> future = new CompletableFuture<>();
            if (isOwnedByCurrentRegion(world, chunkX, chunkZ)) {
                FutureCompletion.run(future, runnable::run);
                return future;
            }
            if (!runRegionImmediate(
                    world,
                    chunkX,
                    chunkZ,
                    () -> FutureCompletion.run(future, runnable::run))) {
                future.completeExceptionally(new IllegalStateException(
                        "Failed to schedule region task for " + world.getName()
                                + "@" + chunkX + "," + chunkZ + "."));
            }
            return future;
        }

        if (isPrimaryThread()) {
            CompletableFuture<Void> future = new CompletableFuture<>();
            FutureCompletion.run(future, runnable::run);
            return future;
        }
        return completeOnServerThread(runnable);
    }

    public static boolean runGlobal(Runnable runnable) {
        return Scheduling.runGlobal(runnable);
    }

    public static boolean runRegion(World world, int chunkX, int chunkZ, Runnable runnable, int delayTicks) {
        if (world == null || runnable == null) {
            return false;
        }

        if (delayTicks <= 0) {
            return runRegion(world, chunkX, chunkZ, runnable);
        }
        if (!Scheduling.canSchedule()) {
            return false;
        }

        if (runRegionDelayed(world, chunkX, chunkZ, runnable, delayTicks)) {
            return true;
        }

        if (isFolia()) {
            IrisLogging.debug("Failed to schedule delayed region task for " + world.getName() + "@" + chunkX + "," + chunkZ
                    + " (" + delayTicks + "t) on Folia.");
            return false;
        }

        runOnServerThreadLater(runnable, delayTicks);
        return true;
    }

    public static boolean runAt(Location location, Runnable runnable) {
        if (location == null || runnable == null || location.getWorld() == null) {
            return false;
        }

        return runRegion(location.getWorld(), location.getBlockX() >> 4, location.getBlockZ() >> 4, runnable);
    }

    public static boolean runAt(Location location, Runnable runnable, int delayTicks) {
        if (location == null || runnable == null || location.getWorld() == null) {
            return false;
        }

        return runRegion(location.getWorld(), location.getBlockX() >> 4, location.getBlockZ() >> 4, runnable, delayTicks);
    }

    public static void cancelPluginTasks() {
        Scheduling.cancelPluginTasks();
    }

    public static void runOnServerThread(Runnable r) {
        Scheduling.runOnServerThread(r);
    }

    /**
     * Never returns null; the future always completes, exceptionally if the task throws or cannot be scheduled.
     */
    public static CompletableFuture<Void> completeOnServerThread(Runnable r) {
        return Scheduling.completeOnServerThread(r);
    }

    /**
     * Never returns null; the future always completes, exceptionally if the supplier throws or cannot be scheduled.
     */
    public static <T> CompletableFuture<T> supplyOnServerThread(Supplier<T> r) {
        return Scheduling.supplyOnServerThread(r);
    }

    /**
     * Never returns null; the future always completes, exceptionally if the task throws or cannot be scheduled.
     */
    public static CompletableFuture<Void> completeOnServerThreadLater(Runnable r, int delay) {
        return Scheduling.completeOnServerThreadLater(r, delay);
    }

    /**
     * Never returns null; the future always completes, exceptionally if the task throws or cannot be scheduled.
     */
    public static CompletableFuture<Void> completeAsync(Runnable r) {
        return Scheduling.completeAsync(r);
    }

    public static void runOnServerThreadLater(Runnable r, int delay) {
        Scheduling.runOnServerThreadLater(r, delay);
    }

    public static int repeatOnServerThread(Runnable r, int interval) {
        return Scheduling.repeatOnServerThread(r, interval);
    }

    public static void runAsyncLater(Runnable r, int delay) {
        Scheduling.runAsyncLater(r, delay);
    }

    public static void cancelRepeating(int id) {
        Scheduling.cancelRepeating(id);
    }

    public static int repeatAsync(Runnable r, int interval) {
        return Scheduling.repeatAsync(r, interval);
    }

    private static boolean runRegionImmediate(World world, int chunkX, int chunkZ, Runnable runnable) {
        if (!isFolia()) {
            return false;
        }

        return FoliaScheduler.runRegion(BukkitPlatform.plugin(), world, chunkX, chunkZ, runnable);
    }

    private static boolean runRegionDelayed(World world, int chunkX, int chunkZ, Runnable runnable, int delayTicks) {
        if (!isFolia()) {
            return false;
        }

        return FoliaScheduler.runRegion(BukkitPlatform.plugin(), world, chunkX, chunkZ, runnable, Math.max(0, delayTicks));
    }

    private static boolean runEntityImmediate(Entity entity, Runnable runnable) {
        if (!isFolia()) {
            return false;
        }

        return FoliaScheduler.runEntity(BukkitPlatform.plugin(), entity, runnable);
    }

    private static boolean runEntityDelayed(Entity entity, Runnable runnable, int delayTicks) {
        if (!isFolia()) {
            return false;
        }

        return FoliaScheduler.runEntity(BukkitPlatform.plugin(), entity, runnable, Math.max(0, delayTicks));
    }
}
