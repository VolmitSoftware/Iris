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

import art.arcane.iris.structure.nativegen.NativeStructureVolumeIndex;
import art.arcane.iris.structure.placement.StructureReachability;
import art.arcane.iris.structure.placement.StructurePlacementScope;
import art.arcane.iris.structure.placement.IrisStructureLocator;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.generation.runtime.EngineBackgroundTasks.BackgroundTaskDrain;
import art.arcane.iris.generation.runtime.EngineRuntimeBuilder.RuntimeAssembly;
import art.arcane.iris.structure.nativegen.NativeStructureOwnershipStore;
import art.arcane.iris.generation.mantle.EngineMantle;
import art.arcane.iris.world.history.GenerationAdmission;
import art.arcane.iris.world.history.GenerationHistory;
import art.arcane.iris.spi.IrisLogging;
import art.arcane.iris.spi.IrisServices;
import art.arcane.iris.spi.CleanupFailures;

import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.ArrayList;
import java.util.List;
import java.util.Iterator;
import java.util.Set;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Owns the ordered teardown of a single {@link IrisEngine}, both for a normal close and for a
 * construction that failed part way through. Every resource release is gated on the previous one
 * having succeeded so a partially released engine never reports itself as closed.
 */
final class EngineShutdownSequence {
    private static final long CLOSE_RETRY_DRAIN_TIMEOUT_MILLIS = 5000L;

    private final IrisEngine engine;
    private final List<GenerationAdmission.RuntimeLease> generationAdmissions = new ArrayList<>(1);
    private final Set<RuntimeAssembly> incompleteAssemblies = ConcurrentHashMap.newKeySet();
    private final Set<EngineRuntime> unpublishedRuntimes = Collections.synchronizedSet(
            Collections.newSetFromMap(new IdentityHashMap<>()));
    private final Set<EngineTarget> incompleteTargets = Collections.synchronizedSet(
            Collections.newSetFromMap(new IdentityHashMap<>()));
    private final Map<GenerationRuntime, CompletableFuture<Throwable>> detachedRuntimeCloses = new IdentityHashMap<>();
    private boolean runtimeReleased;
    private boolean worldManagerStopped;
    private boolean targetReleased;
    private boolean engineDataReleased;
    private boolean preservationReleased;

    EngineShutdownSequence(IrisEngine engine) {
        this.engine = engine;
    }

    void retainGenerationHistory(GenerationHistory history) {
        generationAdmissions.add(history.retainRuntime());
    }

    synchronized void close() {
        if (!engine.lifecycle.beginShutdown()) {
            return;
        }
        Throwable routerFailure = CleanupFailures.run(null, this::drainNativeStructureBootstrap);
        if (routerFailure == null) {
            routerFailure = stopWorldManager();
        }
        if (routerFailure == null) {
            routerFailure = CleanupFailures.run(null, engine.generationHistory::closeAttached);
        }
        if (routerFailure != null) {
            engine.lifecycle.fail();
            reportIncompleteClose(routerFailure);
            return;
        }
        Throwable failure;
        if (!engine.lifecycle.beginShutdown()) {
            return;
        }
        engine.lifecycle.suspendAdmission();
        EngineTickRegistry.unregisterTicking(engine);
        // Best-effort like every other step: a pregen join timeout must not escape the
        // shutdown before anything is saved or released. On failure, save what
        // can be saved and leave the close incomplete-but-retryable (a live pregen writer
        // may still hold the mantle, so the releases are skipped).
        Throwable pregenFailure = CleanupFailures.run(null, () -> engine.getPlatformHooks().shutdownPregenerator(engine));
        if (pregenFailure != null) {
            engine.lifecycle.fail();
            failure = pregenFailure;
            failure = CleanupFailures.run(failure, engine.engineDataStore::savePrefetchOnce);
            failure = CleanupFailures.run(failure, engine::saveEngineData);
            failure = CleanupFailures.run(failure, () -> engine.getMantle().saveAllNow());
            reportIncompleteClose(failure);
            return;
        }
        Throwable drainFailure = null;
        try {
            engine.getGenerationSessions().sealAndAwait("close", IrisEngine.SESSION_DRAIN_TIMEOUT_MILLIS, true);
        } catch (GenerationSessionException e) {
            drainFailure = e;
        }
        if (drainFailure != null) {
            // A drain timeout must not abandon teardown: give remaining admitted work
            // one final bounded drain before deciding whether resources can be released.
            IrisLogging.warn("Iris generation did not drain for close on " + engine.getWorld().name()
                    + "; waiting briefly for remaining work.");
            try {
                engine.getGenerationSessions().sealAndAwait("close-retry", CLOSE_RETRY_DRAIN_TIMEOUT_MILLIS, true);
                drainFailure = null;
            } catch (GenerationSessionException e) {
                drainFailure = CleanupFailures.append(drainFailure, e);
            }
        }
        if (drainFailure != null) {
            // A live lease may be mid-write, so the mantle must not be closed at it — but
            // dirty plates can still be flushed (saveAll is synchronized) so terrain since
            // the last periodic save is not lost. The close stays incomplete and retryable.
            engine.lifecycle.fail();
            failure = CleanupFailures.run(drainFailure, () -> engine.getMantle().saveAllNow());
            reportIncompleteClose(failure);
            return;
        }

        BackgroundTaskDrain backgroundDrain = engine.backgroundTasks.drainBackgroundTasks("close");
        failure = backgroundDrain.failure();
        if (!backgroundDrain.allowsResourceRelease() && failure == null) {
            failure = new IllegalStateException("Iris background tasks remain active during close.");
        }

        if (backgroundDrain.allowsResourceRelease()) {
            Throwable ownershipFailure = CleanupFailures.run(null,
                    () -> NativeStructureOwnershipStore.close(engine));
            failure = CleanupFailures.append(failure, ownershipFailure);
            if (ownershipFailure == null) {
                Throwable prefetchFailure = CleanupFailures.run(null, engine.engineDataStore::savePrefetchOnce);
                Throwable engineDataFailure = CleanupFailures.run(null, engine::saveEngineData);
                failure = CleanupFailures.append(failure, prefetchFailure);
                failure = CleanupFailures.append(failure, engineDataFailure);
                failure = releaseRuntime(failure);
                if (runtimeReleased) {
                    failure = releaseTarget(failure);
                }
                if (prefetchFailure == null
                        && engineDataFailure == null
                        && runtimeReleased
                        && targetReleased) {
                    failure = releaseEngineDataForShutdown(failure);
                }
                if (engineDataReleased) {
                    failure = releasePreservation(failure);
                }
            }
        }
        if (failure == null
                && runtimeReleased
                && targetReleased
                && engineDataReleased
                && preservationReleased) {
            failure = releaseGenerationAdmissions(failure);
            if (failure == null) {
                engine.lifecycle.markClosed();
                failure = CleanupFailures.append(failure, CleanupFailures.run(null, this::releaseStructureRegistries));
                IrisLogging.debug("Engine Fully Shutdown!");
            }
        }
        if (failure != null) {
            reportIncompleteClose(failure);
        }
    }

    private void drainNativeStructureBootstrap() {
        Throwable failure = engine.nativeStructures.awaitBootstrapForClose();
        if (failure != null) {
            IrisLogging.reportError("Native structure bootstrap failed for " + engine.getWorld().name()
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
        IrisLogging.error("Iris engine shutdown remains incomplete after cleanup failures for " + engine.getWorld().name() + ".");
        IrisLogging.reportError(failure);
        throw new IllegalStateException("Iris engine shutdown remains incomplete after cleanup failures.", failure);
    }

    /** Engine-keyed structure registries hold only live engines, so a closed engine removes itself from each one. */
    private void releaseStructureRegistries() {
        NativeStructureOwnershipStore.release(engine);
        IrisStructureLocator.invalidate(engine);
        StructurePlacementScope.invalidate(engine);
        StructureReachability.invalidate(engine);
        NativeStructureVolumeIndex.uninstall(engine);
    }

    void cleanupFailedConstruction(Throwable original) {
        engine.lifecycle.abandonConstruction();
        EngineTickRegistry.unregisterTicking(engine);
        Throwable cleanupFailure = null;
        boolean sessionsDrained = true;
        try {
            engine.getGenerationSessions().sealAndAwait("failed initialization", 0L, true);
        } catch (Throwable e) {
            sessionsDrained = false;
            cleanupFailure = CleanupFailures.append(cleanupFailure, e);
        }
        engine.backgroundTasks.cancelBackgroundTasks("failed initialization");
        BackgroundTaskDrain backgroundDrain = engine.backgroundTasks.drainBackgroundTasks("failed initialization");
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
        Throwable ownershipFailure = CleanupFailures.run(null,
                () -> NativeStructureOwnershipStore.close(engine));
        cleanupFailure = CleanupFailures.append(cleanupFailure, ownershipFailure);
        if (ownershipFailure == null) {
            cleanupFailure = releaseRuntime(cleanupFailure);
            if (runtimeReleased) {
                cleanupFailure = releaseTarget(cleanupFailure);
            }
            if (targetReleased) {
                cleanupFailure = releaseEngineDataForShutdown(cleanupFailure);
            }
            if (engineDataReleased) {
                cleanupFailure = releasePreservation(cleanupFailure);
            }
            if (runtimeReleased && targetReleased && engineDataReleased && preservationReleased) {
                cleanupFailure = releaseGenerationAdmissions(cleanupFailure);
                if (generationAdmissions.isEmpty()) {
                    engine.lifecycle.markReleasedAfterFailedConstruction();
                    cleanupFailure = CleanupFailures.append(cleanupFailure, CleanupFailures.run(null, this::releaseStructureRegistries));
                }
            }
        }
        if (cleanupFailure != null && cleanupFailure != original) {
            original.addSuppressed(cleanupFailure);
        }
    }

    Throwable closeAssembly(RuntimeAssembly assembly, Throwable failure) {
        if (assembly == null) {
            return failure;
        }
        incompleteAssemblies.add(assembly);
        RuntimeAssembly previous = engine == null ? null : engine.threadState.assembly();
        if (engine != null) {
            engine.threadState.setAssembly(assembly);
        }
        Throwable assemblyFailure;
        try {
            assemblyFailure = closeAssemblyResources(assembly);
        } finally {
            if (engine != null) {
                engine.threadState.setAssembly(previous);
            }
        }
        if (assemblyFailure == null) {
            incompleteAssemblies.remove(assembly);
        } else if (engine != null) {
            engine.lifecycle.fail();
        }
        return CleanupFailures.append(failure, assemblyFailure);
    }

    void retainUnpublishedRuntime(EngineRuntime runtime) {
        unpublishedRuntimes.add(runtime);
    }

    boolean retainsData(IrisData data) {
        GenerationRuntime active = engine.runtimes.activeGeneration();
        if (active != null && active.data() == data) {
            return true;
        }
        for (RuntimeAssembly assembly : incompleteAssemblies) {
            if (assembly.target.getData() == data) {
                return true;
            }
        }
        for (EngineRuntime runtime : unpublishedRuntimes.toArray(new EngineRuntime[0])) {
            if (runtime.generation().data() == data) {
                return true;
            }
        }
        for (EngineTarget target : incompleteTargets.toArray(new EngineTarget[0])) {
            if (target.getData() == data) {
                return true;
            }
        }
        return false;
    }

    Throwable closeRuntime(EngineRuntime engineRuntime, Throwable failure) {
        return closeRuntime(engineRuntime, null, failure);
    }

    Throwable closeRuntime(
            EngineRuntime engineRuntime,
            EngineMantle retainedMantle,
            Throwable failure
    ) {
        if (engineRuntime == null) {
            return failure;
        }
        Throwable serviceFailure = engineRuntime == engine.runtimes.active()
                ? stopWorldManager()
                : CleanupFailures.run(null, engineRuntime.worldManager()::close);
        serviceFailure = CleanupFailures.run(serviceFailure, engineRuntime.effects()::close);
        if (serviceFailure != null) {
            return CleanupFailures.append(failure, serviceFailure);
        }
        return closeGenerationRuntime(engineRuntime.generation(), retainedMantle, failure);
    }

    Throwable closeGenerationRuntime(GenerationRuntime generationRuntime, Throwable failure) {
        return closeGenerationRuntime(generationRuntime, null, failure);
    }

    Throwable closeGenerationRuntime(
            GenerationRuntime generationRuntime,
            EngineMantle retainedMantle,
            Throwable failure
    ) {
        if (generationRuntime == null) {
            return failure;
        }
        Throwable modeFailure = CleanupFailures.run(null, generationRuntime.mode()::close);
        if (modeFailure != null) {
            return CleanupFailures.append(failure, modeFailure);
        }
        Throwable complexFailure = CleanupFailures.run(null, generationRuntime.complex()::close);
        failure = CleanupFailures.append(failure, complexFailure);
        if (complexFailure != null) {
            return failure;
        }
        failure = CleanupFailures.run(failure, () -> generationRuntime.hash32().cancel(true));
        if (generationRuntime.mantle() != retainedMantle) {
            failure = CleanupFailures.append(failure, closeMantle(generationRuntime.mantle()));
        }
        return failure;
    }

    DetachedRuntimeClose claimDetachedRuntimeClose(GenerationRuntime runtime, boolean rejectConcurrent) {
        synchronized (engine.lifecycle.lock()) {
            if (!engine.runtimes.isDetached(runtime)) {
                return new DetachedRuntimeClose(CompletableFuture.completedFuture(null), false);
            }
            CompletableFuture<Throwable> existing = detachedRuntimeCloses.get(runtime);
            if (existing != null) {
                if (rejectConcurrent) {
                    throw new IllegalStateException("Detached Iris generation runtime is already retiring.");
                }
                return new DetachedRuntimeClose(existing, false);
            }
            CompletableFuture<Throwable> completion = new CompletableFuture<>();
            detachedRuntimeCloses.put(runtime, completion);
            if (rejectConcurrent) {
                engine.runtimes.beginRetirement(runtime);
            }
            return new DetachedRuntimeClose(completion, true);
        }
    }

    void finishDetachedRuntimeClose(GenerationRuntime runtime, DetachedRuntimeClose close, Throwable failure) {
        synchronized (engine.lifecycle.lock()) {
            engine.runtimes.finishRetirement(runtime, failure == null);
            close.completion().complete(failure);
            detachedRuntimeCloses.remove(runtime);
        }
    }

    Throwable closeDetachedGenerationRuntime(GenerationRuntime generationRuntime, Throwable failure) {
        IrisEngine.GenerationRuntimeBinding binding = new IrisEngine.GenerationRuntimeBinding(
                engine,
                generationRuntime);
        Throwable runtimeFailure;
        try (IrisEngine.GenerationRuntimeScope ignored = engine.threadState.open(binding)) {
            runtimeFailure = closeGenerationRuntime(generationRuntime, null);
        } catch (Throwable scopeFailure) {
            runtimeFailure = scopeFailure;
        }
        if (runtimeFailure != null) {
            return CleanupFailures.append(failure, runtimeFailure);
        }
        return closeDetachedTarget(generationRuntime.target(), failure);
    }

    Throwable closeDetachedTarget(EngineTarget target, Throwable failure) {
        for (RuntimeAssembly assembly : incompleteAssemblies) {
            if (assembly.target == target) {
                return CleanupFailures.append(failure,
                        new IllegalStateException("Iris runtime assembly still owns the detached target."));
            }
        }
        for (EngineRuntime runtime : unpublishedRuntimes.toArray(new EngineRuntime[0])) {
            if (runtime.generation().target() == target) {
                return CleanupFailures.append(failure,
                        new IllegalStateException("Iris unpublished runtime still owns the detached target."));
            }
        }
        failure = CleanupFailures.run(failure, () -> target.getData().unregisterEngine(engine));
        failure = CleanupFailures.run(failure, target::close);
        failure = CleanupFailures.run(failure, target.getData()::close);
        return failure;
    }

    private Throwable releaseRuntime(Throwable failure) {
        if (runtimeReleased) {
            return failure;
        }
        Throwable incompleteFailure = closeIncompleteRuntimes();
        if (incompleteFailure != null) {
            return CleanupFailures.append(failure, incompleteFailure);
        }
        Throwable detachedFailure = closeDetachedGenerationRuntimes(null);
        if (detachedFailure != null) {
            return CleanupFailures.append(failure, detachedFailure);
        }
        Throwable runtimeFailure = closeRuntime(engine.runtimes.active(), null);
        if (runtimeFailure != null) {
            return CleanupFailures.append(failure, runtimeFailure);
        }
        engine.runtimes.clearActive();
        runtimeReleased = true;
        return failure;
    }

    private Throwable stopWorldManager() {
        EngineRuntime active = engine.runtimes.active();
        if (worldManagerStopped || active == null) {
            return null;
        }
        Throwable failure = CleanupFailures.run(null, active.worldManager()::close);
        if (failure == null) {
            worldManagerStopped = true;
        }
        return failure;
    }

    private Throwable closeAssemblyResources(RuntimeAssembly assembly) {
        Throwable failure = CleanupFailures.run(null, () -> {
            if (assembly.worldManager != null) {
                assembly.worldManager.close();
            }
        });
        failure = CleanupFailures.run(failure, () -> {
            if (assembly.effects != null) {
                assembly.effects.close();
            }
        });
        if (failure != null) {
            return failure;
        }
        failure = CleanupFailures.run(null, () -> {
            if (assembly.mode != null) {
                assembly.mode.close();
            }
        });
        if (failure != null) {
            return failure;
        }
        failure = CleanupFailures.run(null, () -> {
            if (assembly.complex != null) {
                assembly.complex.close();
            }
        });
        if (failure != null) {
            return failure;
        }
        failure = CleanupFailures.run(null, () -> {
            if (assembly.hash32 != null) {
                assembly.hash32.cancel(true);
            }
        });
        if (assembly.mantle != null && assembly.ownsMantle) {
            Throwable mantleFailure = closeMantle(assembly.mantle);
            if (mantleFailure == null) {
                assembly.ownsMantle = false;
            }
            failure = CleanupFailures.append(failure, mantleFailure);
        }
        return failure;
    }

    private Throwable closeIncompleteRuntimes() {
        Throwable failure = null;
        for (RuntimeAssembly assembly : incompleteAssemblies.toArray(new RuntimeAssembly[0])) {
            Throwable assemblyFailure = closeAssembly(assembly, null);
            if (assemblyFailure == null && assembly.target != engine.runtimes.publishedTarget()) {
                incompleteTargets.add(assembly.target);
            }
            failure = CleanupFailures.append(failure, assemblyFailure);
        }
        GenerationRuntime active = engine.runtimes.activeGeneration();
        EngineMantle retainedMantle = active == null ? null : active.mantle();
        for (EngineRuntime unpublished : unpublishedRuntimes.toArray(new EngineRuntime[0])) {
            Throwable runtimeFailure = closeRuntime(unpublished, retainedMantle, null);
            if (runtimeFailure == null) {
                unpublishedRuntimes.remove(unpublished);
                if (unpublished.generation().target() != engine.runtimes.publishedTarget()) {
                    incompleteTargets.add(unpublished.generation().target());
                }
            }
            failure = CleanupFailures.append(failure, runtimeFailure);
        }
        for (EngineTarget target : incompleteTargets.toArray(new EngineTarget[0])) {
            Throwable targetFailure = closeDetachedTarget(target, null);
            if (targetFailure == null) {
                incompleteTargets.remove(target);
            }
            failure = CleanupFailures.append(failure, targetFailure);
        }
        return failure;
    }

    private static Throwable closeMantle(EngineMantle mantle) {
        Throwable failure = CleanupFailures.run(null, mantle::saveAllNow);
        return failure == null ? CleanupFailures.run(null, mantle::close) : failure;
    }

    private Throwable closeDetachedGenerationRuntimes(Throwable failure) {
        GenerationRuntime[] detachedRuntimes = engine.runtimes.detachedSnapshot();
        for (GenerationRuntime detached : detachedRuntimes) {
            DetachedRuntimeClose close = claimDetachedRuntimeClose(detached, false);
            Throwable detachedFailure;
            if (close.owner()) {
                detachedFailure = null;
                try {
                    detachedFailure = closeDetachedGenerationRuntime(detached, null);
                } catch (Throwable closeFailure) {
                    detachedFailure = closeFailure;
                } finally {
                    finishDetachedRuntimeClose(detached, close, detachedFailure);
                }
            } else {
                detachedFailure = close.completion().join();
            }
            failure = CleanupFailures.append(failure, detachedFailure);
        }
        return failure;
    }

    record DetachedRuntimeClose(CompletableFuture<Throwable> completion, boolean owner) {
    }

    private Throwable releaseTarget(Throwable failure) {
        if (targetReleased) {
            return failure;
        }
        Throwable targetFailure = CleanupFailures.run(null, engine.runtimes.publishedTarget()::close);
        if (targetFailure != null) {
            return CleanupFailures.append(failure, targetFailure);
        }
        targetReleased = true;
        return failure;
    }

    private Throwable releaseEngineDataForShutdown(Throwable failure) {
        if (engineDataReleased) {
            return failure;
        }
        Throwable dataFailure = CleanupFailures.run(null, engine.engineDataStore::releaseEngineData);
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
        Throwable preservationFailure = CleanupFailures.run(null, () -> {
            PreservationRegistry registry = IrisServices.getOrNull(PreservationRegistry.class);
            if (registry != null) {
                registry.dereference();
            }
        });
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
