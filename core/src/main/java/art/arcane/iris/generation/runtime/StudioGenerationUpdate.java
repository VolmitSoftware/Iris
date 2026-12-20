package art.arcane.iris.generation.runtime;

import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.configuration.IrisSettings;
import art.arcane.iris.world.history.StudioRegistryCapture;
import art.arcane.iris.pack.PackValidationResult;
import art.arcane.iris.pack.PackValidator;
import art.arcane.iris.pack.AtomicDirectoryPublisher;
import art.arcane.iris.world.history.GenerationEpoch;
import art.arcane.iris.world.history.GenerationEpochContractFactory;
import art.arcane.iris.world.history.GenerationHistory;
import art.arcane.iris.world.history.GenerationPackFingerprint;
import art.arcane.iris.world.history.GenerationPackRepository;
import art.arcane.iris.world.history.GenerationRegistryContract;
import art.arcane.iris.world.history.GenerationRegistryContractFactory;
import art.arcane.iris.generation.terrain.IrisDimension;

import java.io.IOException;
import java.nio.file.Path;
import java.nio.file.Files;
import java.util.List;

record StudioGenerationUpdate(
        Path stagingRoot,
        Path source,
        String fingerprint,
        GenerationEpoch.DimensionContract dimensionContract,
        StudioRegistryCapture capture,
        List<String> warnings
) implements AutoCloseable {
    GenerationRegistryContract registryContract() {
        return capture.contract();
    }

    static StudioGenerationUpdate prepare(IrisEngine engine, GenerationHistory history) throws IOException {
        Path source = engine.getStudioGenerationSource().toRealPath();
        IrisData.invalidateLoadedAuthoringResources(source.toFile());
        String fingerprint = GenerationPackFingerprint.compute(source, GenerationPackFingerprint.CURRENT_VERSION);
        GenerationEpoch active = history.activeEpoch();
        if (active.packFingerprintVersion() == GenerationPackFingerprint.CURRENT_VERSION
                && fingerprint.equals(active.packFingerprint()) && history.pendingActivation().isEmpty()) {
            return null;
        }
        Path stagingRoot = Files.createTempDirectory(history.paths().generationRoot(), ".studio-");
        Path snapshot = stagingRoot.resolve(source.getFileName());
        try {
            GenerationPackRepository.copyPackTree(source, snapshot);
            if (!fingerprint.equals(GenerationPackFingerprint.compute(snapshot, GenerationPackFingerprint.CURRENT_VERSION))) {
                throw new IOException("Studio pack changed while its update snapshot was being captured.");
            }
            return prepareSnapshot(engine, history, stagingRoot, snapshot, fingerprint);
        } catch (Throwable failure) {
            try {
                AtomicDirectoryPublisher.deleteTree(stagingRoot);
            } catch (IOException cleanupFailure) {
                failure.addSuppressed(cleanupFailure);
            }
            throw failure;
        }
    }

    private static StudioGenerationUpdate prepareSnapshot(IrisEngine engine, GenerationHistory history,
                                                           Path stagingRoot, Path source, String fingerprint)
            throws IOException {
        GenerationEpoch active = history.activeEpoch();
        IrisData data = IrisData.openRuntime(source.toFile());
        try {
            data.useVerifiedGenerationPackFingerprint(fingerprint);
            return check(engine, data, active, stagingRoot);
        } finally {
            if (!data.isClosed()) data.close();
        }
    }

    static StudioGenerationUpdate check(IrisEngine engine, IrisData data,
                                        GenerationEpoch active, Path stagingRoot) throws IOException {
        Path source = data.getDataFolder().toPath();
        PackValidationResult validation = PackValidator.validateStudio(source.toFile(), data);
        if (!validation.isLoadable()) {
            throw new IOException("Studio pack update is invalid: " + String.join("; ", validation.getBlockingErrors()));
        }
        String key = active == null ? engine.getDimension().getLoadKey() : active.dimensionContract().dimensionKey();
        IrisDimension replacement = data.getDimensionLoader().load(key);
        if (replacement == null) throw new IOException("Studio pack update is missing dimension '" + key + "'.");
        String fingerprint = data.generationPackFingerprint();
        GenerationRegistryContract previous = active == null
                ? engine.getData().studioRegistryContract() : active.registryContract();
        StudioRegistryCapture capture = GenerationRegistryContractFactory.createRetainingLoadedBiomes(
                data, replacement, fingerprint, previous, IrisSettings.get().getStudio().isPreviewUnregisteredBiomes());
        GenerationRegistryContract registry = capture.contract();
        registry.requireDefinitionsAvailableIn(GenerationRegistryContractFactory.captureRequiredDefinitions(List.of(registry)));
        data.bindGenerationRegistryContract(registry);
        engine.getPlatformHooks().validateDimensionHotload(engine, replacement);
        GenerationEpoch.DimensionContract contract = null;
        if (active != null) {
            contract = GenerationEpochContractFactory.create(
                    replacement, replacement.getLoadKey(), active.dimensionContract().dimensionTypeKey());
            if (!active.dimensionContract().hasSameLayout(contract)) {
                throw new IOException("Studio pack update changes the world's immutable dimension layout.");
            }
        }
        requireBuildableRuntime(engine, data, replacement, stagingRoot.resolve(".trial-mantle"));
        return new StudioGenerationUpdate(stagingRoot, source, fingerprint, contract,
                capture, List.copyOf(validation.getWarnings()));
    }

    private static void requireBuildableRuntime(IrisEngine engine, IrisData data, IrisDimension dimension,
                                                Path mantleDirectory) throws IOException {
        try {
            var trial = engine.buildDetachedGenerationRuntime(
                    new EngineTarget(engine.getWorld(), dimension, data), mantleDirectory, null);
            engine.closeDetachedGenerationRuntime(trial);
        } catch (RuntimeException failure) {
            throw new IOException("Studio pack update cannot build a generation runtime: " + failure.getMessage(), failure);
        }
    }

    @Override
    public void close() throws IOException {
        AtomicDirectoryPublisher.deleteTree(stagingRoot);
    }
}
