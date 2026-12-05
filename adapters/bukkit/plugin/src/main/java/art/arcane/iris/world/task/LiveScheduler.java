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

package art.arcane.iris.world.task;

import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Entity;

import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Future;
import java.util.function.Supplier;

/**
 * The scheduler of the running process: Bukkit's or Folia's when the Bukkit platform is bound, the bound platform's
 * own otherwise. It reads the binding on every call, so a holder follows binds and unbinds.
 */
public final class LiveScheduler implements RegionScheduler {
    private static final LiveScheduler INSTANCE = new LiveScheduler();

    private LiveScheduler() {
    }

    public static RegionScheduler get() {
        return INSTANCE;
    }

    @Override
    public void runOnServerThread(Runnable task) {
        Scheduler.runOnServerThread(task);
    }

    @Override
    public void runOnServerThreadLater(Runnable task, int delayTicks) {
        Scheduler.runOnServerThreadLater(task, delayTicks);
    }

    @Override
    public CompletableFuture<Void> completeOnServerThread(Runnable task) {
        return Scheduler.completeOnServerThread(task);
    }

    @Override
    public <T> CompletableFuture<T> supplyOnServerThread(Supplier<T> task) {
        return Scheduler.supplyOnServerThread(task);
    }

    @Override
    public void runAsync(Runnable task) {
        Scheduler.runAsync(task);
    }

    @Override
    public void runAsyncLater(Runnable task, int delayTicks) {
        Scheduler.runAsyncLater(task, delayTicks);
    }

    @Override
    public <T> Future<T> submitAsync(Callable<T> task) {
        return Scheduler.submitAsync(task);
    }

    @Override
    public CompletableFuture<Void> completeAsync(Runnable task) {
        return Scheduler.completeAsync(task);
    }

    @Override
    public int repeatOnServerThread(Runnable task, int intervalTicks) {
        return Scheduler.repeatOnServerThread(task, intervalTicks);
    }

    @Override
    public int repeatAsync(Runnable task, int intervalTicks) {
        return Scheduler.repeatAsync(task, intervalTicks);
    }

    @Override
    public void cancelRepeating(int taskId) {
        Scheduler.cancelRepeating(taskId);
    }

    @Override
    public boolean isPrimaryThread() {
        return Scheduler.isPrimaryThread();
    }

    @Override
    public boolean pauseWorker(long millis) {
        return Scheduler.sleep(millis);
    }

    @Override
    public boolean isFolia() {
        return Scheduler.isFolia();
    }

    @Override
    public boolean isOwnedByCurrentRegion(Entity entity) {
        return Scheduler.isOwnedByCurrentRegion(entity);
    }

    @Override
    public boolean isOwnedByCurrentRegion(World world, int chunkX, int chunkZ) {
        return Scheduler.isOwnedByCurrentRegion(world, chunkX, chunkZ);
    }

    @Override
    public boolean runEntity(Entity entity, Runnable task) {
        return Scheduler.runEntity(entity, task);
    }

    @Override
    public boolean runEntity(Entity entity, Runnable task, int delayTicks) {
        return Scheduler.runEntity(entity, task, delayTicks);
    }

    @Override
    public boolean runEntity(Entity entity, Runnable task, int delayTicks, Runnable retired) {
        return Scheduler.runEntity(entity, task, delayTicks, retired);
    }

    @Override
    public boolean runRegion(World world, int chunkX, int chunkZ, Runnable task) {
        return Scheduler.runRegion(world, chunkX, chunkZ, task);
    }

    @Override
    public boolean runRegion(World world, int chunkX, int chunkZ, Runnable task, int delayTicks) {
        return Scheduler.runRegion(world, chunkX, chunkZ, task, delayTicks);
    }

    @Override
    public CompletableFuture<Void> completeInRegion(World world, int chunkX, int chunkZ, Runnable task) {
        return Scheduler.completeInRegion(world, chunkX, chunkZ, task);
    }

    @Override
    public boolean runAt(Location location, Runnable task) {
        return Scheduler.runAt(location, task);
    }

    @Override
    public boolean runAt(Location location, Runnable task, int delayTicks) {
        return Scheduler.runAt(location, task, delayTicks);
    }

    @Override
    public boolean runGlobal(Runnable task) {
        return Scheduler.runGlobal(task);
    }
}
