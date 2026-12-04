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

import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.configuration.IrisSettings;
import art.arcane.iris.platform.protocol.IrisProtocolServer;
import art.arcane.iris.generation.runtime.GenerationRuntime.BiomeMaxes;
import art.arcane.iris.generation.runtime.EngineRuntimeBuilder.RuntimeAssembly;
import art.arcane.iris.structure.placement.IrisStructureLocator;
import art.arcane.iris.structure.placement.StructureReachability;
import art.arcane.iris.generation.terrain.IrisDimension;
import art.arcane.iris.world.history.GenerationHistory;
import art.arcane.iris.world.history.IrisBoundarySignatureSampler;
import art.arcane.iris.world.history.GenerationHistoryRuntimeRouter;
import art.arcane.iris.world.history.GenerationManifest;
import art.arcane.iris.spi.IrisLogging;
import art.arcane.iris.generation.context.IrisContext;
import art.arcane.iris.spi.CleanupFailures;

import java.nio.file.Path;
import java.util.concurrent.TimeUnit;


/**
 * Reloads mutable engine runtimes and publishes immutable Studio generation activations.
 * Studio transitions drain sessions outside the lifecycle lock before freezing chunk ownership.
 * Failures before publication preserve the previous runtime; durable publication failures stop generation.
 */
final class EngineHotloader {
    private final IrisEngine engine;
    private final Object studioTransitionLock = new Object();
    private volatile Path studioSource;
    private volatile boolean studioCutoverActive;

    EngineHotloader(IrisEngine engine) {
        this.engine = engine;
    }

    void configureStudioSource(Path source) {
        if (studioSource != null && !studioSource.equals(source)) {
            throw new IllegalStateException("The Studio authoring pack is already configured.");
        }
        studioSource = source;
    }

    Path studioSource() {
        return studioSource;
    }

    boolean isStudioCutoverActive() {
        return studioCutoverActive;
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
        engine.nativeStructures.awaitBootstrap("complex hotload");
        synchronized (engine.lifecycle.lock()) {
            engine.requireRunning("rebuild the biome complex");
            requireMutableGenerationRuntime("rebuild the biome complex");
            engine.nativeStructures.requireBootstrapComplete("complex hotload");
            engine.lifecycle.beginHotload();
            EngineRuntime previous = engine.runtimes.active();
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
                        assembly.target, engine.getEnvironment().platform(), assembly.runtimeKernel, assembly.transitionPlan, engine.isStudio());
                engine.threadState.setAssembly(assembly);
                EngineRuntime next;
                try (IrisContext.Scope ignored = IrisContext.open(engine, engine.getGenerationSessions().currentSessionId(), null)) {
                    assembly.complex = assembly.runtimeKernel.createComplex(engine, assembly.transitionPlan, false);
                    assembly.dimensionStackContext = assembly.runtimeKernel.createDimensionStackContext(engine);
                    assembly.upperContext = assembly.runtimeKernel.createUpperContext(engine);
                    BiomeMaxes biomeMaxes = engine.runtimeBuilder.computeBiomeMaxes();
                    EngineRuntimeBuilder.enablePreparedCache(assembly, cacheIdentity, engine);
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
                Throwable retirementFailure = CleanupFailures.run(null, previousGeneration.complex()::close);
                if (retirementFailure != null) {
                    engine.lifecycle.fail();
                    throw new IllegalStateException("Failed to retire the previous Iris biome complex.", retirementFailure);
                }
                engine.runtimes.replaceActive(next);
                published = true;
                next.generation().complex().openHydrologyPlanStore();
                engine.lifecycle.resume();
            } catch (Throwable e) {
                if (published) {
                    engine.lifecycle.halt();
                } else {
                    if (assembly != null && assembly.complex != previousGeneration.complex()) {
                        Throwable cleanupFailure = engine.shutdownSequence.closeAssembly(assembly, null);
                        if (cleanupFailure != null) {
                            e.addSuppressed(cleanupFailure);
                        }
                    }
                    if (!engine.lifecycle.hasFailed()) {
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
        engine.nativeStructures.awaitBootstrap("hotload");
        synchronized (engine.lifecycle.lock()) {
            engine.requireRunning("hotload");
            requireMutableGenerationRuntime("hotload");
            engine.nativeStructures.requireBootstrapComplete("hotload");
            engine.lifecycle.beginHotload();
            EngineRuntime previousRuntime = engine.runtimes.active();
            IrisDimension previousDimension = engine.getDimension();
            IrisData previousData = engine.getData();
            IrisData replacementData = null;
            boolean published = false;
            try {
                engine.sealForTransition("hotload", false);
                engine.prepareRuntimeHotload();
                replacementData = IrisData.openRuntime(previousData.getDataFolder());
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
                Throwable previousDataFailure = CleanupFailures.run(null, previousData::close);
                if (previousDataFailure != null) {
                    IrisLogging.error("Failed to completely release the previous Iris data runtime.");
                    IrisLogging.reportError(previousDataFailure);
                }
                engine.engineDataStore.allowPrefetchResave();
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
                broadcastStudioHotload(false, "");
            } catch (Throwable e) {
                if (!published) {
                    if (replacementData != null && !engine.shutdownSequence.retainsData(replacementData)) {
                        replacementData.unregisterEngine(engine);
                        Throwable replacementDataFailure = CleanupFailures.run(null, replacementData::close);
                        if (replacementDataFailure != null) {
                            e.addSuppressed(replacementDataFailure);
                        }
                    }
                    IrisStructureLocator.invalidate(engine);
                    StructureReachability.invalidate(engine);
                    if (!engine.lifecycle.hasFailed()) {
                        Throwable rollbackFailure = CleanupFailures.run(null, engine.getMantle()::hotload);
                        if (rollbackFailure == null) {
                            engine.runtimeBuilder.restoreRuntimeAfterFailedTransition(previousRuntime);
                        } else {
                            engine.runtimes.replaceActive(previousRuntime);
                            engine.lifecycle.fail();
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
        synchronized (studioTransitionLock) {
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
                engine.nativeStructures.awaitBootstrap("Studio generation cutover");
                engine.backgroundTasks.closeBackgroundTaskAdmission();
                backgroundAdmissionClosed = true;
                engine.backgroundTasks.drainBackgroundTasks("Studio generation cutover")
                        .requireComplete("Studio generation cutover");
                cutover = router.beginStudioCutover(IrisEngine.SESSION_DRAIN_TIMEOUT_MILLIS);
                synchronized (engine.lifecycle.lock()) {
                    engine.requireRunning("prepare the Studio pack cutover");
                    previous = engine.runtimes.active();
                    studioCutoverActive = true;
                    engine.lifecycle.beginHotload();
                }
                engine.sealForTransition("Studio generation cutover", false);
                long drainedAt = System.nanoTime();
                IrisBoundarySignatureSampler.checkpoint(engine);
                long checkpointedAt = System.nanoTime();
                synchronized (engine.lifecycle.lock()) {
                    if (!engine.lifecycle.isHotloading() || engine.runtimes.active() != previous) {
                        throw new IllegalStateException("Studio engine changed while its generation cutover was draining.");
                    }
                    engine.prepareRuntimeHotload();
                    IrisSettings settings = engine.getEnvironment().currentSettings();
                    int transitionWidth = settings.getStudio().isBlendChanges()
                            ? settings.getGenerator().getGenerationTransitionWidthBlocks() : 0;
                    history.stageUpdate(update.source(), update.fingerprint(), update.dimensionContract(),
                            update.registryContract(), transitionWidth);
                }
                long stagedAt = System.nanoTime();
                cutover.promotePending();
                long promotedAt = System.nanoTime();
                synchronized (engine.lifecycle.lock()) {
                    if (!engine.lifecycle.isHotloading()) {
                        throw new IllegalStateException("Studio engine changed while its generation cutover was publishing.");
                    }
                    IrisStructureLocator.invalidate(engine);
                    StructureReachability.invalidate(engine);
                    engine.runtimeBuilder.refreshStudioRuntimeServices();
                    engine.engineDataStore.allowPrefetchResave();
                    engine.getEngineData().getStatistics().hotloaded();
                    engine.getPlatformHooks().applyWorldBoundary(engine);
                }
                long completedAt = System.nanoTime();
                IrisLogging.debug("Studio update timing: world=%s total=%dms prepare=%dms drain=%dms checkpoint=%dms stage=%dms activation=%dms refresh=%dms",
                        engine.getWorld().name(), elapsedMillis(startedAt, completedAt),
                        elapsedMillis(startedAt, preparedAt), elapsedMillis(preparedAt, drainedAt),
                        elapsedMillis(drainedAt, checkpointedAt), elapsedMillis(checkpointedAt, stagedAt),
                        elapsedMillis(stagedAt, promotedAt), elapsedMillis(promotedAt, completedAt));
                broadcastStudioHotload(false, "");
            } catch (Throwable failure) {
                if (previous != null) {
                    synchronized (engine.lifecycle.lock()) {
                        if (engine.lifecycle.isServing()) {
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
                                engine.lifecycle.halt();
                            }
                        }
                    }
                } else if (backgroundAdmissionClosed && engine.lifecycle.isRunning()) {
                    engine.backgroundTasks.openBackgroundTaskAdmission();
                }
                IrisLogging.reportError("Studio generation update failed for '" + engine.getWorld().name() + "'.", failure);
                broadcastStudioHotload(true, failure.getClass().getSimpleName() + ": " + failure.getMessage());
                throw EngineShutdownSequence.propagate(failure);
            } finally {
                synchronized (engine.lifecycle.lock()) {
                    studioCutoverActive = false;
                }
                if (cutover != null) {
                    cutover.close();
                }
                if (update != null) {
                    try {
                        update.close();
                    } catch (Exception cleanupFailure) {
                        IrisLogging.reportError("Failed to remove the staged Studio pack after its update.", cleanupFailure);
                    }
                }
            }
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
            IrisProtocolServer protocolServer = engine.getEnvironment().services().protocolServerOrNull();
            if (protocolServer == null) {
                return;
            }
            String packKey = engine.getPackSource().getFileName().toString();
            protocolServer.broadcastStudioHotload(packKey, 0, failed, message);
        } catch (Exception broadcastFailure) {
            IrisLogging.error("Iris studio hotload broadcast failed: " + broadcastFailure.getClass().getSimpleName()
                    + ": " + broadcastFailure.getMessage());
        }
    }
}
