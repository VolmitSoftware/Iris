package art.arcane.iris.world.history;

import art.arcane.iris.generation.runtime.IrisEngine;

import java.io.IOException;

interface ActivationRuntimeFactory {
    void validateBase(
            IrisEngine engine,
            GenerationHistory history,
            GenerationActivation activation,
            GenerationEpoch epoch,
            IrisEngine.GenerationRuntimeBinding binding
    ) throws IOException;

    IrisEngine.GenerationRuntimeBinding load(
            IrisEngine engine,
            GenerationHistory history,
            GenerationActivation activation,
            GenerationEpoch epoch
    ) throws IOException;
}
