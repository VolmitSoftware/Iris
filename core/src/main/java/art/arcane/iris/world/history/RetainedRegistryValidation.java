package art.arcane.iris.world.history;

import art.arcane.iris.pack.datapack.IDataFixer;
import art.arcane.iris.spi.PlatformGenerationRegistry;
import art.arcane.iris.world.history.GenerationRegistryContract.GeneratedSource;
import art.arcane.iris.world.history.GenerationRegistryContract.PhysicalResourceKey;

import java.io.IOException;
import java.util.Collection;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;

/**
 * Merges the registry contracts of every retained generation epoch and checks that the running platform still
 * provides each definition they recorded: platform definitions by fingerprint, generated ones by rendering their
 * recorded semantics again.
 */
final class RetainedRegistryValidation {
    private final TreeMap<PhysicalResourceKey, String> expected = new TreeMap<>();
    private final TreeMap<PhysicalResourceKey, GeneratedSource> generatedSources = new TreeMap<>();

    private RetainedRegistryValidation() {
    }

    static GenerationRegistryContract validate(
            Collection<GenerationRegistryContract> requiredContracts,
            IDataFixer fixer,
            PlatformGenerationRegistry registry
    ) throws IOException {
        RetainedRegistryValidation union = new RetainedRegistryValidation();
        for (GenerationRegistryContract contract : requiredContracts) {
            union.add(Objects.requireNonNull(contract, "required registry contract"));
        }
        return union.validateAgainst(fixer, registry);
    }

    private void add(GenerationRegistryContract contract) throws IOException {
        for (Map.Entry<PhysicalResourceKey, String> entry : contract.definitions().entrySet()) {
            String previous = expected.putIfAbsent(entry.getKey(), entry.getValue());
            if (previous != null && !previous.equals(entry.getValue())) {
                throw new IOException("Retained generation epochs require conflicting definitions for "
                        + entry.getKey().registryKey() + " / " + entry.getKey().resourceKey() + ".");
            }
        }
        for (Map.Entry<PhysicalResourceKey, GeneratedSource> entry : contract.generatedSources().entrySet()) {
            GeneratedSource previous = generatedSources.putIfAbsent(entry.getKey(), entry.getValue());
            if (previous != null && !GeneratedRegistrySources.sameSemantic(previous, entry.getValue())) {
                throw new IOException("Retained generation epochs require conflicting generated sources for "
                        + entry.getKey().registryKey() + " / " + entry.getKey().resourceKey() + ".");
            }
        }
    }

    private GenerationRegistryContract validateAgainst(IDataFixer fixer, PlatformGenerationRegistry registry)
            throws IOException {
        Map<PhysicalResourceKey, String> captured = new TreeMap<>();
        for (Map.Entry<PhysicalResourceKey, String> entry : expected.entrySet()) {
            PhysicalResourceKey key = entry.getKey();
            GeneratedSource generatedSource = generatedSources.get(key);
            if (generatedSource == null) {
                requireUnchangedPlatformDefinition(key, entry.getValue(), registry);
            } else {
                requireUnchangedGeneratedDefinition(key, generatedSource, entry.getValue(), fixer, registry);
            }
            captured.put(key, entry.getValue());
        }
        return GenerationRegistryContract.fromDefinitions(captured);
    }

    private static void requireUnchangedPlatformDefinition(
            PhysicalResourceKey key,
            String expectedFingerprint,
            PlatformGenerationRegistry registry
    ) throws IOException {
        PlatformGenerationRegistry.Definition definition = RegistryDefinitions.require(registry, key);
        String fingerprint = RegistryFingerprints.definition(key, definition, registry.runtimeIdentity());
        if (!expectedFingerprint.equals(fingerprint)) {
            throw new IOException("Historical registry definition changed for "
                    + key.registryKey() + " / " + key.resourceKey() + ".");
        }
    }

    private static void requireUnchangedGeneratedDefinition(
            PhysicalResourceKey key,
            GeneratedSource generatedSource,
            String expectedFingerprint,
            IDataFixer fixer,
            PlatformGenerationRegistry registry
    ) throws IOException {
        GeneratedRegistrySources.requireSemanticFingerprint(key, generatedSource, expectedFingerprint);
        PlatformGenerationRegistry.Definition expectedDefinition = GeneratedRegistrySources.canonicalDefinition(
                key,
                generatedSource,
                fixer,
                registry
        );
        PlatformGenerationRegistry.Definition definition = RegistryDefinitions.requireGenerated(registry, key);
        String expectedRenderedFingerprint = RegistryFingerprints.definition(
                key,
                expectedDefinition,
                RegistryFingerprints.GENERATED_RUNTIME_IDENTITY
        );
        String actualRenderedFingerprint = RegistryFingerprints.definition(
                key,
                definition,
                RegistryFingerprints.GENERATED_RUNTIME_IDENTITY
        );
        if (!expectedRenderedFingerprint.equals(actualRenderedFingerprint)) {
            throw new IOException("Historical generated registry definition changed for "
                    + key.registryKey() + " / " + key.resourceKey() + ".");
        }
    }
}
