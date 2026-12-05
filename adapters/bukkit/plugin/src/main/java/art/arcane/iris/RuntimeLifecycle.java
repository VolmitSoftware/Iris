package art.arcane.iris;

import java.util.concurrent.atomic.AtomicReference;

/**
 * Where one enable/teardown cycle of the Bukkit runtime stands. Enable starts a new cycle; teardown then walks its
 * stages in order, and each stage is claimed by exactly one caller even when onDisable, the pre-unload hook, the
 * post-stop finisher and the JVM shutdown hook race for it.
 */
final class RuntimeLifecycle {
    enum EnableOutcome {
        ENABLING,
        ENABLED,
        FAILED,
        RESTARTING_AT_STARTUP_BOUNDARY
    }

    enum TeardownStage {
        RUNNING,
        GENERATORS_DRAINED,
        SERVICES_DISABLED,
        SHARED_RUNTIME_CLOSED,
        TERMINAL_CLEANUP_DONE
    }

    enum ServerStopDeferral {
        NONE,
        DEFERRED,
        FINISHER_STARTED
    }

    private volatile EnableOutcome enableOutcome = EnableOutcome.ENABLING;
    private final AtomicReference<TeardownStage> teardownStage = new AtomicReference<>(TeardownStage.RUNNING);
    private final AtomicReference<ServerStopDeferral> serverStopDeferral =
            new AtomicReference<>(ServerStopDeferral.NONE);
    private volatile boolean generatorDrainCompleted;
    private volatile boolean teardownFailed;

    void beginEnable() {
        enableOutcome = EnableOutcome.ENABLING;
    }

    /**
     * A new runtime cycle starts from scratch: nothing drained, nothing deferred and no failures recorded.
     */
    void beginRuntimeCycle() {
        teardownStage.set(TeardownStage.RUNNING);
        serverStopDeferral.set(ServerStopDeferral.NONE);
        generatorDrainCompleted = false;
        teardownFailed = false;
    }

    void markEnabled() {
        enableOutcome = EnableOutcome.ENABLED;
    }

    void markEnableFailed() {
        enableOutcome = EnableOutcome.FAILED;
    }

    void markRestartingAtStartupBoundary() {
        enableOutcome = EnableOutcome.RESTARTING_AT_STARTUP_BOUNDARY;
    }

    boolean enableFailed() {
        return enableOutcome == EnableOutcome.FAILED;
    }

    boolean restartingAtStartupBoundary() {
        return enableOutcome == EnableOutcome.RESTARTING_AT_STARTUP_BOUNDARY;
    }

    /**
     * @return true for the one caller that moves teardown to {@code stage}; false once it is there or past it
     */
    boolean claim(TeardownStage stage) {
        while (true) {
            TeardownStage current = teardownStage.get();
            if (current.compareTo(stage) >= 0) {
                return false;
            }
            if (teardownStage.compareAndSet(current, stage)) {
                return true;
            }
        }
    }

    boolean hasReached(TeardownStage stage) {
        return teardownStage.get().compareTo(stage) >= 0;
    }

    void deferToServerStop() {
        serverStopDeferral.compareAndSet(ServerStopDeferral.NONE, ServerStopDeferral.DEFERRED);
    }

    /**
     * @return true for the one caller that starts the post-stop finisher of a deferred teardown
     */
    boolean claimPostStopFinisher() {
        return serverStopDeferral.compareAndSet(ServerStopDeferral.DEFERRED, ServerStopDeferral.FINISHER_STARTED);
    }

    boolean serverStopDeferred() {
        return serverStopDeferral.get() != ServerStopDeferral.NONE;
    }

    void recordGeneratorDrain(boolean completed) {
        generatorDrainCompleted = completed;
    }

    /**
     * A teardown deferred to the server stop may only release services and pools once every generator closed.
     */
    boolean teardownBlockedByUnfinishedDrain() {
        return serverStopDeferred() && !generatorDrainCompleted;
    }

    void recordTeardownFailure() {
        teardownFailed = true;
    }

    boolean teardownFailed() {
        return teardownFailed;
    }
}
