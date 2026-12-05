package art.arcane.iris.world.history;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Objects;
import art.arcane.iris.generation.kernel.GenerationKernelRegistry;

/** Builds the epoch a pack and kernel version would publish, and checks a pack source against its fingerprint. */
final class HistoryEpochs {
    private HistoryEpochs() {
    }

    static GenerationEpoch create(
            String packFingerprint,
            long worldSeed,
            GenerationEpoch.DimensionContract dimensionContract,
            GenerationRegistryContract registryContract,
            GenerationKernelRegistry.Version version,
            GenerationKernelRegistry kernels
    ) throws IOException {
        return create(
                packFingerprint,
                GenerationPackFingerprint.CURRENT_VERSION,
                worldSeed,
                dimensionContract,
                registryContract,
                version,
                kernels
        );
    }

    static GenerationEpoch create(
            String packFingerprint,
            int packFingerprintVersion,
            long worldSeed,
            GenerationEpoch.DimensionContract dimensionContract,
            GenerationRegistryContract registryContract,
            GenerationKernelRegistry.Version version,
            GenerationKernelRegistry kernels
    ) throws IOException {
        GenerationKernelRegistry.Version requiredVersion = Objects.requireNonNull(version, "version");
        String implementationFingerprint = Objects.requireNonNull(kernels, "kernels")
                .select(requiredVersion)
                .implementationFingerprint();
        return GenerationEpoch.create(new GenerationEpoch.Spec(
                packFingerprint,
                packFingerprintVersion,
                worldSeed,
                requiredVersion.seedDerivationVersion(),
                requiredVersion.generatorAbi(),
                requiredVersion.rngVersion(),
                implementationFingerprint,
                Objects.requireNonNull(dimensionContract, "dimensionContract"),
                Objects.requireNonNull(registryContract, "registryContract")
        ));
    }

    static void requireSourceFingerprint(Path source, String expected, int packFingerprintVersion) throws IOException {
        Path requiredSource = Objects.requireNonNull(source, "packSource")
                .toAbsolutePath()
                .normalize();
        String actual = GenerationPackFingerprint.compute(requiredSource, packFingerprintVersion);
        if (!expected.equals(actual)) {
            throw new IOException("Generation pack fingerprint mismatch at " + requiredSource
                    + ": expected " + expected + " but found " + actual + ".");
        }
    }

    static void requireSourceFingerprint(Path source, GenerationEpoch epoch) throws IOException {
        requireSourceFingerprint(source, epoch.packFingerprint(), epoch.packFingerprintVersion());
    }
}
