package art.arcane.iris.generation.runtime;

import art.arcane.iris.generation.runtime.IrisEngine.GenerationRuntimeBinding;
import art.arcane.iris.generation.runtime.IrisEngine.GenerationRuntimeScope;

import java.util.Objects;

/** Selects which generation runtime answers: per thread through a runtime scope, engine-wide as the default. */
final class GenerationRuntimeSelection {
    private final EngineLifecycle lifecycle;
    private final EngineRuntimeRegistry runtimes;
    private final EngineThreadState threadState;
    private final RuntimeBindings bindings;
    private final EngineNativeStructures nativeStructures;
    private final EngineHotloader hotloader;

    GenerationRuntimeSelection(
            EngineLifecycle lifecycle,
            EngineRuntimeRegistry runtimes,
            EngineThreadState threadState,
            RuntimeBindings bindings,
            EngineNativeStructures nativeStructures,
            EngineHotloader hotloader
    ) {
        this.lifecycle = lifecycle;
        this.runtimes = runtimes;
        this.threadState = threadState;
        this.bindings = bindings;
        this.nativeStructures = nativeStructures;
        this.hotloader = hotloader;
    }

    GenerationRuntimeScope openScope(GenerationRuntimeBinding binding) {
        GenerationRuntimeBinding required = Objects.requireNonNull(binding, "generation runtime binding");
        synchronized (lifecycle.lock()) {
            GenerationRuntime runtime = bindings.requireOwned(required);
            if (runtimes.isRetiring(runtime)) {
                throw new GenerationClosedException("Iris generation runtime binding is retiring.");
            }
            if (!runtimes.isLive(runtime)) {
                throw new GenerationClosedException("Iris generation runtime binding is closed or no longer owned.");
            }
            return threadState.open(required);
        }
    }

    GenerationRuntimeScope openOwningScope(IrisComplex complex) {
        Objects.requireNonNull(complex, "complex");
        synchronized (lifecycle.lock()) {
            GenerationRuntime owner = runtimes.owning(complex);
            if (owner == null || runtimes.isRetiring(owner)) {
                return null;
            }
            return threadState.open(bindings.bind(owner));
        }
    }

    void selectDefault(GenerationRuntimeBinding binding) {
        GenerationRuntimeBinding required = Objects.requireNonNull(binding, "generation runtime binding");
        synchronized (lifecycle.lock()) {
            hotloader.requireRuntimeMutation("select the default generation runtime");
            GenerationRuntime runtime = bindings.requireOwned(required);
            if (runtimes.isActive(runtime)) {
                return;
            }
            if (!runtimes.isDetached(runtime)) {
                throw new IllegalStateException("Default Iris generation runtime must be live and engine-owned.");
            }
            if (runtimes.isRetiring(runtime)) {
                throw new IllegalStateException("Default Iris generation runtime cannot be retiring.");
            }
            GenerationRuntime previous = runtimes.promoteDetached(runtime);
            nativeStructures.forgetVolumes();
            previous.complex().closeHydrologyPlanStore();
            runtime.complex().openHydrologyPlanStore();
        }
    }
}
