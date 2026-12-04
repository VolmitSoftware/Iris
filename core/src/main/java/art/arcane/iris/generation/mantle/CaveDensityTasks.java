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
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Runs density work across a fork-join pool from inside one of its workers. Every task after the first is offered
 * to the pool, then the calling thread runs whatever no worker has claimed, so the work completes even when the
 * pool is saturated or rejects it. Failures and interruptions are rethrown once all tasks are done.
 */
final class CaveDensityTasks {
    private CaveDensityTasks() {
    }

    static void run(List<Runnable> work, ForkJoinPool pool) {
        List<DensityTask> tasks = new ArrayList<>(work.size());
        for (Runnable runnable : work) {
            tasks.add(new DensityTask(runnable));
        }
        Outcome outcome = new Outcome();
        outcome.fail(offerToPool(tasks, pool));
        for (DensityTask task : tasks) {
            task.run();
        }
        outcome.interrupted = Thread.interrupted();
        for (DensityTask task : tasks) {
            awaitCompletion(task, outcome);
            outcome.fail(task.failure);
        }
        outcome.interrupted |= Thread.interrupted();
        outcome.rethrow();
    }

    private static Throwable offerToPool(List<DensityTask> tasks, ForkJoinPool pool) {
        for (int index = 1; index < tasks.size(); index++) {
            try {
                pool.execute(tasks.get(index));
            } catch (RuntimeException | Error rejected) {
                return rejected;
            }
        }
        return null;
    }

    private static void awaitCompletion(DensityTask task, Outcome outcome) {
        boolean managed = true;
        while (true) {
            try {
                if (managed) {
                    ForkJoinPool.managedBlock(task);
                } else {
                    task.complete.await();
                }
                return;
            } catch (InterruptedException interruption) {
                outcome.interrupted = true;
                managed = false;
            } catch (RejectedExecutionException unavailable) {
                managed = false;
            } catch (RuntimeException | Error blockingFailure) {
                outcome.fail(blockingFailure);
                managed = false;
            }
        }
    }

    private static final class Outcome {
        private Throwable failure;
        private boolean interrupted;

        private void fail(Throwable next) {
            if (next == null) {
                return;
            }
            if (failure == null) {
                failure = next;
            } else if (failure != next) {
                failure.addSuppressed(next);
            }
        }

        private void rethrow() {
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
    }

    private static final class DensityTask implements Runnable, ForkJoinPool.ManagedBlocker {
        private final Runnable work;
        private final AtomicBoolean claimed = new AtomicBoolean();
        private final CountDownLatch complete = new CountDownLatch(1);
        private Throwable failure;

        private DensityTask(Runnable work) {
            this.work = work;
        }

        @Override
        public boolean isReleasable() {
            return complete.getCount() == 0;
        }

        @Override
        public boolean block() throws InterruptedException {
            complete.await();
            return true;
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
