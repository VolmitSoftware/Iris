package art.arcane.iris.generation.runtime;

import art.arcane.iris.generation.runtime.IrisEngine.GenerationRuntimeBinding;

import java.util.Objects;

/** Hands out the bindings of one engine's generation runtimes and recognises them when callers pass them back. */
final class RuntimeBindings {
    private final IrisEngine owner;

    RuntimeBindings(IrisEngine owner) {
        this.owner = Objects.requireNonNull(owner, "Iris engine");
    }

    GenerationRuntimeBinding bind(GenerationRuntime runtime) {
        return new GenerationRuntimeBinding(owner, runtime);
    }

    GenerationRuntime requireOwned(GenerationRuntimeBinding binding) {
        if (!binding.belongsTo(owner)) {
            throw new IllegalArgumentException("Generation runtime binding belongs to a different Iris engine.");
        }
        return binding.generationRuntime();
    }
}
