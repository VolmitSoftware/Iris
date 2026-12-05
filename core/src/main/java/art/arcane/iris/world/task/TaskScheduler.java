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

import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Future;
import java.util.function.Supplier;

/**
 * Runs work on the server thread, off it, later or repeatedly, for code that is handed its scheduler by whoever
 * builds it. Delays and intervals are in server ticks.
 * <p>
 * A task submitted while no platform can run it is dropped, as the process-wide {@link Scheduling} does: plain
 * submissions return quietly, futures complete exceptionally and repeating submissions answer
 * {@link #NOT_SCHEDULED}.
 */
public interface TaskScheduler {
    int NOT_SCHEDULED = -1;

    void runOnServerThread(Runnable task);

    void runOnServerThreadLater(Runnable task, int delayTicks);

    /**
     * Never returns null; the future completes once the task has run, exceptionally if it throws or cannot be
     * scheduled.
     */
    CompletableFuture<Void> completeOnServerThread(Runnable task);

    /**
     * Never returns null; the future completes with the supplied value, exceptionally if the supplier throws or
     * cannot be scheduled.
     */
    <T> CompletableFuture<T> supplyOnServerThread(Supplier<T> task);

    void runAsync(Runnable task);

    void runAsyncLater(Runnable task, int delayTicks);

    <T> Future<T> submitAsync(Callable<T> task);

    /**
     * Never returns null; the future completes once the task has run, exceptionally if it throws or cannot be
     * scheduled.
     */
    CompletableFuture<Void> completeAsync(Runnable task);

    /**
     * @return the id to cancel the repetition with, or {@link #NOT_SCHEDULED}
     */
    int repeatOnServerThread(Runnable task, int intervalTicks);

    /**
     * @return the id to cancel the repetition with, or {@link #NOT_SCHEDULED}
     */
    int repeatAsync(Runnable task, int intervalTicks);

    void cancelRepeating(int taskId);

    boolean isPrimaryThread();

    /**
     * Blocks the calling worker thread for {@code millis}, for loops that back off before trying again. Never call it
     * on the server thread.
     *
     * @return false when the wait was interrupted
     */
    boolean pauseWorker(long millis);
}
