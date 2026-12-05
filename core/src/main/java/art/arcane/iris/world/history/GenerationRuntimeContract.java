package art.arcane.iris.world.history;

import art.arcane.iris.generation.runtime.IrisEngine;

import java.io.IOException;
import java.nio.file.Path;
import art.arcane.iris.generation.transition.EpochTransition;
import art.arcane.iris.generation.kernel.GenerationKernelRegistry;

/** Checks that a runtime binding executes exactly the kernel, mantle and transition plan its activation recorded. */
final class GenerationRuntimeContract {
    private GenerationRuntimeContract() {
    }

    static void require(
            GenerationHistory history,
            GenerationActivation activation,
            GenerationEpoch epoch,
            IrisEngine.GenerationRuntimeBinding binding
    ) throws IOException {
        requireKernel(activation, epoch, binding);
        Path expectedMantle = history.paths().activationMantleRoot(activation.activationId());
        if (!expectedMantle.equals(binding.mantleStorageDirectory())) {
            throw new IOException("Generation runtime for activation " + activation.activationId()
                    + " uses mantle " + binding.mantleStorageDirectory() + " instead of " + expectedMantle + ".");
        }
        requireTransitionPlan(history, activation, binding.transitionPlan());
    }

    private static void requireKernel(
            GenerationActivation activation,
            GenerationEpoch epoch,
            IrisEngine.GenerationRuntimeBinding binding
    ) throws IOException {
        if (!epoch.kernelVersion().equals(binding.kernelVersion())) {
            throw new IOException("Generation runtime for activation " + activation.activationId()
                    + " uses kernel " + binding.kernelVersion() + " instead of " + epoch.kernelVersion() + ".");
        }
        GenerationKernelRegistry.RuntimeKernel runtimeKernel = binding.runtimeKernel();
        if (runtimeKernel == null || !epoch.kernelVersion().equals(runtimeKernel.version())) {
            throw new IOException("Generation runtime for activation " + activation.activationId()
                    + " has no matching executable kernel for " + epoch.kernelVersion() + ".");
        }
        if (!epoch.kernelImplementationFingerprint().equals(runtimeKernel.implementationFingerprint())) {
            throw new IOException("Generation runtime for activation " + activation.activationId()
                    + " uses kernel implementation " + runtimeKernel.implementationFingerprint()
                    + " instead of " + epoch.kernelImplementationFingerprint() + ".");
        }
    }

    private static void requireTransitionPlan(
            GenerationHistory history,
            GenerationActivation activation,
            EpochTransition actualPlan
    ) throws IOException {
        if (activation.isInitial()) {
            if (actualPlan != null) {
                throw new IOException("Initial generation activation cannot use a transition plan.");
            }
            return;
        }
        EpochTransition expectedPlan = history.transitionPlan(activation.activationId());
        if (actualPlan == null || !expectedPlan.specification().equals(actualPlan.specification())) {
            throw new IOException("Generation runtime transition plan does not match activation "
                    + activation.activationId() + ".");
        }
    }
}
