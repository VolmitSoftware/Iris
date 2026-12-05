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

import art.arcane.iris.generation.cache.PreservationRegistry;
import art.arcane.iris.generation.concurrent.MultiBurst;
import art.arcane.iris.spi.FutureCompletion;
import art.arcane.iris.spi.IrisLogging;
import art.arcane.iris.spi.IrisPlatform;
import art.arcane.iris.spi.IrisPlatforms;
import art.arcane.iris.spi.IrisServices;
import art.arcane.iris.spi.PlatformScheduler;
import art.arcane.iris.spi.TaskBoundary;
import art.arcane.volmlib.util.function.NastyRunnable;
import art.arcane.volmlib.util.scheduling.JSupport;
import art.arcane.volmlib.util.scheduling.SchedulerBridge;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;

/**
 * The scheduler of the running process on every platform. The shared worker pool, the futures and the repeating
 * loops live here; the hops to the server thread go to the bound platform's scheduler, through its
 * {@link SchedulingBackend} when it implements one. Delays and intervals are in server ticks.
 * <p>
 * Work submitted while no platform accepts it is dropped: plain submissions return quietly, futures complete
 * exceptionally and repeating submissions answer {@link TaskScheduler#NOT_SCHEDULED}.
 */
public final class Scheduling {
    private static final long MILLIS_PER_TICK = 50L;
    private static final int FIRST_REPEAT_DELAY_TICKS = 1;
    private static final String ASYNC_TASK_FAILURE = "Failed to run async task";
    private static final String REPEATING_TASK_FAILURE = "Failed to run repeating task";
    private static final AtomicInteger TASK_IDS = new AtomicInteger(1);
    private static final Map<Integer, Runnable> REPEATING_CANCELLERS = new ConcurrentHashMap<>();

    static {
        SchedulerBridge.setSyncScheduler(Scheduling::runOnServerThread);
        SchedulerBridge.setDelayedSyncScheduler(Scheduling::runOnServerThreadLater);
        SchedulerBridge.setAsyncScheduler(Scheduling::runAsync);
        SchedulerBridge.setDelayedAsyncScheduler(Scheduling::runAsyncLater);
        SchedulerBridge.setSyncRepeatingScheduler(Scheduling::repeatOnServerThread);
        SchedulerBridge.setAsyncRepeatingScheduler(Scheduling::repeatAsync);
        SchedulerBridge.setCancelScheduler(Scheduling::cancelRepeating);
        SchedulerBridge.setErrorHandler(IrisLogging::reportError);
        SchedulerBridge.setInfoLogger(IrisLogging::debug);
        SchedulerBridge.setThreadRegistrar(Scheduling::preserveThread);
    }

    private Scheduling() {
    }

    public static void runAsync(Runnable task) {
        MultiBurst.burst.lazy(TaskBoundary.guard(ASYNC_TASK_FAILURE, task));
    }

    public static <T> Future<T> submitAsync(Callable<T> task) {
        return MultiBurst.burst.lazySubmit(task);
    }

    public static void attemptAsync(NastyRunnable task) {
        JSupport.attemptAsync(task::run, Scheduling::runAsync);
    }

    public static boolean sleep(long millis) {
        return JSupport.sleep(millis);
    }

    public static boolean attempt(NastyRunnable task) {
        return JSupport.attempt(task::run);
    }

    public static Throwable attemptCatch(NastyRunnable task) {
        return JSupport.attemptCatch(task::run);
    }

    public static <T> T attempt(Supplier<T> supplier, T fallback) {
        return JSupport.attempt(supplier::get, fallback, IrisLogging::reportError);
    }

    /**
     * Whether the bound platform splits the server thread into regions, as Folia does.
     */
    public static boolean isRegionized() {
        return boundBackend().map(SchedulingBackend::isRegionized).orElse(false);
    }

    public static boolean isPrimaryThread() {
        return boundBackend().map(SchedulingBackend::isServerThread).orElse(false);
    }

    /**
     * Whether a bound platform accepts server-thread work right now.
     */
    public static boolean canSchedule() {
        return acceptingBackend().isPresent();
    }

    /**
     * Runs {@code task} on the platform's own pool rather than the shared worker pool, falling back to the shared
     * pool when the platform refuses it.
     */
    public static void runAsyncOnServerScheduler(Runnable task) {
        acceptingBackend().ifPresent(backend -> {
            if (!backend.runOnPlatformPool(task, 0)) {
                runAsyncLater(task, 0);
            }
        });
    }

    public static boolean runGlobal(Runnable task) {
        if (task == null) {
            return false;
        }

        return acceptingBackend().map(backend -> backend.runGlobal(task)).orElse(false);
    }

    public static void runOnServerThread(Runnable task) {
        acceptingBackend().ifPresent(backend -> backend.runOnServerThread(task));
    }

    public static void runOnServerThreadLater(Runnable task, int delayTicks) {
        acceptingBackend().ifPresent(backend -> {
            if (!backend.runOnServerThreadLater(task, delayTicks)) {
                runAsync(() -> runOnServerThreadAfterWaiting(task, delayTicks));
            }
        });
    }

    public static void runAsyncLater(Runnable task, int delayTicks) {
        acceptingBackend().ifPresent(backend -> {
            if (backend.runOnPlatformPool(task, delayTicks)) {
                return;
            }
            if (delayTicks <= 0) {
                runAsync(task);
            } else {
                runAsync(() -> runAfterWaiting(task, delayTicks));
            }
        });
    }

    /**
     * Never returns null; the future always completes, exceptionally if the task throws or cannot be scheduled.
     */
    public static CompletableFuture<Void> completeOnServerThread(Runnable task) {
        CompletableFuture<Void> future = new CompletableFuture<>();
        if (!canSchedule()) {
            future.completeExceptionally(new IllegalStateException("Cannot schedule sync task, no scheduler available."));
            return future;
        }

        FutureCompletion.handOff(future, () -> runOnServerThread(() -> FutureCompletion.run(future, task::run)));
        return future;
    }

    /**
     * Never returns null; the future always completes, exceptionally if the supplier throws or cannot be scheduled.
     */
    public static <T> CompletableFuture<T> supplyOnServerThread(Supplier<T> supplier) {
        CompletableFuture<T> future = new CompletableFuture<>();
        if (!canSchedule()) {
            future.completeExceptionally(new IllegalStateException("Cannot schedule sync task, no scheduler available."));
            return future;
        }

        FutureCompletion.handOff(future, () -> runOnServerThread(() -> FutureCompletion.complete(future, supplier::get)));
        return future;
    }

    /**
     * Never returns null; the future always completes, exceptionally if the task throws or cannot be scheduled.
     */
    public static CompletableFuture<Void> completeOnServerThreadLater(Runnable task, int delayTicks) {
        CompletableFuture<Void> future = new CompletableFuture<>();
        if (!canSchedule()) {
            future.completeExceptionally(new IllegalStateException("Cannot schedule delayed sync task, no scheduler available."));
            return future;
        }

        FutureCompletion.handOff(future, () -> runOnServerThreadLater(() -> FutureCompletion.run(future, task::run), delayTicks));
        return future;
    }

    /**
     * Never returns null; the future always completes, exceptionally if the task throws or cannot be scheduled.
     */
    public static CompletableFuture<Void> completeAsync(Runnable task) {
        CompletableFuture<Void> future = new CompletableFuture<>();
        FutureCompletion.handOff(future, () -> runAsync(() -> FutureCompletion.run(future, task::run)));
        return future;
    }

    public static int repeatOnServerThread(Runnable task, int intervalTicks) {
        return repeat(task, intervalTicks, Scheduling::runOnServerThreadLater);
    }

    public static int repeatAsync(Runnable task, int intervalTicks) {
        return repeat(task, intervalTicks, Scheduling::runAsyncLater);
    }

    public static void cancelRepeating(int taskId) {
        Runnable cancelAction;
        synchronized (REPEATING_CANCELLERS) {
            cancelAction = REPEATING_CANCELLERS.remove(taskId);
        }
        if (cancelAction != null) {
            cancelAction.run();
        }
    }

    /**
     * Stops every repeating task and whatever the platform still holds for Iris.
     */
    public static void cancelPluginTasks() {
        cancelTrackedRepeatingTasks();
        boundBackend().ifPresent(SchedulingBackend::cancelPlatformTasks);
    }

    static void cancelTrackedRepeatingTasks() {
        List<Runnable> cancelActions;
        synchronized (REPEATING_CANCELLERS) {
            cancelActions = new ArrayList<>(REPEATING_CANCELLERS.values());
            REPEATING_CANCELLERS.clear();
        }
        for (Runnable cancelAction : cancelActions) {
            cancelAction.run();
        }
    }

    private static int repeat(Runnable task, int intervalTicks, DelayedSubmission rearm) {
        if (!canSchedule()) {
            return TaskScheduler.NOT_SCHEDULED;
        }

        int safeInterval = Math.max(1, intervalTicks);
        RepeatingState state = new RepeatingState();
        int taskId = trackRepeatingTask(() -> state.cancelled = true);

        Runnable[] loop = new Runnable[1];
        loop[0] = () -> {
            if (state.cancelled || !canSchedule()) {
                REPEATING_CANCELLERS.remove(taskId);
                return;
            }

            // A throwing body must not kill the loop (Bukkit's own runTaskTimer survives
            // throws) or leak the canceller entry, so the re-arm runs even when a fatal
            // error leaves the boundary.
            try {
                TaskBoundary.run(REPEATING_TASK_FAILURE, task);
            } finally {
                if (state.cancelled || !canSchedule()) {
                    REPEATING_CANCELLERS.remove(taskId);
                } else {
                    rearm.submit(loop[0], safeInterval);
                }
            }
        };

        // Never inline: an immediate first run can execute before the caller has stored the
        // returned id, making the body's own cancel() target a nonexistent id.
        rearm.submit(loop[0], FIRST_REPEAT_DELAY_TICKS);
        return taskId;
    }

    private static int trackRepeatingTask(Runnable cancelAction) {
        synchronized (REPEATING_CANCELLERS) {
            int id = TASK_IDS.getAndIncrement();
            REPEATING_CANCELLERS.put(id, cancelAction);
            return id;
        }
    }

    private static Optional<SchedulingBackend> boundBackend() {
        IrisPlatform platform = IrisPlatforms.getOrNull();
        if (platform == null) {
            return Optional.empty();
        }

        PlatformScheduler scheduler = platform.scheduler();
        return Optional.of(scheduler instanceof SchedulingBackend backend ? backend : new PlatformSchedulerBackend(scheduler));
    }

    private static Optional<SchedulingBackend> acceptingBackend() {
        return boundBackend().filter(SchedulingBackend::acceptsTasks);
    }

    private static void runOnServerThreadAfterWaiting(Runnable task, int delayTicks) {
        if (sleep(ticksToMilliseconds(delayTicks))) {
            runOnServerThread(task);
        }
    }

    private static void runAfterWaiting(Runnable task, int delayTicks) {
        if (sleep(ticksToMilliseconds(delayTicks))) {
            task.run();
        }
    }

    private static long ticksToMilliseconds(int ticks) {
        return Math.max(0L, ticks) * MILLIS_PER_TICK;
    }

    private static void preserveThread(Thread thread) {
        try {
            IrisServices.get(PreservationRegistry.class).register(thread);
        } catch (Exception e) {
            IrisLogging.reportError(e);
        }
    }

    @FunctionalInterface
    private interface DelayedSubmission {
        void submit(Runnable task, int delayTicks);
    }

    private static final class RepeatingState {
        private volatile boolean cancelled;
    }
}
