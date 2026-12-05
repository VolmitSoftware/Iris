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

package art.arcane.iris.testsupport;

import art.arcane.iris.world.task.RegionScheduler;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Entity;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.concurrent.Future;
import java.util.concurrent.FutureTask;
import java.util.function.Supplier;

/**
 * A scheduler for tests, driven by hand on the test thread.
 * <p>
 * By default every immediate task runs inline and the caller owns every region and entity, as on the server thread of
 * a non-Folia server. A delayed task waits in {@link #queued()} until the test runs it, and a repeating task waits in
 * {@link #repeating()}. {@link #holdTasks()} queues immediate server-thread, entity and region tasks too, and
 * {@link #rejectTasks()} refuses them the way an unbound platform does. Async work is not tied to the platform: it
 * runs inline unless {@link #runAsyncOn(Executor)} hands it elsewhere, such as a queue or real threads.
 */
public final class FakeScheduler implements RegionScheduler {
    private final List<QueuedTask> queued = new ArrayList<>();
    private final Map<Integer, Runnable> repeating = new LinkedHashMap<>();
    private Admission admission = Admission.RUN_INLINE;
    private boolean ownsRegions = true;
    private boolean folia;
    private boolean primaryThread = true;
    private Executor asyncExecutor = Runnable::run;
    private int nextRepeatingId = 1;
    private long pausedMillis;

    private enum Admission {
        RUN_INLINE,
        HOLD,
        REJECT
    }

    /**
     * Where a queued task was sent: the entity or the world it targets, or null for the server thread and async work.
     */
    public record QueuedTask(Object target, Runnable task, int delayTicks, Runnable retired) {
        public void run() {
            task.run();
        }

        public void retire() {
            retired.run();
        }
    }

    public FakeScheduler holdTasks() {
        admission = Admission.HOLD;
        return this;
    }

    public FakeScheduler rejectTasks() {
        admission = Admission.REJECT;
        return this;
    }

    public FakeScheduler ownNothing() {
        ownsRegions = false;
        return this;
    }

    public FakeScheduler asFolia() {
        folia = true;
        return this;
    }

    public FakeScheduler offPrimaryThread() {
        primaryThread = false;
        return this;
    }

    public FakeScheduler runAsyncOn(Executor executor) {
        asyncExecutor = executor;
        return this;
    }

    public synchronized List<QueuedTask> queued() {
        return List.copyOf(queued);
    }

    public synchronized Map<Integer, Runnable> repeating() {
        return Map.copyOf(repeating);
    }

    /**
     * Runs the queued tasks in submission order, including any they queue while running.
     */
    public void runQueued() {
        QueuedTask next;
        while ((next = pollQueued()) != null) {
            next.run();
        }
    }

    /**
     * Runs the oldest queued task.
     *
     * @throws IllegalStateException if nothing is queued
     */
    public void runNextQueued() {
        QueuedTask next = pollQueued();
        if (next == null) {
            throw new IllegalStateException("No task is queued.");
        }
        next.run();
    }

    /**
     * How long workers asked to pause in total; the fake returns at once instead of blocking them.
     */
    public synchronized long pausedMillis() {
        return pausedMillis;
    }

    public void runRepeatingOnce() {
        List<Runnable> tasks;
        synchronized (this) {
            tasks = List.copyOf(repeating.values());
        }
        tasks.forEach(Runnable::run);
    }

    @Override
    public void runOnServerThread(Runnable task) {
        submit(null, task, 0, null);
    }

    @Override
    public void runOnServerThreadLater(Runnable task, int delayTicks) {
        submit(null, task, delayTicks, null);
    }

    @Override
    public CompletableFuture<Void> completeOnServerThread(Runnable task) {
        CompletableFuture<Void> future = new CompletableFuture<>();
        if (!submit(null, () -> settle(future, task), 0, null)) {
            future.completeExceptionally(new IllegalStateException("The fake scheduler rejected the task."));
        }
        return future;
    }

    @Override
    public <T> CompletableFuture<T> supplyOnServerThread(Supplier<T> task) {
        CompletableFuture<T> future = new CompletableFuture<>();
        if (!submit(null, () -> settleSupplied(future, task), 0, null)) {
            future.completeExceptionally(new IllegalStateException("The fake scheduler rejected the task."));
        }
        return future;
    }

    @Override
    public void runAsync(Runnable task) {
        submitAsyncTask(task, 0);
    }

    @Override
    public void runAsyncLater(Runnable task, int delayTicks) {
        submitAsyncTask(task, delayTicks);
    }

    @Override
    public <T> Future<T> submitAsync(Callable<T> task) {
        FutureTask<T> future = new FutureTask<>(task);
        submitAsyncTask(future, 0);
        return future;
    }

    @Override
    public CompletableFuture<Void> completeAsync(Runnable task) {
        CompletableFuture<Void> future = new CompletableFuture<>();
        submitAsyncTask(() -> settle(future, task), 0);
        return future;
    }

    @Override
    public int repeatOnServerThread(Runnable task, int intervalTicks) {
        return trackRepeating(task);
    }

    @Override
    public int repeatAsync(Runnable task, int intervalTicks) {
        return trackRepeating(task);
    }

    @Override
    public synchronized void cancelRepeating(int taskId) {
        repeating.remove(taskId);
    }

    @Override
    public boolean isPrimaryThread() {
        return primaryThread;
    }

    @Override
    public synchronized boolean pauseWorker(long millis) {
        pausedMillis += millis;
        return true;
    }

    @Override
    public boolean isFolia() {
        return folia;
    }

    @Override
    public boolean isOwnedByCurrentRegion(Entity entity) {
        return entity != null && ownsRegions;
    }

    @Override
    public boolean isOwnedByCurrentRegion(World world, int chunkX, int chunkZ) {
        return world != null && ownsRegions;
    }

    @Override
    public boolean runEntity(Entity entity, Runnable task) {
        return runEntity(entity, task, 0);
    }

    @Override
    public boolean runEntity(Entity entity, Runnable task, int delayTicks) {
        return entity != null && task != null && submit(entity, task, delayTicks, null);
    }

    @Override
    public boolean runEntity(Entity entity, Runnable task, int delayTicks, Runnable retired) {
        return entity != null && task != null && submit(entity, task, delayTicks, retired);
    }

    @Override
    public boolean runRegion(World world, int chunkX, int chunkZ, Runnable task) {
        return runRegion(world, chunkX, chunkZ, task, 0);
    }

    @Override
    public boolean runRegion(World world, int chunkX, int chunkZ, Runnable task, int delayTicks) {
        return world != null && task != null && submit(world, task, delayTicks, null);
    }

    @Override
    public CompletableFuture<Void> completeInRegion(World world, int chunkX, int chunkZ, Runnable task) {
        CompletableFuture<Void> future = new CompletableFuture<>();
        if (!runRegion(world, chunkX, chunkZ, () -> settle(future, task))) {
            future.completeExceptionally(new IllegalStateException("The fake scheduler rejected the region task."));
        }
        return future;
    }

    @Override
    public boolean runAt(Location location, Runnable task) {
        return runAt(location, task, 0);
    }

    @Override
    public boolean runAt(Location location, Runnable task, int delayTicks) {
        return location != null && runRegion(location.getWorld(), location.getBlockX() >> 4,
                location.getBlockZ() >> 4, task, delayTicks);
    }

    @Override
    public boolean runGlobal(Runnable task) {
        return task != null && submit(null, task, 0, null);
    }

    private void submitAsyncTask(Runnable task, int delayTicks) {
        if (delayTicks > 0) {
            enqueue(new QueuedTask(null, task, delayTicks, null));
            return;
        }
        asyncExecutor.execute(task);
    }

    private boolean submit(Object target, Runnable task, int delayTicks, Runnable retired) {
        if (admission == Admission.REJECT) {
            return false;
        }
        if (admission == Admission.HOLD || delayTicks > 0) {
            enqueue(new QueuedTask(target, task, delayTicks, retired));
            return true;
        }
        task.run();
        return true;
    }

    private synchronized void enqueue(QueuedTask task) {
        queued.add(task);
    }

    private synchronized QueuedTask pollQueued() {
        return queued.isEmpty() ? null : queued.removeFirst();
    }

    private synchronized int trackRepeating(Runnable task) {
        if (admission == Admission.REJECT) {
            return NOT_SCHEDULED;
        }
        int id = nextRepeatingId++;
        repeating.put(id, task);
        return id;
    }

    private static void settle(CompletableFuture<Void> future, Runnable task) {
        try {
            task.run();
            future.complete(null);
        } catch (RuntimeException | Error failure) {
            future.completeExceptionally(failure);
        }
    }

    private static <T> void settleSupplied(CompletableFuture<T> future, Supplier<T> task) {
        try {
            future.complete(task.get());
        } catch (RuntimeException | Error failure) {
            future.completeExceptionally(failure);
        }
    }
}
