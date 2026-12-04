package art.arcane.iris.generation.runtime;

import art.arcane.iris.generation.mantle.EngineMantle;
import art.arcane.iris.generation.runtime.EngineRuntimeBuilder.RuntimeAssembly;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.spi.CleanupFailures;

import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;

/**
 * Releases the runtimes one engine built: published, detached, unpublished and half-assembled ones, together
 * with the targets they own. A resource whose release failed stays tracked so a later close retries it, and
 * data or targets still held by any tracked runtime are never released underneath it.
 */
final class RuntimeTeardown {
    private final EngineLifecycle lifecycle;
    private final EngineRuntimeRegistry runtimes;
    private final EngineThreadState threadState;
    private final EngineHost host;
    private final Function<GenerationRuntime, IrisEngine.GenerationRuntimeBinding> bindings;
    private final Set<RuntimeAssembly> incompleteAssemblies = ConcurrentHashMap.newKeySet();
    private final Set<EngineRuntime> unpublishedRuntimes = Collections.synchronizedSet(
            Collections.newSetFromMap(new IdentityHashMap<>()));
    private final Set<EngineTarget> incompleteTargets = Collections.synchronizedSet(
            Collections.newSetFromMap(new IdentityHashMap<>()));
    private final Map<GenerationRuntime, CompletableFuture<Throwable>> detachedRuntimeCloses = new IdentityHashMap<>();
    private boolean runtimeReleased;
    private boolean worldManagerStopped;
    private boolean targetReleased;

    RuntimeTeardown(
            EngineLifecycle lifecycle,
            EngineRuntimeRegistry runtimes,
            EngineThreadState threadState,
            EngineHost host,
            Function<GenerationRuntime, IrisEngine.GenerationRuntimeBinding> bindings
    ) {
        this.lifecycle = lifecycle;
        this.runtimes = runtimes;
        this.threadState = threadState;
        this.host = host;
        this.bindings = bindings;
    }

    boolean isRuntimeReleased() {
        return runtimeReleased;
    }

    boolean isTargetReleased() {
        return targetReleased;
    }

    Throwable closeAssembly(RuntimeAssembly assembly, Throwable failure) {
        if (assembly == null) {
            return failure;
        }
        incompleteAssemblies.add(assembly);
        RuntimeAssembly previous = threadState.assembly();
        threadState.setAssembly(assembly);
        Throwable assemblyFailure;
        try {
            assemblyFailure = closeAssemblyResources(assembly);
        } finally {
            threadState.setAssembly(previous);
        }
        if (assemblyFailure == null) {
            incompleteAssemblies.remove(assembly);
        } else {
            lifecycle.fail();
        }
        return CleanupFailures.append(failure, assemblyFailure);
    }

    void retainUnpublishedRuntime(EngineRuntime runtime) {
        unpublishedRuntimes.add(runtime);
    }

    boolean retainsData(IrisData data) {
        GenerationRuntime active = runtimes.activeGeneration();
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
        Throwable serviceFailure = engineRuntime == runtimes.active()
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
        synchronized (lifecycle.lock()) {
            if (!runtimes.isDetached(runtime)) {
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
                runtimes.beginRetirement(runtime);
            }
            return new DetachedRuntimeClose(completion, true);
        }
    }

    void finishDetachedRuntimeClose(GenerationRuntime runtime, DetachedRuntimeClose close, Throwable failure) {
        synchronized (lifecycle.lock()) {
            runtimes.finishRetirement(runtime, failure == null);
            close.completion().complete(failure);
            detachedRuntimeCloses.remove(runtime);
        }
    }

    Throwable closeDetachedGenerationRuntime(GenerationRuntime generationRuntime, Throwable failure) {
        Throwable runtimeFailure = failureOf(() -> {
            try (IrisEngine.GenerationRuntimeScope ignored = threadState.open(bindings.apply(generationRuntime))) {
                return closeGenerationRuntime(generationRuntime, null);
            }
        });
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
        failure = CleanupFailures.run(failure, () -> host.unregister(target.getData()));
        failure = CleanupFailures.run(failure, target::close);
        failure = CleanupFailures.run(failure, target.getData()::close);
        return failure;
    }

    Throwable stopWorldManager() {
        EngineRuntime active = runtimes.active();
        if (worldManagerStopped || active == null) {
            return null;
        }
        Throwable failure = CleanupFailures.run(null, active.worldManager()::close);
        if (failure == null) {
            worldManagerStopped = true;
        }
        return failure;
    }

    void saveActiveMantleNow() {
        runtimes.activeGeneration().mantle().saveAllNow();
    }

    Throwable releaseRuntime(Throwable failure) {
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
        Throwable runtimeFailure = closeRuntime(runtimes.active(), null);
        if (runtimeFailure != null) {
            return CleanupFailures.append(failure, runtimeFailure);
        }
        runtimes.clearActive();
        runtimeReleased = true;
        return failure;
    }

    Throwable releaseTarget(Throwable failure) {
        if (targetReleased) {
            return failure;
        }
        Throwable targetFailure = CleanupFailures.run(null, runtimes.publishedTarget()::close);
        if (targetFailure != null) {
            return CleanupFailures.append(failure, targetFailure);
        }
        targetReleased = true;
        return failure;
    }

    void releasePublishedData() {
        host.release(runtimes.publishedTarget().getData());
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
            if (assemblyFailure == null && assembly.target != runtimes.publishedTarget()) {
                incompleteTargets.add(assembly.target);
            }
            failure = CleanupFailures.append(failure, assemblyFailure);
        }
        GenerationRuntime active = runtimes.activeGeneration();
        EngineMantle retainedMantle = active == null ? null : active.mantle();
        for (EngineRuntime unpublished : unpublishedRuntimes.toArray(new EngineRuntime[0])) {
            Throwable runtimeFailure = closeRuntime(unpublished, retainedMantle, null);
            if (runtimeFailure == null) {
                unpublishedRuntimes.remove(unpublished);
                if (unpublished.generation().target() != runtimes.publishedTarget()) {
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
        for (GenerationRuntime detached : runtimes.detachedSnapshot()) {
            failure = CleanupFailures.append(failure, closeOrAwaitDetached(detached));
        }
        return failure;
    }

    private Throwable closeOrAwaitDetached(GenerationRuntime detached) {
        DetachedRuntimeClose close = claimDetachedRuntimeClose(detached, false);
        if (!close.owner()) {
            return close.completion().join();
        }
        Throwable detachedFailure = failureOf(() -> closeDetachedGenerationRuntime(detached, null));
        finishDetachedRuntimeClose(detached, close, detachedFailure);
        return detachedFailure;
    }

    /** The failure a close step reported, or the one it threw instead of reporting. */
    private static Throwable failureOf(Callable<Throwable> close) {
        Throwable[] reported = new Throwable[1];
        Throwable thrown = CleanupFailures.run(null, () -> reported[0] = close.call());
        return thrown != null ? thrown : reported[0];
    }

    record DetachedRuntimeClose(CompletableFuture<Throwable> completion, boolean owner) {
    }
}
