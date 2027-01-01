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

package art.arcane.iris.generation.runtime;

import art.arcane.iris.generation.concurrent.IrisClassLoader;
import art.arcane.iris.spi.IrisLogging;
import art.arcane.iris.world.task.J;
import art.arcane.iris.generation.context.IrisContext;

import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.LongSupplier;

import static art.arcane.iris.generation.runtime.EngineShutdownSequence.appendFailure;
import static art.arcane.iris.generation.runtime.EngineShutdownSequence.propagate;

/**
 * Admission gate and drain tracker for the asynchronous work an {@link IrisEngine} schedules.
 * Admission is closed before any lifecycle transition so a draining engine can never accrue new
 * background work, and every tracked task is awaited (or cancelled) before resources are released.
 */
final class EngineBackgroundTasks {
    private static final long BACKGROUND_TASK_TIMEOUT_MILLIS = 15000L;

    private final Object backgroundTaskLock = new Object();
    private final List<TrackedBackgroundTask> backgroundTasks = new ArrayList<>();
    private final LongSupplier clock;
    private boolean backgroundTaskAdmission;
    private int activeDrains;

    EngineBackgroundTasks() {
        this(System::nanoTime);
    }

    EngineBackgroundTasks(LongSupplier clock) {
        this.clock = Objects.requireNonNull(clock);
    }

    boolean scheduleTrackedTask(Runnable task) {
        return schedule(task, false) != null;
    }

    /**
     * Schedules {@code task} like {@link #scheduleTrackedTask(Runnable)} and returns its handle, or null when admission
     * is closed. A waiter that cannot rely on a free pool worker runs it through {@link ClaimableTask#runIfQueued()}.
     */
    ClaimableTask scheduleClaimableTask(Runnable task) {
        return schedule(task, false);
    }

    void scheduleAdmittedTask(Engine engine, Runnable task) {
        IrisContext context = IrisContext.get();
        GenerationSessionManager sessions = engine.getGenerationSessions();
        if (context == null || context.getEngine() != engine || context.getGenerationSessionId() == 0L
                || context.getGenerationSessionId() != engine.getGenerationSessionId()
                || sessions == null || sessions.activeLeases() == 0) {
            throw new IllegalStateException("Iris background continuation requires an active generation lease.");
        }
        schedule(task, true);
    }

    private TrackedBackgroundTask schedule(Runnable task, boolean admitted) {
        synchronized (backgroundTaskLock) {
            // A finished task is not outstanding work, however it finished. Retaining failed
            // entries made the NEXT transition's drain re-report a long-settled failure and
            // blocked close() from ever marking the engine closed.
            if (activeDrains == 0) {
                backgroundTasks.removeIf(tracked -> tracked.completion.isDone());
            }
            if (!backgroundTaskAdmission && !admitted) {
                return null;
            }
            TrackedBackgroundTask tracked = new TrackedBackgroundTask(task);
            Future<Void> future = J.a(() -> {
                Throwable failure = tracked.run();
                if (failure != null) {
                    // J.a(Callable) routes through a future nobody reads; the failure is reported in run().
                    throw propagate(failure);
                }
                return null;
            });
            if (future == null) {
                throw new IllegalStateException("Iris background task scheduler returned no task handle.");
            }
            tracked.future = future;
            backgroundTasks.add(tracked);
            return tracked;
        }
    }

    BackgroundTaskDrain drainBackgroundTasks(String reason) {
        long deadline = clock.getAsLong() + TimeUnit.MILLISECONDS.toNanos(BACKGROUND_TASK_TIMEOUT_MILLIS);
        Set<TrackedBackgroundTask> observed = Collections.newSetFromMap(new IdentityHashMap<>());
        Set<TrackedBackgroundTask> settledAtEntry = Collections.newSetFromMap(new IdentityHashMap<>());
        List<TrackedBackgroundTask> tasks;
        synchronized (backgroundTaskLock) {
            activeDrains++;
            tasks = List.copyOf(backgroundTasks);
            for (TrackedBackgroundTask task : tasks) {
                if (task.completion.isDone()) {
                    settledAtEntry.add(task);
                }
            }
        }
        Throwable failure = null;
        try {
            while (true) {
                failure = appendFailure(failure, drainTaskBatch(tasks, settledAtEntry, deadline, reason));
                observed.addAll(tasks);
                synchronized (backgroundTaskLock) {
                    tasks = new ArrayList<>();
                    for (TrackedBackgroundTask task : backgroundTasks) {
                        if (!observed.contains(task)) {
                            tasks.add(task);
                        }
                    }
                    if (tasks.isEmpty()) {
                        return new BackgroundTaskDrain(failure, allTasksComplete());
                    }
                }
                if (clock.getAsLong() >= deadline) {
                    for (TrackedBackgroundTask task : tasks) {
                        cancelBackgroundTask(task, reason);
                    }
                    failure = appendFailure(failure, new TimeoutException(
                            "Timed out waiting for Iris background tasks during " + reason + "."));
                    synchronized (backgroundTaskLock) {
                        return new BackgroundTaskDrain(failure, allTasksComplete());
                    }
                }
            }
        } finally {
            synchronized (backgroundTaskLock) {
                activeDrains--;
                if (activeDrains == 0) {
                    backgroundTasks.removeIf(tracked -> tracked.completion.isDone());
                }
            }
        }
    }

    private boolean allTasksComplete() {
        for (TrackedBackgroundTask task : backgroundTasks) {
            if (!task.completion.isDone()) {
                return false;
            }
        }
        return true;
    }

    private Throwable drainTaskBatch(List<TrackedBackgroundTask> tasks,
                                     Set<TrackedBackgroundTask> settledAtEntry,
                                     long deadline, String reason) {
        Throwable failure = null;
        for (TrackedBackgroundTask task : tasks) {
            long remaining = deadline - clock.getAsLong();
            if (remaining <= 0L) {
                cancelBackgroundTask(task, reason);
                failure = appendFailure(failure, new TimeoutException("Timed out waiting for Iris background tasks during " + reason + "."));
                continue;
            }
            boolean alreadyDone = settledAtEntry.contains(task);
            try {
                task.completion.get(remaining, TimeUnit.NANOSECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                cancelBackgroundTask(task, reason);
                failure = appendFailure(failure, e);
            } catch (ExecutionException | TimeoutException e) {
                cancelBackgroundTask(task, reason);
                // A task that had settled before this drain began was already reported when it
                // failed; only genuinely in-flight failures may poison this transition.
                if (!alreadyDone) {
                    failure = appendFailure(failure, e);
                } else {
                    IrisLogging.debug("Ignoring pre-settled background task failure during " + reason + ".");
                }
            }
        }
        return failure;
    }

    private void cancelBackgroundTask(TrackedBackgroundTask task, String reason) {
        boolean claimed = task.claim.compareAndSet(TrackedBackgroundTask.QUEUED, TrackedBackgroundTask.CANCELLED);
        Future<?> future = task.future;
        if (future != null) {
            future.cancel(true);
        }
        if (claimed) {
            task.completion.completeExceptionally(
                    new IllegalStateException("Iris background task was cancelled before starting during " + reason + "."));
        }
    }

    void openBackgroundTaskAdmission() {
        synchronized (backgroundTaskLock) {
            backgroundTaskAdmission = true;
        }
    }

    void closeBackgroundTaskAdmission() {
        synchronized (backgroundTaskLock) {
            backgroundTaskAdmission = false;
        }
    }

    void cancelBackgroundTasks(String reason) {
        List<TrackedBackgroundTask> tasks;
        synchronized (backgroundTaskLock) {
            tasks = List.copyOf(backgroundTasks);
        }
        for (TrackedBackgroundTask task : tasks) {
            cancelBackgroundTask(task, reason);
        }
    }

    interface ClaimableTask {
        /**
         * Runs the task on the calling thread unless it already started or was cancelled.
         */
        void runIfQueued();

        CompletableFuture<Void> completion();
    }

    private static final class TrackedBackgroundTask implements ClaimableTask {
        private static final int QUEUED = 0;
        private static final int RUNNING = 1;
        private static final int CANCELLED = 2;

        private final Runnable body;
        private final AtomicInteger claim = new AtomicInteger(QUEUED);
        private final CompletableFuture<Void> completion = new CompletableFuture<>();
        private volatile Future<?> future;

        private TrackedBackgroundTask(Runnable body) {
            this.body = body;
        }

        @Override
        public void runIfQueued() {
            run();
        }

        /**
         * Runs the body unless a cancellation or another runner claimed it first, and returns its failure, if any.
         */
        private Throwable run() {
            // The pool behind J.a cannot stop a callable it already dequeued, so the claim is decided here.
            if (!claim.compareAndSet(QUEUED, RUNNING)) {
                return null;
            }
            try {
                IrisClassLoader.run(body);
                completion.complete(null);
                return null;
            } catch (Throwable exception) {
                completion.completeExceptionally(exception);
                IrisLogging.reportError(exception);
                IrisLogging.error("Iris background task failed.");
                return exception;
            }
        }

        @Override
        public CompletableFuture<Void> completion() {
            return completion;
        }
    }

    record BackgroundTaskDrain(Throwable failure, boolean complete) {
        boolean allowsResourceRelease() {
            return complete;
        }

        void requireComplete(String reason) {
            if (failure != null) {
                throw new IllegalStateException("Iris background tasks failed to drain during " + reason + ".", failure);
            }
            if (!complete) {
                throw new IllegalStateException("Iris background tasks remain active during " + reason + ".");
            }
        }
    }
}
