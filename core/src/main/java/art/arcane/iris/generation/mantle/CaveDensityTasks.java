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

package art.arcane.iris.generation.mantle;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ForkJoinPool;
import java.util.concurrent.ForkJoinWorkerThread;
import java.util.concurrent.atomic.AtomicBoolean;

/** Shares the density of one chunk between the workers of the pool that carves it. */
final class CaveDensityTasks {
    private CaveDensityTasks() {
    }

    /** How many workers could take a part, or 0 on a thread outside a pool. */
    static int workers() {
        return Thread.currentThread() instanceof ForkJoinWorkerThread worker ? worker.getPool().getParallelism() : 0;
    }

    /** Runs all parts on the pool of the calling worker. */
    static void run(List<Runnable> work) {
        run(work, ((ForkJoinWorkerThread) Thread.currentThread()).getPool());
    }

    static void run(List<Runnable> work, ForkJoinPool pool) {
        ArrayList<Task> tasks = new ArrayList<>(work.size());
        for (Runnable runnable : work) {
            tasks.add(new Task(runnable));
        }
        Throwable failure = null;
        for (int index = 1; index < tasks.size(); index++) {
            try {
                pool.execute(tasks.get(index));
            } catch (RuntimeException | Error rejected) {
                failure = rejected;
                break;
            }
        }
        for (Task task : tasks) {
            task.run();
        }
        boolean interrupted = Thread.interrupted();
        for (Task task : tasks) {
            // Every task still unfinished here is already running on another worker, so a plain wait cannot starve
            // the pool and needs no compensating thread.
            boolean complete = false;
            while (!complete) {
                try {
                    task.complete.await();
                    complete = true;
                } catch (InterruptedException interruption) {
                    interrupted = true;
                }
            }
            if (task.failure != null) {
                if (failure == null) {
                    failure = task.failure;
                } else if (failure != task.failure) {
                    failure.addSuppressed(task.failure);
                }
            }
        }
        interrupted |= Thread.interrupted();
        if (interrupted) {
            Thread.currentThread().interrupt();
            InterruptedException interruption = new InterruptedException("Cave density classification interrupted.");
            if (failure == null) {
                failure = new IllegalStateException(interruption);
            } else {
                failure.addSuppressed(interruption);
            }
        }
        if (failure instanceof Error error) {
            throw error;
        }
        if (failure instanceof RuntimeException runtimeFailure) {
            throw runtimeFailure;
        }
    }

    private static final class Task implements Runnable {
        private final Runnable work;
        private final AtomicBoolean claimed = new AtomicBoolean();
        private final CountDownLatch complete = new CountDownLatch(1);
        private Throwable failure;

        private Task(Runnable work) {
            this.work = work;
        }

        @Override
        public void run() {
            if (!claimed.compareAndSet(false, true)) {
                return;
            }
            try {
                work.run();
            } catch (RuntimeException | Error failed) {
                failure = failed;
            } finally {
                complete.countDown();
            }
        }
    }
}
