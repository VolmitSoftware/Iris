package art.arcane.iris.generation.runtime;

import art.arcane.iris.generation.runtime.EngineBackgroundTasks.BackgroundTaskDrain;
import art.arcane.iris.spi.CleanupFailures;
import art.arcane.iris.spi.IrisLogging;
import art.arcane.iris.world.IrisWorld;
import art.arcane.iris.world.history.GenerationAdmission;
import art.arcane.iris.world.history.GenerationHistory;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

/**
 * Owns the ordered teardown of a single {@link IrisEngine}, both for a normal close and for a
 * construction that failed part way through. Every resource release is gated on the previous one
 * having succeeded so a partially released engine never reports itself as closed.
 */
final class EngineShutdownSequence {
    private static final long CLOSE_RETRY_DRAIN_TIMEOUT_MILLIS = 5000L;

    private final EngineLifecycle lifecycle;
    private final RuntimeTeardown teardown;
    private final GenerationHistoryAttachment generationHistory;
    private final EngineNativeStructures nativeStructures;
    private final EngineDataStore engineData;
    private final EngineHost host;
    private final IrisWorld world;
    private final List<GenerationAdmission.RuntimeLease> generationAdmissions = new ArrayList<>(1);
    private boolean engineDataReleased;
    private boolean preservationReleased;

    EngineShutdownSequence(
            EngineLifecycle lifecycle,
            RuntimeTeardown teardown,
            GenerationHistoryAttachment generationHistory,
            EngineNativeStructures nativeStructures,
            EngineDataStore engineData,
            EngineHost host,
            IrisWorld world
    ) {
        this.lifecycle = lifecycle;
        this.teardown = teardown;
        this.generationHistory = generationHistory;
        this.nativeStructures = nativeStructures;
        this.engineData = engineData;
        this.host = host;
        this.world = world;
    }

    void retainGenerationHistory(GenerationHistory history) {
        generationAdmissions.add(history.retainRuntime());
    }

    synchronized void close() {
        if (!lifecycle.beginShutdown()) {
            return;
        }
        Throwable routerFailure = CleanupFailures.run(null, this::drainNativeStructureBootstrap);
        if (routerFailure == null) {
            routerFailure = teardown.stopWorldManager();
        }
        if (routerFailure == null) {
            routerFailure = CleanupFailures.run(null, generationHistory::closeAttached);
        }
        if (routerFailure != null) {
            lifecycle.fail();
            reportIncompleteClose(routerFailure);
            return;
        }
        if (!lifecycle.beginShutdown()) {
            return;
        }
        lifecycle.suspendAdmission();
        host.unregisterTicking();
        // Best-effort like every other step: a pregen join timeout must not escape the
        // shutdown before anything is saved or released. On failure, save what
        // can be saved and leave the close incomplete-but-retryable (a live pregen writer
        // may still hold the mantle, so the releases are skipped).
        Throwable pregenFailure = CleanupFailures.run(null, host::shutdownPregenerator);
        if (pregenFailure != null) {
            lifecycle.fail();
            Throwable failure = CleanupFailures.run(pregenFailure, engineData::savePrefetchOnce);
            failure = CleanupFailures.run(failure, engineData::saveEngineData);
            failure = CleanupFailures.run(failure, teardown::saveActiveMantleNow);
            reportIncompleteClose(failure);
            return;
        }
        Throwable drainFailure = drainGenerationForClose();
        if (drainFailure != null) {
            // A live lease may be mid-write, so the mantle must not be closed at it — but
            // dirty plates can still be flushed (saveAll is synchronized) so terrain since
            // the last periodic save is not lost. The close stays incomplete and retryable.
            lifecycle.fail();
            reportIncompleteClose(CleanupFailures.run(drainFailure, teardown::saveActiveMantleNow));
            return;
        }
        Throwable failure = releaseResources();
        if (failure == null && allResourcesReleased()) {
            failure = releaseGenerationAdmissions(null);
            if (failure == null) {
                lifecycle.markClosed();
                failure = CleanupFailures.run(null, host::releaseStructureRegistries);
                IrisLogging.debug("Engine Fully Shutdown!");
            }
        }
        if (failure != null) {
            reportIncompleteClose(failure);
        }
    }

    /** A drain timeout must not abandon teardown: remaining admitted work gets one final bounded drain. */
    private Throwable drainGenerationForClose() {
        try {
            lifecycle.sealSessions("close", EngineLifecycle.SESSION_DRAIN_TIMEOUT_MILLIS, true);
            return null;
        } catch (GenerationSessionException drainFailure) {
            IrisLogging.warn("Iris generation did not drain for close on " + world.name()
                    + "; waiting briefly for remaining work.");
            try {
                lifecycle.sealSessions("close-retry", CLOSE_RETRY_DRAIN_TIMEOUT_MILLIS, true);
                return null;
            } catch (GenerationSessionException retryFailure) {
                return CleanupFailures.append(drainFailure, retryFailure);
            }
        }
    }

    private Throwable releaseResources() {
        BackgroundTaskDrain backgroundDrain = lifecycle.drainBackgroundTasks("close");
        Throwable failure = backgroundDrain.failure();
        if (!backgroundDrain.allowsResourceRelease()) {
            return failure == null
                    ? new IllegalStateException("Iris background tasks remain active during close.")
                    : failure;
        }
        Throwable ownershipFailure = CleanupFailures.run(null, host::closeStructureOwnership);
        failure = CleanupFailures.append(failure, ownershipFailure);
        if (ownershipFailure != null) {
            return failure;
        }
        Throwable prefetchFailure = CleanupFailures.run(null, engineData::savePrefetchOnce);
        Throwable engineDataFailure = CleanupFailures.run(null, engineData::saveEngineData);
        failure = CleanupFailures.append(failure, prefetchFailure);
        failure = CleanupFailures.append(failure, engineDataFailure);
        failure = teardown.releaseRuntime(failure);
        if (teardown.isRuntimeReleased()) {
            failure = teardown.releaseTarget(failure);
        }
        if (prefetchFailure == null && engineDataFailure == null
                && teardown.isRuntimeReleased() && teardown.isTargetReleased()) {
            failure = releaseEngineData(failure);
        }
        if (engineDataReleased) {
            failure = releasePreservation(failure);
        }
        return failure;
    }

    private boolean allResourcesReleased() {
        return teardown.isRuntimeReleased() && teardown.isTargetReleased() && engineDataReleased && preservationReleased;
    }

    private void drainNativeStructureBootstrap() {
        Throwable failure = nativeStructures.awaitBootstrapForClose();
        if (failure != null) {
            IrisLogging.reportError("Native structure bootstrap failed for " + world.name()
                    + "; its workers have stopped and engine cleanup will continue.", failure);
        }
    }

    private Throwable releaseGenerationAdmissions(Throwable failure) {
        Iterator<GenerationAdmission.RuntimeLease> admissions = generationAdmissions.iterator();
        while (admissions.hasNext()) {
            GenerationAdmission.RuntimeLease admission = admissions.next();
            Throwable admissionFailure = CleanupFailures.run(null, admission::close);
            failure = CleanupFailures.append(failure, admissionFailure);
            if (admissionFailure == null) {
                admissions.remove();
            }
        }
        return failure;
    }

    private void reportIncompleteClose(Throwable failure) {
        IrisLogging.error("Iris engine shutdown remains incomplete after cleanup failures for " + world.name() + ".");
        IrisLogging.reportError(failure);
        throw new IllegalStateException("Iris engine shutdown remains incomplete after cleanup failures.", failure);
    }

    void cleanupFailedConstruction(Throwable original) {
        lifecycle.abandonConstruction();
        host.unregisterTicking();
        Throwable cleanupFailure = null;
        boolean sessionsDrained = true;
        try {
            lifecycle.sealSessions("failed initialization", 0L, true);
        } catch (Throwable e) {
            sessionsDrained = false;
            cleanupFailure = CleanupFailures.append(cleanupFailure, e);
        }
        lifecycle.cancelBackgroundTasks("failed initialization");
        BackgroundTaskDrain backgroundDrain = lifecycle.drainBackgroundTasks("failed initialization");
        cleanupFailure = CleanupFailures.append(cleanupFailure, backgroundDrain.failure());
        if (!sessionsDrained || !backgroundDrain.allowsResourceRelease()) {
            if (!backgroundDrain.allowsResourceRelease()) {
                cleanupFailure = CleanupFailures.append(cleanupFailure,
                        new IllegalStateException("Iris background tasks remain active after failed initialization."));
            }
            if (cleanupFailure != original) {
                original.addSuppressed(cleanupFailure);
            }
            return;
        }
        cleanupFailure = releaseAfterFailedConstruction(cleanupFailure);
        if (cleanupFailure != null && cleanupFailure != original) {
            original.addSuppressed(cleanupFailure);
        }
    }

    private Throwable releaseAfterFailedConstruction(Throwable cleanupFailure) {
        Throwable ownershipFailure = CleanupFailures.run(null, host::closeStructureOwnership);
        cleanupFailure = CleanupFailures.append(cleanupFailure, ownershipFailure);
        if (ownershipFailure != null) {
            return cleanupFailure;
        }
        cleanupFailure = teardown.releaseRuntime(cleanupFailure);
        if (teardown.isRuntimeReleased()) {
            cleanupFailure = teardown.releaseTarget(cleanupFailure);
        }
        if (teardown.isTargetReleased()) {
            cleanupFailure = releaseEngineData(cleanupFailure);
        }
        if (engineDataReleased) {
            cleanupFailure = releasePreservation(cleanupFailure);
        }
        if (!allResourcesReleased()) {
            return cleanupFailure;
        }
        cleanupFailure = releaseGenerationAdmissions(cleanupFailure);
        if (generationAdmissions.isEmpty()) {
            lifecycle.markReleasedAfterFailedConstruction();
            cleanupFailure = CleanupFailures.append(cleanupFailure,
                    CleanupFailures.run(null, host::releaseStructureRegistries));
        }
        return cleanupFailure;
    }

    private Throwable releaseEngineData(Throwable failure) {
        if (engineDataReleased) {
            return failure;
        }
        Throwable dataFailure = CleanupFailures.run(null, teardown::releasePublishedData);
        if (dataFailure != null) {
            return CleanupFailures.append(failure, dataFailure);
        }
        engineDataReleased = true;
        return failure;
    }

    private Throwable releasePreservation(Throwable failure) {
        if (preservationReleased) {
            return failure;
        }
        Throwable preservationFailure = CleanupFailures.run(null, host::releasePreservation);
        if (preservationFailure != null) {
            return CleanupFailures.append(failure, preservationFailure);
        }
        preservationReleased = true;
        return failure;
    }

    static RuntimeException propagate(Throwable throwable) {
        if (throwable instanceof RuntimeException runtimeException) {
            return runtimeException;
        }
        if (throwable instanceof Error error) {
            throw error;
        }
        return new IllegalStateException(throwable);
    }
}
