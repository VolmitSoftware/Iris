package art.arcane.iris.world.history;

import art.arcane.iris.generation.runtime.GenerationClosedException;
import art.arcane.iris.generation.runtime.ThreadSlots;

import java.util.Optional;
import java.util.concurrent.locks.Condition;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Supplier;

/**
 * The router's lock and the bookkeeping every waiter on it shares: whether the router is closing, how many
 * operations and loads are still in flight, and how deeply the current thread is nested inside them. Close waits
 * for both counts to drain before anything is released.
 */
final class RouterActivity {
    private static final String CLOSED_MESSAGE = "Generation-history runtime router is closed.";

    private final ReentrantLock lock = new ReentrantLock();
    private final Condition changed = lock.newCondition();
    private final ThreadSlots<Integer> operationDepth = new ThreadSlots<>(() -> 0);
    private int activeOperations;
    private int activeLoads;
    private CloseState closeState = CloseState.OPEN;
    private Throwable closeFailure;

    private enum CloseState {
        OPEN,
        CLOSING,
        RELEASING,
        CLOSED
    }

    void lock() {
        lock.lock();
    }

    void unlock() {
        lock.unlock();
    }

    boolean isClosed() {
        lock.lock();
        try {
            return closeState != CloseState.OPEN;
        } finally {
            lock.unlock();
        }
    }

    void requireOpenLocked() {
        if (closeState != CloseState.OPEN) {
            throw new GenerationClosedException(CLOSED_MESSAGE);
        }
    }

    void awaitChangeLocked() throws InterruptedException {
        changed.await();
    }

    void signalChangeLocked() {
        changed.signalAll();
    }

    void loadStartedLocked() {
        activeLoads++;
    }

    void loadFinishedLocked() {
        activeLoads--;
    }

    boolean insideOperation() {
        return operationDepth.get() > 0;
    }

    void enterOperation() {
        lock.lock();
        try {
            requireOpenLocked();
            activeOperations++;
            operationDepth.set(operationDepth.get() + 1);
        } finally {
            lock.unlock();
        }
    }

    void enterRouteOperation() {
        lock.lock();
        try {
            requireOpenLocked();
            activeOperations++;
        } finally {
            lock.unlock();
        }
    }

    void leaveOperation() {
        lock.lock();
        try {
            int depth = operationDepth.get();
            if (depth <= 0 || activeOperations <= 0) {
                throw new IllegalStateException("No generation-history route is active.");
            }
            if (depth == 1) {
                operationDepth.remove();
            } else {
                operationDepth.set(depth - 1);
            }
            finishOperationLocked();
        } finally {
            lock.unlock();
        }
    }

    void leaveRouteOperation() {
        lock.lock();
        try {
            if (activeOperations <= 0) {
                throw new IllegalStateException("No generation-history route is active.");
            }
            finishOperationLocked();
        } finally {
            lock.unlock();
        }
    }

    void enterRuntimeScope() {
        operationDepth.set(operationDepth.get() + 1);
    }

    void leaveRuntimeScope() {
        int depth = operationDepth.get();
        if (depth <= 0) {
            throw new IllegalStateException("No generation-history runtime scope is active.");
        }
        if (depth == 1) {
            operationDepth.remove();
            return;
        }
        operationDepth.set(depth - 1);
    }

    /** Marks the router closed without anything to release, after it failed to attach. */
    void abandon(Runnable releaseLocked) {
        lock.lock();
        try {
            releaseLocked.run();
            closeState = CloseState.CLOSED;
        } finally {
            lock.unlock();
        }
    }

    /**
     * Closes admission and waits until no operation or load is in flight, then hands back what {@code detachLocked}
     * detached under the lock. Empty when another close already finished, whose failure is rethrown.
     */
    <T> Optional<T> beginClose(Supplier<T> detachLocked) {
        lock.lock();
        try {
            if (closeState == CloseState.OPEN) {
                closeState = CloseState.CLOSING;
            }
            while (true) {
                if (closeState == CloseState.CLOSED) {
                    rethrowCloseFailure(closeFailure);
                    return Optional.empty();
                }
                if (closeState == CloseState.RELEASING || activeOperations > 0 || activeLoads > 0) {
                    changed.awaitUninterruptibly();
                    continue;
                }
                closeState = CloseState.RELEASING;
                return Optional.of(detachLocked.get());
            }
        } finally {
            lock.unlock();
        }
    }

    void finishClose(Throwable failure) {
        lock.lock();
        try {
            closeFailure = failure;
            closeState = CloseState.CLOSED;
            changed.signalAll();
        } finally {
            lock.unlock();
        }
        rethrowCloseFailure(failure);
    }

    private void finishOperationLocked() {
        activeOperations--;
        if (activeOperations == 0) {
            changed.signalAll();
        }
    }

    private static void rethrowCloseFailure(Throwable failure) {
        if (failure == null) {
            return;
        }
        if (failure instanceof Error error) {
            throw error;
        }
        throw new IllegalStateException("Failed to close the generation-history runtime router.", failure);
    }
}
