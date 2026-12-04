package art.arcane.iris.generation.runtime;

import art.arcane.iris.configuration.IrisSettings;
import art.arcane.iris.generation.runtime.EngineRuntimeBuilder.RuntimeAssembly;
import art.arcane.iris.generation.terrain.IrisDimension;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.spi.CleanupFailures;
import art.arcane.iris.spi.IrisLogging;
import art.arcane.iris.world.history.GenerationHistory;
import art.arcane.iris.world.history.GenerationHistoryRuntimeRouter;
import art.arcane.iris.world.history.GenerationManifest;

import java.io.IOException;
import java.util.concurrent.TimeUnit;

/**
 * Reloads mutable engine runtimes and publishes immutable Studio generation activations.
 * Studio transitions drain sessions outside the lifecycle lock before freezing chunk ownership.
 * Failures before publication preserve the previous runtime; durable publication failures stop generation.
 */
final class EngineHotloader {
    private final EngineLifecycle lifecycle;
    private final EngineRuntimeRegistry runtimes;
    private final EngineNativeStructures nativeStructures;
    private final EngineRuntimeBuilder runtimeBuilder;
    private final EngineHost host;
    private final EngineDataStore engineData;
    private final GenerationHistoryAttachment generationHistory;
    private final Object studioTransitionLock = new Object();
    private volatile boolean studioCutoverActive;

    EngineHotloader(
            EngineLifecycle lifecycle,
            EngineRuntimeRegistry runtimes,
            EngineNativeStructures nativeStructures,
            EngineRuntimeBuilder runtimeBuilder,
            EngineHost host,
            EngineDataStore engineData,
            GenerationHistoryAttachment generationHistory
    ) {
        this.lifecycle = lifecycle;
        this.runtimes = runtimes;
        this.nativeStructures = nativeStructures;
        this.runtimeBuilder = runtimeBuilder;
        this.host = host;
        this.engineData = engineData;
        this.generationHistory = generationHistory;
    }

    /** Runtime changes stay open while a Studio cutover holds the lifecycle in its hotload state. */
    void requireRuntimeMutation(String operation) {
        if (!lifecycle.isClosed() && lifecycle.isHotloading() && studioCutoverActive && generationHistory.router() != null) {
            return;
        }
        lifecycle.requireRunning(operation);
    }

    void hotloadComplex() {
        nativeStructures.awaitBootstrap("complex hotload");
        synchronized (lifecycle.lock()) {
            lifecycle.requireRunning("rebuild the biome complex");
            requireMutableGenerationRuntime("rebuild the biome complex");
            nativeStructures.requireBootstrapComplete("complex hotload");
            lifecycle.beginHotload();
            EngineRuntime previous = runtimes.active();
            GenerationRuntime previousGeneration = previous.generation();
            RuntimeAssembly assembly = null;
            boolean published = false;
            try {
                lifecycle.sealForTransition("complex hotload", false);
                prepareRuntimeHotload();
                assembly = runtimeBuilder.complexAssembly(previousGeneration);
                EngineRuntime next = runtimeBuilder.buildComplexReplacement(assembly, previous);
                Throwable retirementFailure = CleanupFailures.run(null, previousGeneration.complex()::close);
                if (retirementFailure != null) {
                    lifecycle.fail();
                    throw new IllegalStateException("Failed to retire the previous Iris biome complex.", retirementFailure);
                }
                runtimes.replaceActive(next);
                published = true;
                next.generation().complex().openHydrologyPlanStore();
                lifecycle.resume();
            } catch (Throwable e) {
                if (published) {
                    lifecycle.halt();
                } else {
                    if (assembly != null && assembly.complex != previousGeneration.complex()) {
                        Throwable cleanupFailure = runtimeBuilder.discardAssembly(assembly, null);
                        if (cleanupFailure != null) {
                            e.addSuppressed(cleanupFailure);
                        }
                    }
                    if (!lifecycle.hasFailed()) {
                        runtimeBuilder.restoreRuntimeAfterFailedTransition(previous);
                    }
                }
                throw new IllegalStateException("Failed to rebuild the Iris biome complex.", e);
            }
        }
    }

    void hotloadSilently() {
        nativeStructures.awaitBootstrap("hotload");
        synchronized (lifecycle.lock()) {
            lifecycle.requireRunning("hotload");
            requireMutableGenerationRuntime("hotload");
            nativeStructures.requireBootstrapComplete("hotload");
            lifecycle.beginHotload();
            EngineRuntime previousRuntime = runtimes.active();
            GenerationRuntime previousGeneration = previousRuntime.generation();
            IrisData previousData = previousGeneration.data();
            IrisData replacementData = null;
            boolean published = false;
            try {
                lifecycle.sealForTransition("hotload", false);
                prepareRuntimeHotload();
                replacementData = IrisData.openRuntime(previousData.getDataFolder());
                EngineTarget replacementTarget = replacementTarget(previousGeneration, replacementData);
                EngineRuntime nextRuntime = runtimeBuilder.buildRuntime(replacementTarget);
                runtimeBuilder.publishRuntime(nextRuntime, previousRuntime);
                published = true;
                retirePreviousData(previousData);
                engineData.recordHotload();
                refreshWorkspace(replacementTarget);
                host.applyWorldBoundary();
                host.broadcastStudioHotload(false, "");
            } catch (Throwable e) {
                if (!published) {
                    rollBackUnpublishedHotload(e, previousRuntime, replacementData);
                }
                host.broadcastStudioHotload(true, e.getClass().getSimpleName() + ": " + e.getMessage());
                if (e instanceof Error error) {
                    throw error;
                }
                if (e instanceof RuntimeException runtimeException) {
                    throw runtimeException;
                }
                throw new IllegalStateException("Iris hotload failed.", e);
            }
        }
    }

    private EngineTarget replacementTarget(GenerationRuntime previous, IrisData replacementData) {
        IrisDimension replacement = replacementData.getDimensionLoader().load(previous.dimension().getLoadKey());
        if (replacement == null) {
            throw new IllegalStateException("Studio hotload could not reload Iris dimension '"
                    + previous.dimension().getLoadKey() + "'");
        }
        host.validateDimensionHotload(replacement);
        host.register(replacementData);
        host.invalidateStructureSearch();
        return new EngineTarget(previous.target().getWorld(), replacement, replacementData);
    }

    private void retirePreviousData(IrisData previousData) {
        host.unregister(previousData);
        Throwable previousDataFailure = CleanupFailures.run(null, previousData::close);
        if (previousDataFailure != null) {
            IrisLogging.error("Failed to completely release the previous Iris data runtime.");
            IrisLogging.reportError(previousDataFailure);
        }
    }

    private void refreshWorkspace(EngineTarget target) {
        if (!target.getWorld().hasPlatformWorld()) {
            return;
        }
        if (!lifecycle.scheduleTrackedTask(host::refreshWorkspace)) {
            throw new IllegalStateException("Iris background task admission closed before workspace refresh.");
        }
    }

    private void rollBackUnpublishedHotload(Throwable failure, EngineRuntime previousRuntime, IrisData replacementData) {
        if (replacementData != null && !runtimeBuilder.retainsData(replacementData)) {
            host.unregister(replacementData);
            Throwable replacementDataFailure = CleanupFailures.run(null, replacementData::close);
            if (replacementDataFailure != null) {
                failure.addSuppressed(replacementDataFailure);
            }
        }
        host.invalidateStructureSearch();
        if (lifecycle.hasFailed()) {
            return;
        }
        Throwable rollbackFailure = CleanupFailures.run(null, previousRuntime.generation().mantle()::hotload);
        if (rollbackFailure == null) {
            runtimeBuilder.restoreRuntimeAfterFailedTransition(previousRuntime);
            return;
        }
        runtimes.replaceActive(previousRuntime);
        lifecycle.fail();
        failure.addSuppressed(rollbackFailure);
    }

    void hotloadStudio(GenerationHistoryRuntimeRouter router) {
        synchronized (studioTransitionLock) {
            EngineRuntime previous = null;
            GenerationManifest previousManifest = router.history().manifest();
            GenerationHistoryRuntimeRouter.StudioCutover cutover = null;
            StudioGenerationUpdate update = null;
            boolean backgroundAdmissionClosed = false;
            try {
                long startedAt = System.nanoTime();
                lifecycle.requireRunning("hotload the Studio pack");
                GenerationHistory history = router.history();
                update = host.prepareStudioUpdate(history);
                if (update == null) {
                    return;
                }
                long preparedAt = System.nanoTime();
                nativeStructures.awaitBootstrap("Studio generation cutover");
                lifecycle.closeBackgroundAdmission();
                backgroundAdmissionClosed = true;
                lifecycle.drainBackgroundTasks("Studio generation cutover")
                        .requireComplete("Studio generation cutover");
                cutover = router.beginStudioCutover(EngineLifecycle.SESSION_DRAIN_TIMEOUT_MILLIS);
                synchronized (lifecycle.lock()) {
                    lifecycle.requireRunning("prepare the Studio pack cutover");
                    previous = runtimes.active();
                    studioCutoverActive = true;
                    lifecycle.beginHotload();
                }
                lifecycle.sealForTransition("Studio generation cutover", false);
                long drainedAt = System.nanoTime();
                host.checkpointBoundarySignatures();
                long checkpointedAt = System.nanoTime();
                stageStudioUpdate(history, update, previous);
                long stagedAt = System.nanoTime();
                cutover.promotePending();
                long promotedAt = System.nanoTime();
                refreshAfterStudioCutover();
                long completedAt = System.nanoTime();
                IrisLogging.debug("Studio update timing: world=%s total=%dms prepare=%dms drain=%dms checkpoint=%dms stage=%dms activation=%dms refresh=%dms",
                        runtimes.worldName(), elapsedMillis(startedAt, completedAt),
                        elapsedMillis(startedAt, preparedAt), elapsedMillis(preparedAt, drainedAt),
                        elapsedMillis(drainedAt, checkpointedAt), elapsedMillis(checkpointedAt, stagedAt),
                        elapsedMillis(stagedAt, promotedAt), elapsedMillis(promotedAt, completedAt));
                host.broadcastStudioHotload(false, "");
            } catch (Throwable failure) {
                if (previous != null) {
                    recoverFromFailedStudioCutover(failure, router, previousManifest, previous);
                } else if (backgroundAdmissionClosed && lifecycle.isRunning()) {
                    lifecycle.openBackgroundAdmission();
                }
                IrisLogging.reportError("Studio generation update failed for '" + runtimes.worldName() + "'.", failure);
                host.broadcastStudioHotload(true, failure.getClass().getSimpleName() + ": " + failure.getMessage());
                throw EngineShutdownSequence.propagate(failure);
            } finally {
                synchronized (lifecycle.lock()) {
                    studioCutoverActive = false;
                }
                closeStudioCutover(cutover, update);
            }
        }
    }

    private void stageStudioUpdate(GenerationHistory history, StudioGenerationUpdate update, EngineRuntime previous)
            throws IOException {
        synchronized (lifecycle.lock()) {
            if (!lifecycle.isHotloading() || runtimes.active() != previous) {
                throw new IllegalStateException("Studio engine changed while its generation cutover was draining.");
            }
            prepareRuntimeHotload();
            IrisSettings settings = host.currentSettings();
            int transitionWidth = settings.getStudio().isBlendChanges()
                    ? settings.getGenerator().getGenerationTransitionWidthBlocks() : 0;
            history.stageUpdate(update.source(), update.fingerprint(), update.dimensionContract(),
                    update.registryContract(), transitionWidth);
        }
    }

    private void refreshAfterStudioCutover() {
        synchronized (lifecycle.lock()) {
            if (!lifecycle.isHotloading()) {
                throw new IllegalStateException("Studio engine changed while its generation cutover was publishing.");
            }
            host.invalidateStructureSearch();
            runtimeBuilder.refreshStudioRuntimeServices();
            engineData.recordHotload();
            host.applyWorldBoundary();
        }
    }

    private void recoverFromFailedStudioCutover(
            Throwable failure,
            GenerationHistoryRuntimeRouter router,
            GenerationManifest previousManifest,
            EngineRuntime previous
    ) {
        synchronized (lifecycle.lock()) {
            if (!lifecycle.isServing()) {
                return;
            }
            if (activeActivationUnchanged(failure, router, previousManifest)) {
                runtimeBuilder.restoreRuntimeAfterFailedTransition(previous);
            } else {
                lifecycle.halt();
            }
        }
    }

    private static boolean activeActivationUnchanged(
            Throwable failure,
            GenerationHistoryRuntimeRouter router,
            GenerationManifest previousManifest
    ) {
        try {
            GenerationManifest currentManifest = router.history().manifest();
            return currentManifest.activeActivation().activationId()
                    == previousManifest.activeActivation().activationId();
        } catch (RuntimeException | Error historyFailure) {
            failure.addSuppressed(historyFailure);
            return false;
        }
    }

    private static void closeStudioCutover(
            GenerationHistoryRuntimeRouter.StudioCutover cutover,
            StudioGenerationUpdate update
    ) {
        if (cutover != null) {
            cutover.close();
        }
        if (update == null) {
            return;
        }
        try {
            update.close();
        } catch (Exception cleanupFailure) {
            IrisLogging.reportError("Failed to remove the staged Studio pack after its update.", cleanupFailure);
        }
    }

    private void prepareRuntimeHotload() {
        nativeStructures.forgetVolumes();
        host.prepareRuntimeHotload();
    }

    private static long elapsedMillis(long startedAt, long completedAt) {
        return TimeUnit.NANOSECONDS.toMillis(completedAt - startedAt);
    }

    private void requireMutableGenerationRuntime(String operation) {
        if (generationHistory.router() != null) {
            throw new IllegalStateException("Cannot " + operation
                    + " while immutable Iris generation history is attached; stage a world update and restart instead.");
        }
    }
}
