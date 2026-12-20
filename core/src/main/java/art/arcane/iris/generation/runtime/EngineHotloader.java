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

import art.arcane.iris.world.history.StudioBiomeRestarts;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.pack.PackValidator;
import art.arcane.iris.world.history.GenerationPackFingerprint;
import art.arcane.iris.localization.IrisLanguage;
import art.arcane.iris.localization.RuntimeUiMessages;
import art.arcane.volmlib.util.localization.MessageArgument;
import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import art.arcane.iris.configuration.IrisSettings;
import art.arcane.iris.platform.protocol.IrisProtocolServer;
import art.arcane.iris.generation.runtime.GenerationRuntime.BiomeMaxes;
import art.arcane.iris.generation.runtime.EngineRuntimeBuilder.RuntimeAssembly;
import art.arcane.iris.generation.runtime.IrisEngine.LifecycleState;
import art.arcane.iris.structure.placement.IrisStructureLocator;
import art.arcane.iris.structure.placement.StructureReachability;
import art.arcane.iris.generation.terrain.IrisDimension;
import art.arcane.iris.world.history.GenerationHistory;
import art.arcane.iris.world.history.IrisBoundarySignatureSampler;
import art.arcane.iris.world.history.GenerationHistoryRuntimeRouter;
import art.arcane.iris.world.history.GenerationManifest;
import art.arcane.iris.spi.IrisLogging;
import art.arcane.iris.spi.IrisServices;
import art.arcane.iris.generation.context.IrisContext;

import java.util.concurrent.TimeUnit;

import static art.arcane.iris.generation.runtime.EngineShutdownSequence.runCleanup;

/**
 * Reloads mutable engine runtimes and publishes immutable Studio generation activations.
 * Studio transitions drain sessions outside the lifecycle lock before freezing chunk ownership.
 * Failures before publication preserve the previous runtime; durable publication failures stop generation.
 */
final class EngineHotloader {
    private final IrisEngine engine;

    EngineHotloader(IrisEngine engine) {
        this.engine = engine;
    }

    void hotload() {
        hotloadSilently();
        engine.getPlatformHooks().fireHotloadEvent(engine);
    }

    void hotloadComplex() {
        if (engine.isStudio() && engine.getGenerationHistoryRuntimeRouter().isPresent()) {
            hotloadSilently();
            return;
        }
        engine.awaitNativeStructureBootstrap("complex hotload");
        synchronized (engine.lifecycleLock) {
            engine.requireRunning("rebuild the biome complex");
            requireMutableGenerationRuntime("rebuild the biome complex");
            engine.requireNativeStructureBootstrapComplete("complex hotload");
            engine.lifecycleState = LifecycleState.HOTLOADING;
            EngineRuntime previous = engine.runtime;
            GenerationRuntime previousGeneration = previous.generation();
            RuntimeAssembly assembly = null;
            boolean published = false;
            try {
                engine.sealForTransition("complex hotload", false);
                engine.prepareRuntimeHotload();
                assembly = new RuntimeAssembly(
                        engine,
                        RuntimeAssembly.nextRuntimeId(),
                        previousGeneration.target(),
                        previousGeneration.mantleStorageDirectory(),
                        previousGeneration.runtimeKernel(),
                        previousGeneration.transitionPlan());
                PreparedHydrologyCacheIdentity cacheIdentity = PreparedHydrologyCacheIdentity.capture(
                        assembly.target, assembly.runtimeKernel, assembly.transitionPlan, engine.isStudio());
                engine.threadState.setAssembly(assembly);
                EngineRuntime next;
                try (IrisContext.Scope ignored = IrisContext.open(engine, engine.getGenerationSessions().currentSessionId(), null)) {
                    assembly.complex = assembly.runtimeKernel.createComplex(engine, assembly.transitionPlan);
                    assembly.dimensionStackContext = assembly.runtimeKernel.createDimensionStackContext(engine);
                    assembly.upperContext = assembly.runtimeKernel.createUpperContext(engine);
                    BiomeMaxes biomeMaxes = engine.runtimeBuilder.computeBiomeMaxes();
                    EngineRuntimeBuilder.enablePreparedCache(assembly, cacheIdentity, engine.isStudio());
                    GenerationRuntime nextGeneration = previousGeneration.withComplex(
                            assembly.cacheId,
                            assembly.complex,
                            assembly.packRuntime,
                            assembly.upperContext,
                            assembly.dimensionStackContext,
                            biomeMaxes);
                    next = previous.withGeneration(nextGeneration);
                } finally {
                    engine.threadState.setAssembly(null);
                }
                Throwable retirementFailure = runCleanup(null, previousGeneration.complex()::close);
                if (retirementFailure != null) {
                    engine.lifecycleState = LifecycleState.FAILED;
                    throw new IllegalStateException("Failed to retire the previous Iris biome complex.", retirementFailure);
                }
                engine.runtime = next;
                published = true;
                next.generation().complex().openHydrologyPlanStore();
                engine.getGenerationSessions().activateNextSession();
                engine.lifecycleState = LifecycleState.RUNNING;
                engine.getClosing().set(false);
                engine.backgroundTasks.openBackgroundTaskAdmission();
            } catch (Throwable e) {
                if (published) {
                    engine.lifecycleState = LifecycleState.FAILED;
                    engine.getClosing().set(true);
                    engine.backgroundTasks.closeBackgroundTaskAdmission();
                } else {
                    if (assembly != null && assembly.complex != previousGeneration.complex()) {
                        Throwable cleanupFailure = engine.shutdownSequence.closeAssembly(assembly, null);
                        if (cleanupFailure != null) {
                            e.addSuppressed(cleanupFailure);
                        }
                    }
                    if (engine.lifecycleState != LifecycleState.FAILED) {
                        engine.runtimeBuilder.restoreRuntimeAfterFailedTransition(previous);
                    }
                }
                throw new IllegalStateException("Failed to rebuild the Iris biome complex.", e);
            }
        }
    }

    void hotloadSilently() {
        GenerationHistoryRuntimeRouter router = engine.getGenerationHistoryRuntimeRouter().orElse(null);
        if (engine.isStudio() && router != null) {
            hotloadStudio(router);
            return;
        }
        if (engine.isStudio()) {
            try (var preparation = engine.getGenerationSessions().reserveStudioPreparation()) {
                hotloadTransient();
            } catch (IOException failure) {
                throw new IllegalStateException(failure.getMessage(), failure);
            }
        } else {
            hotloadMutable(null);
        }
    }

    private void hotloadTransient() throws IOException {
        Path source = engine.getPackSource().toRealPath();
        String fingerprint = GenerationPackFingerprint.compute(source, GenerationPackFingerprint.CURRENT_VERSION);
        if (fingerprint.equals(engine.getData().generationPackFingerprint())) return;
        IrisData candidate = IrisData.openStudioCopy(source, fingerprint);
        try {
            // A trial runtime owns its loader. Give it a separate view of the same immutable files.
            IrisData trial = IrisData.openRuntime(candidate.getDataFolder());
            StudioGenerationUpdate update;
            try {
                trial.useVerifiedGenerationPackFingerprint(fingerprint);
                update = StudioGenerationUpdate.check(engine, trial, null, candidate.getDataFolder().toPath().getParent());
            } finally {
                if (!trial.isClosed()) trial.close();
            }
            candidate.bindGenerationRegistryContract(update.registryContract());
            try (var ignored = engine.getGenerationSessions().transitionGate()
                    .beginTransition(IrisEngine.SESSION_DRAIN_TIMEOUT_MILLIS)) {
                hotloadMutable(candidate);
            }
            reportStudioUpdate(update);
        } finally {
            if (engine.getData() != candidate && !candidate.isClosed() && !engine.shutdownSequence.retainsData(candidate)) {
                candidate.close();
            }
        }
    }

    private void hotloadMutable(IrisData prepared) {
        engine.awaitNativeStructureBootstrap("hotload");
        synchronized (engine.lifecycleLock) {
            engine.requireRunning("hotload");
            requireMutableGenerationRuntime("hotload");
            engine.requireNativeStructureBootstrapComplete("hotload");
            engine.lifecycleState = LifecycleState.HOTLOADING;
            EngineRuntime previousRuntime = engine.runtime;
            IrisDimension previousDimension = engine.getDimension();
            IrisData previousData = engine.getData();
            IrisData replacementData = null;
            boolean published = false;
            try {
                engine.sealForTransition("hotload", false);
                engine.prepareRuntimeHotload();
                replacementData = prepared == null ? IrisData.openRuntime(previousData.getDataFolder()) : prepared;
                IrisDimension replacement = replacementData.getDimensionLoader().load(previousDimension.getLoadKey());
                if (replacement == null) {
                    throw new IllegalStateException("Studio hotload could not reload Iris dimension '" + previousDimension.getLoadKey() + "'");
                }
                engine.getPlatformHooks().validateDimensionHotload(engine, replacement);
                replacementData.registerEngine(engine);
                IrisStructureLocator.invalidate(engine);
                StructureReachability.invalidate(engine);
                EngineTarget replacementTarget = new EngineTarget(engine.getWorld(), replacement, replacementData);
                EngineRuntime nextRuntime = engine.runtimeBuilder.buildRuntime(replacementTarget);
                engine.runtimeBuilder.publishRuntime(nextRuntime, previousRuntime);
                published = true;
                previousData.unregisterEngine(engine);
                Throwable previousDataFailure = runCleanup(null, previousData::close);
                if (previousDataFailure != null) {
                    IrisLogging.error("Failed to completely release the previous Iris data runtime.");
                    IrisLogging.reportError(previousDataFailure);
                }
                engine.getPrefetchSaveStarted().set(false);
                engine.getEngineData().getStatistics().hotloaded();
                if (engine.getWorld().hasPlatformWorld()) {
                    if (!engine.backgroundTasks.scheduleTrackedTask(() -> {
                        engine.getPlatformHooks().refreshWorkspace(engine);
                        engine.getPlatformHooks().reloadDatapacks(engine);
                    })) {
                        throw new IllegalStateException("Iris background task admission closed before workspace refresh.");
                    }
                }
                engine.getPlatformHooks().applyWorldBoundary(engine);
                if (prepared == null) broadcastStudioHotload(false, "");
            } catch (Throwable e) {
                if (!published) {
                    if (replacementData != null && !engine.shutdownSequence.retainsData(replacementData)) {
                        replacementData.unregisterEngine(engine);
                        Throwable replacementDataFailure = runCleanup(null, replacementData::close);
                        if (replacementDataFailure != null) {
                            e.addSuppressed(replacementDataFailure);
                        }
                    }
                    IrisStructureLocator.invalidate(engine);
                    StructureReachability.invalidate(engine);
                    if (engine.lifecycleState != LifecycleState.FAILED) {
                        Throwable rollbackFailure = runCleanup(null, engine.getMantle()::hotload);
                        if (rollbackFailure == null) {
                            engine.runtimeBuilder.restoreRuntimeAfterFailedTransition(previousRuntime);
                        } else {
                            engine.runtime = previousRuntime;
                            engine.lifecycleState = LifecycleState.FAILED;
                            e.addSuppressed(rollbackFailure);
                        }
                    }
                }
                broadcastStudioHotload(true, e.getClass().getSimpleName() + ": " + e.getMessage());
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

    private void hotloadStudio(GenerationHistoryRuntimeRouter router) {
        try (var preparation = engine.getGenerationSessions().reserveStudioPreparation()) {
            EngineRuntime previous = null;
            GenerationManifest previousManifest = router.history().manifest();
            GenerationHistoryRuntimeRouter.StudioCutover cutover = null;
            StudioGenerationUpdate update = null;
            boolean backgroundAdmissionClosed = false;
            try {
                long startedAt = System.nanoTime();
                engine.requireRunning("hotload the Studio pack");
                GenerationHistory history = router.history();
                update = StudioGenerationUpdate.prepare(engine, history);
                if (update == null) {
                    return;
                }
                long preparedAt = System.nanoTime();
                engine.awaitNativeStructureBootstrap("Studio generation cutover");
                engine.backgroundTasks.closeBackgroundTaskAdmission();
                backgroundAdmissionClosed = true;
                engine.backgroundTasks.drainBackgroundTasks("Studio generation cutover")
                        .requireComplete("Studio generation cutover");
                cutover = router.beginStudioCutover(IrisEngine.SESSION_DRAIN_TIMEOUT_MILLIS);
                synchronized (engine.lifecycleLock) {
                    engine.requireRunning("prepare the Studio pack cutover");
                    previous = engine.runtime;
                    engine.studioGenerationTransition = true;
                    engine.lifecycleState = LifecycleState.HOTLOADING;
                }
                engine.sealForTransition("Studio generation cutover", false);
                long drainedAt = System.nanoTime();
                IrisBoundarySignatureSampler.checkpoint(engine);
                router.finishRegeneration();
                long checkpointedAt = System.nanoTime();
                synchronized (engine.lifecycleLock) {
                    if (engine.lifecycleState != LifecycleState.HOTLOADING || engine.runtime != previous) {
                        throw new IllegalStateException("Studio engine changed while its generation cutover was draining.");
                    }
                    engine.prepareRuntimeHotload();
                    IrisSettings settings = IrisSettings.get();
                    int transitionWidth = settings.getStudio().isBlendChanges()
                            ? settings.getGenerator().getGenerationTransitionWidthBlocks() : 0;
                    history.stageStudioSnapshot(update.source(), update.fingerprint(), update.dimensionContract(),
                            update.registryContract(), transitionWidth);
                }
                long stagedAt = System.nanoTime();
                cutover.promotePending();
                long promotedAt = System.nanoTime();
                synchronized (engine.lifecycleLock) {
                    if (engine.lifecycleState != LifecycleState.HOTLOADING) {
                        throw new IllegalStateException("Studio engine changed while its generation cutover was publishing.");
                    }
                    IrisStructureLocator.invalidate(engine);
                    StructureReachability.invalidate(engine);
                    engine.runtimeBuilder.refreshStudioRuntimeServices();
                    engine.getPrefetchSaveStarted().set(false);
                    engine.getEngineData().getStatistics().hotloaded();
                    engine.getPlatformHooks().applyWorldBoundary(engine);
                }
                long completedAt = System.nanoTime();
                IrisLogging.debug("Studio update timing: world=%s total=%dms prepare=%dms drain=%dms checkpoint=%dms stage=%dms activation=%dms refresh=%dms",
                        engine.getWorld().name(), elapsedMillis(startedAt, completedAt),
                        elapsedMillis(startedAt, preparedAt), elapsedMillis(preparedAt, drainedAt),
                        elapsedMillis(drainedAt, checkpointedAt), elapsedMillis(checkpointedAt, stagedAt),
                        elapsedMillis(stagedAt, promotedAt), elapsedMillis(promotedAt, completedAt));
                reportStudioUpdate(update);
            } catch (Throwable failure) {
                if (previous != null) {
                    synchronized (engine.lifecycleLock) {
                        if (engine.lifecycleState == LifecycleState.HOTLOADING
                                || engine.lifecycleState == LifecycleState.RUNNING) {
                            boolean activeGenerationUnchanged = false;
                            try {
                                GenerationManifest currentManifest = router.history().manifest();
                                activeGenerationUnchanged = currentManifest.activeActivation().activationId()
                                        == previousManifest.activeActivation().activationId();
                            } catch (Throwable historyFailure) {
                                failure.addSuppressed(historyFailure);
                            }
                            if (activeGenerationUnchanged) {
                                engine.runtimeBuilder.restoreRuntimeAfterFailedTransition(previous);
                            } else {
                                engine.lifecycleState = LifecycleState.FAILED;
                                engine.getClosing().set(true);
                                engine.backgroundTasks.closeBackgroundTaskAdmission();
                            }
                        }
                    }
                } else if (backgroundAdmissionClosed && engine.lifecycleState == LifecycleState.RUNNING
                        && !engine.getClosing().get()) {
                    engine.backgroundTasks.openBackgroundTaskAdmission();
                }
                IrisLogging.reportError("Studio generation update failed for '" + engine.getWorld().name() + "'.", failure);
                broadcastStudioHotload(true, failure.getClass().getSimpleName() + ": " + failure.getMessage());
                throw EngineShutdownSequence.propagate(failure);
            } finally {
                synchronized (engine.lifecycleLock) {
                    engine.studioGenerationTransition = false;
                }
                if (cutover != null) {
                    cutover.close();
                }
                if (update != null) {
                    try {
                        update.close();
                    } catch (Throwable cleanupFailure) {
                        IrisLogging.reportError("Failed to remove the staged Studio pack after its update.", cleanupFailure);
                    }
                }
            }
        }
    }

    private void reportStudioUpdate(StudioGenerationUpdate update) {
        // Reporting is best effort. A notification failure must never roll back an accepted pack.
        try {
            var requirement = StudioRestartRequirement.pending(update.capture().pendingBiomes());
            engine.studioRestartRequirement = requirement;
            StudioBiomeRestarts.record(engine.getPackSource(), update.capture());
            String note = "";
            if (requirement.isPending()) {
                note = IrisLanguage.plain(RuntimeUiMessages.STUDIO_RESTART_NEEDED,
                        MessageArgument.untrusted("value", requirement.biomeSummary()));
                IrisLogging.warn("Studio " + engine.getPackSource() + " restart needed: " + String.join(", ", requirement.biomes()));
                engine.getPlatformHooks().announceStudioRestartRequirement(engine, requirement);
            }
            broadcastStudioHotload(false, note);
            Path snapshot = engine.getData().getDataFolder().toPath();
            long session = engine.getGenerationSessionId();
            reportAdvice(session, update.warnings());
            engine.backgroundTasks.scheduleTrackedTask(() ->
                    reportAdvice(session, PackValidator.studioAdvice(snapshot.toFile())));
        } catch (RuntimeException failure) {
            IrisLogging.reportError("Failed to report Studio pack diagnostics.", failure);
        }
    }

    private void reportAdvice(long session, List<String> warnings) {
        if (!engine.isClosing() && !engine.isClosed() && session == engine.getGenerationSessionId()
                && !warnings.isEmpty()) {
            IrisLogging.warn("Studio " + engine.getPackSource() + " (" + warnings.size() + "): "
                    + String.join("; ", warnings.subList(0, Math.min(warnings.size(), 5))));
        }
    }

    private static long elapsedMillis(long startedAt, long completedAt) {
        return TimeUnit.NANOSECONDS.toMillis(completedAt - startedAt);
    }

    private void requireMutableGenerationRuntime(String operation) {
        if (engine.getGenerationHistoryRuntimeRouter().isPresent()) {
            throw new IllegalStateException("Cannot " + operation
                    + " while immutable Iris generation history is attached; stage a world update and restart instead.");
        }
    }

    /**
     * Never throws. It is called from the hotload failure handler, where a frame-cap
     * {@code IllegalStateException} out of the codec (a long pack key or exception message overruns
     * MAX_FRAME_BYTES) would otherwise propagate in place of the real hotload error and lose it.
     */
    private void broadcastStudioHotload(boolean failed, String message) {
        try {
            IrisProtocolServer protocolServer = IrisServices.getOrNull(IrisProtocolServer.class);
            if (protocolServer == null) {
                return;
            }
            String packKey = engine.getPackSource().getFileName().toString();
            protocolServer.broadcastStudioHotload(packKey, 0, failed, message);
        } catch (Throwable broadcastFailure) {
            IrisLogging.error("Iris studio hotload broadcast failed: " + broadcastFailure.getClass().getSimpleName()
                    + ": " + broadcastFailure.getMessage());
        }
    }
}
