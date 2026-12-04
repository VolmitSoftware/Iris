package art.arcane.iris.generation.runtime;

import art.arcane.iris.generation.runtime.IrisEngine.GenerationRuntimeBinding;
import art.arcane.iris.spi.CleanupFailures;
import art.arcane.iris.world.history.GenerationKernelRegistry;
import art.arcane.iris.world.history.TransitionGenerationPlan;

import java.nio.file.Path;
import java.util.Objects;

/**
 * Builds and closes the generation runtimes an engine keeps beside its active one. A detached runtime owns its
 * own data loader and mantle directory, so building one that would share either with a live runtime is refused.
 */
final class DetachedRuntimes {
    private final EngineLifecycle lifecycle;
    private final EngineRuntimeRegistry runtimes;
    private final RuntimeBindings bindings;
    private final RuntimeTeardown teardown;
    private final EngineRuntimeBuilder runtimeBuilder;
    private final EngineHost host;
    private final EngineHotloader hotloader;

    DetachedRuntimes(
            EngineLifecycle lifecycle,
            EngineRuntimeRegistry runtimes,
            RuntimeBindings bindings,
            RuntimeTeardown teardown,
            EngineRuntimeBuilder runtimeBuilder,
            EngineHost host,
            EngineHotloader hotloader
    ) {
        this.lifecycle = lifecycle;
        this.runtimes = runtimes;
        this.bindings = bindings;
        this.teardown = teardown;
        this.runtimeBuilder = runtimeBuilder;
        this.host = host;
        this.hotloader = hotloader;
    }

    GenerationRuntimeBinding buildDetachedGenerationRuntime(
            EngineTarget runtimeTarget,
            Path mantleStorageDirectory,
            GenerationKernelRegistry.Version kernelVersion,
            TransitionGenerationPlan transitionPlan
    ) {
        EngineTarget requiredTarget = Objects.requireNonNull(runtimeTarget, "detached generation target");
        Path requiredMantleStorageDirectory = IrisEngineMantle.normalizeStorageDirectory(mantleStorageDirectory);
        synchronized (lifecycle.lock()) {
            hotloader.requireRuntimeMutation("build a detached generation runtime");
            requireDetachableTarget(requiredTarget, requiredMantleStorageDirectory);
            GenerationRuntime detached = null;
            try {
                host.register(requiredTarget.getData());
                detached = buildDetachedRuntime(requiredTarget, requiredMantleStorageDirectory, kernelVersion, transitionPlan);
                runtimes.addDetached(detached);
                return bindings.bind(detached);
            } catch (Throwable e) {
                Throwable cleanupFailure = detached == null
                        ? teardown.closeDetachedTarget(requiredTarget, null)
                        : teardown.closeDetachedGenerationRuntime(detached, null);
                if (cleanupFailure != null) {
                    e.addSuppressed(cleanupFailure);
                }
                throw EngineShutdownSequence.propagate(e);
            }
        }
    }

    private void requireDetachableTarget(EngineTarget target, Path mantleStorageDirectory) {
        GenerationRuntime active = runtimes.active().generation();
        if (target.getWorld() != active.target().getWorld()) {
            throw new IllegalArgumentException("Detached generation runtime must target this Iris world.");
        }
        if (target.getData() == active.data()) {
            throw new IllegalArgumentException("Detached generation runtime requires a detached Iris data loader.");
        }
        if (mantleStorageDirectory.equals(active.mantleStorageDirectory())) {
            throw new IllegalArgumentException("Detached generation runtime requires an exclusive mantle storage directory.");
        }
        runtimes.requireUnclaimedByDetached(target.getData(), mantleStorageDirectory);
    }

    private GenerationRuntime buildDetachedRuntime(
            EngineTarget target,
            Path mantleStorageDirectory,
            GenerationKernelRegistry.Version kernelVersion,
            TransitionGenerationPlan transitionPlan
    ) {
        GenerationKernelRegistry.Version requiredKernelVersion = Objects.requireNonNull(
                kernelVersion,
                "generation kernel version");
        if (transitionPlan == null && requiredKernelVersion.equals(GenerationKernelRegistry.standard().current())) {
            return runtimeBuilder.buildDetachedGenerationRuntime(target, mantleStorageDirectory);
        }
        return runtimeBuilder.buildDetachedGenerationRuntime(
                target,
                mantleStorageDirectory,
                requiredKernelVersion,
                transitionPlan);
    }

    void close(GenerationRuntimeBinding binding) {
        GenerationRuntimeBinding required = Objects.requireNonNull(binding, "detached generation runtime binding");
        GenerationRuntime retired;
        RuntimeTeardown.DetachedRuntimeClose retirement;
        synchronized (lifecycle.lock()) {
            GenerationRuntime runtime = bindings.requireOwned(required);
            if (runtimes.isActive(runtime)) {
                throw new IllegalArgumentException("The active Iris generation runtime cannot be closed as detached.");
            }
            if (!runtimes.isDetached(runtime)) {
                return;
            }
            retired = runtime;
            retirement = teardown.claimDetachedRuntimeClose(retired, true);
        }
        Throwable failure = retireAndClose(retired);
        teardown.finishDetachedRuntimeClose(retired, retirement, failure);
        if (failure != null) {
            throw new IllegalStateException("Failed to close a detached Iris generation runtime.", failure);
        }
    }

    /** Every failure of the retirement and the close, the ones the steps report and the one a step throws. */
    private Throwable retireAndClose(GenerationRuntime retired) {
        Throwable[] reported = new Throwable[1];
        Throwable thrown = CleanupFailures.run(null, () -> {
            reported[0] = runtimes.notifyRetired(retired.cacheId(), null);
            reported[0] = teardown.closeDetachedGenerationRuntime(retired, reported[0]);
        });
        return CleanupFailures.append(reported[0], thrown);
    }
}
