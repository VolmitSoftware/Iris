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

package art.arcane.iris.platform.generation;

import art.arcane.iris.spi.IrisLogging;
import org.jetbrains.annotations.Nullable;

import java.util.Locale;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

/** Fair permits that let generation stages run together and an exclusive holder wait for all of them. */
final class GenerationStageGate {
    private final int permitCount;
    private final @Nullable Semaphore permits;
    private final BooleanSupplier closing;

    GenerationStageGate(int permitCount, BooleanSupplier closing) {
        if (permitCount <= 0) {
            throw new IllegalArgumentException("Generation stage permit count must be positive.");
        }
        this.permitCount = permitCount;
        this.permits = new Semaphore(permitCount, true);
        this.closing = Objects.requireNonNull(closing, "Generation stage close state");
    }

    GenerationStagePermit acquireStage(String operation) {
        String activeOperation = Objects.requireNonNull(operation, "Generation stage operation");
        if (closing.getAsBoolean()) {
            throw rejected(activeOperation);
        }
        try {
            permits.acquire();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Iris generation stage " + activeOperation
                    + " was interrupted while waiting for engine access.", e);
        }
        if (closing.getAsBoolean()) {
            permits.release();
            throw rejected(activeOperation);
        }
        return new GenerationStagePermit(permits);
    }

    void acquireExclusive() throws InterruptedException {
        permits.acquire(permitCount);
    }

    boolean tryAcquireExclusive(long timeout, TimeUnit unit) throws InterruptedException {
        if (timeout <= 0L) {
            throw new IllegalArgumentException("Exclusive generation control timeout must be positive.");
        }
        TimeUnit activeUnit = Objects.requireNonNull(unit, "Exclusive generation control timeout unit");
        return permits.tryAcquire(permitCount, timeout, activeUnit);
    }

    void releaseExclusive() {
        permits.release(permitCount);
    }

    void runExclusively(Runnable operation) {
        boolean acquired = false;
        try {
            acquireExclusive();
            acquired = true;
            operation.run();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            IrisLogging.reportError(e);
        } catch (Exception | Error e) {
            IrisLogging.reportError(e);
        } finally {
            if (acquired) {
                releaseExclusive();
            }
        }
    }

    void completeExclusively(Runnable operation, CompletableFuture<Void> future) {
        Runnable activeOperation = Objects.requireNonNull(operation, "Exclusive control operation");
        CompletableFuture<Void> outward = Objects.requireNonNull(future, "Exclusive control future");
        if (outward.isCancelled()) {
            return;
        }
        Throwable failure = runWhileExclusive(() -> {
            acquireExclusive();
            return true;
        }, activeOperation, outward, () -> null);
        if (failure == null) {
            outward.complete(null);
        } else if (!outward.completeExceptionally(failure)) {
            IrisLogging.reportError(failure);
        }
    }

    void completeExclusively(Runnable operation, CompletableFuture<Void> future, long acquisitionTimeout, TimeUnit unit) {
        Runnable activeOperation = Objects.requireNonNull(operation, "Exclusive control operation");
        CompletableFuture<Void> outward = Objects.requireNonNull(future, "Exclusive control future");
        TimeUnit activeUnit = Objects.requireNonNull(unit, "Exclusive control timeout unit");
        if (outward.isCancelled()) {
            return;
        }
        Throwable failure = runWhileExclusive(
                () -> tryAcquireExclusive(acquisitionTimeout, activeUnit),
                activeOperation,
                outward,
                () -> new TimeoutException("Timed out waiting for exclusive Iris generation control after "
                        + acquisitionTimeout + " " + activeUnit.name().toLowerCase(Locale.ROOT) + "."));
        if (outward.isCancelled()) {
            return;
        }
        if (failure == null) {
            outward.complete(null);
        } else {
            outward.completeExceptionally(failure);
        }
    }

    private @Nullable Throwable runWhileExclusive(
            ExclusiveAcquire acquire,
            Runnable operation,
            CompletableFuture<Void> outward,
            Supplier<Throwable> acquisitionTimeout
    ) {
        ExclusiveControlAcquisition acquisition = new ExclusiveControlAcquisition(Thread.currentThread());
        outward.whenComplete((ignored, completionFailure) -> {
            if (outward.isCancelled()) {
                acquisition.cancel();
            }
        });
        boolean acquired = false;
        Throwable failure = null;
        try {
            try {
                acquired = acquire.acquire();
            } finally {
                acquisition.stopWaiting();
            }
            if (outward.isCancelled()) {
                return null;
            }
            if (acquired) {
                operation.run();
            } else {
                failure = acquisitionTimeout.get();
            }
        } catch (InterruptedException e) {
            if (!acquisition.interruptedByCancellation()) {
                Thread.currentThread().interrupt();
            }
            if (!outward.isCancelled()) {
                failure = e;
            }
        } catch (Exception | Error e) {
            failure = e;
        } finally {
            if (acquired) {
                releaseExclusive();
            }
        }
        return failure;
    }

    int queueLength() {
        return permits.getQueueLength();
    }

    int availablePermits() {
        return permits.availablePermits();
    }

    private IllegalStateException rejected(String operation) {
        return new IllegalStateException("Iris generation stage " + operation
                + " was rejected while the generator is closing.");
    }

    @FunctionalInterface
    private interface ExclusiveAcquire {
        boolean acquire() throws InterruptedException;
    }

    private static final class ExclusiveControlAcquisition {
        private final Thread waiter;
        private boolean waiting = true;
        private boolean cancellationInterrupt;

        private ExclusiveControlAcquisition(Thread waiter) {
            this.waiter = waiter;
        }

        private synchronized void cancel() {
            if (waiting && !waiter.isInterrupted()) {
                cancellationInterrupt = true;
                waiter.interrupt();
            }
        }

        private synchronized void stopWaiting() {
            waiting = false;
            if (cancellationInterrupt) {
                Thread.interrupted();
            }
        }

        private synchronized boolean interruptedByCancellation() {
            return cancellationInterrupt;
        }
    }
}
