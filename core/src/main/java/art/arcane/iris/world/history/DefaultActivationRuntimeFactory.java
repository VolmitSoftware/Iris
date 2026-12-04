package art.arcane.iris.world.history;

import art.arcane.iris.generation.runtime.EngineTarget;
import art.arcane.iris.generation.runtime.IrisEngine;
import art.arcane.iris.generation.terrain.IrisDimension;
import art.arcane.iris.pack.loading.IrisData;

import java.io.IOException;
import java.nio.file.Path;

/** Builds each activation's runtime from its immutable pack, refusing a pack or seed that no longer matches its epoch. */
final class DefaultActivationRuntimeFactory implements ActivationRuntimeFactory {
    @Override
    public void validateBase(
            IrisEngine engine,
            GenerationHistory history,
            GenerationActivation activation,
            GenerationEpoch epoch,
            IrisEngine.GenerationRuntimeBinding binding
    ) throws IOException {
        requireWorldSeed(epoch, binding.target().getWorld().getRawWorldSeed());
        Path expectedPack = history.packRoot(activation.activationId());
        Path actualPack = binding.target().getData().getDataFolder().toPath().toAbsolutePath().normalize();
        if (!expectedPack.equals(actualPack)) {
            throw new IOException("Base Iris runtime does not use active activation "
                    + activation.activationId() + " pack " + expectedPack + ".");
        }
        binding.target().getData().bindGenerationRegistryContract(epoch.registryContract());
        requireDimensionContract(binding.target().getDimension(), epoch, actualPack);
    }

    @Override
    public IrisEngine.GenerationRuntimeBinding load(
            IrisEngine engine,
            GenerationHistory history,
            GenerationActivation activation,
            GenerationEpoch epoch
    ) throws IOException {
        requireWorldSeed(epoch, engine.getWorld().getRawWorldSeed());
        Path packRoot = history.packRoot(activation.activationId());
        IrisData data = IrisData.openRuntime(packRoot.toFile());
        boolean built = false;
        try {
            IrisEngine.GenerationRuntimeBinding binding = build(engine, history, activation, epoch, data, packRoot);
            built = true;
            return binding;
        } finally {
            if (!built && !data.isClosed()) {
                data.unregisterEngine(engine);
                data.close();
            }
        }
    }

    private static IrisEngine.GenerationRuntimeBinding build(
            IrisEngine engine,
            GenerationHistory history,
            GenerationActivation activation,
            GenerationEpoch epoch,
            IrisData data,
            Path packRoot
    ) throws IOException {
        data.bindGenerationRegistryContract(epoch.registryContract());
        IrisDimension dimension = data.getDimensionLoader().load(epoch.dimensionContract().dimensionKey());
        if (dimension == null) {
            throw new IOException("Immutable generation pack does not contain dimension '"
                    + epoch.dimensionContract().dimensionKey() + "': " + packRoot);
        }
        requireDimensionContract(dimension, epoch, packRoot);
        TransitionGenerationPlan plan = activation.isInitial()
                ? null
                : history.transitionPlan(activation.activationId());
        EngineTarget target = new EngineTarget(engine.getWorld(), dimension, data);
        return engine.buildDetachedGenerationRuntime(
                target,
                history.paths().activationMantleRoot(activation.activationId()),
                epoch.kernelVersion(),
                plan
        );
    }

    private static void requireWorldSeed(GenerationEpoch epoch, long actualSeed) throws IOException {
        if (epoch.worldSeed() != actualSeed) {
            throw new IOException("Generation activation epoch requires world seed "
                    + epoch.worldSeed() + " but the Iris engine uses " + actualSeed + ".");
        }
    }

    private static void requireDimensionContract(
            IrisDimension dimension,
            GenerationEpoch epoch,
            Path packRoot
    ) throws IOException {
        GenerationEpoch.DimensionContract recorded = epoch.dimensionContract();
        GenerationEpoch.DimensionContract loaded;
        try {
            loaded = GenerationEpochContractFactory.createForEpoch(
                    dimension,
                    recorded.dimensionTypeKey(),
                    epoch
            );
        } catch (RuntimeException failure) {
            throw new IOException("Unable to validate immutable generation dimension at " + packRoot + ".", failure);
        }
        if (!recorded.equals(loaded)) {
            throw new IOException("Immutable generation pack no longer matches its dimension contract: "
                    + packRoot);
        }
    }
}
