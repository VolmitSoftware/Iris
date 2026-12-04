package art.arcane.iris.world.history;

import art.arcane.iris.generation.biome.IrisBiomeCustom;
import art.arcane.iris.generation.terrain.IrisDimension;
import art.arcane.iris.pack.datapack.IDataFixer;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.pack.validation.ContentGate;
import art.arcane.iris.spi.PlatformGenerationRegistry;
import art.arcane.iris.world.history.GenerationRegistryContract.GeneratedSource;
import art.arcane.iris.world.history.GenerationRegistryContract.PhysicalResourceKey;
import art.arcane.iris.world.history.GenerationRegistryContractFactory.CustomBiomeDefinition;
import art.arcane.volmlib.nativelib.terrain.RegistryClientNames;

import java.io.IOException;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.function.UnaryOperator;

import static art.arcane.iris.world.history.GenerationRegistryContractFactory.BIOME_REGISTRY;
import static art.arcane.iris.world.history.GenerationRegistryContractFactory.CUSTOM_BIOME_EFFECTIVE_SOURCE_SCHEMA;
import static art.arcane.iris.world.history.RegistryArguments.requireText;

/**
 * Maps a custom biome to its content-addressed registry resource, and registers the authored name clients show for
 * that resource.
 */
final class CustomBiomeIdentities {
    private static final String CLIENT_NAMESPACE = "iris:";
    private static final String UNSAFE_PATH_CHARACTERS = "[^a-z0-9/._-]";

    private CustomBiomeIdentities() {
    }

    static CustomBiomeDefinition define(
            IrisData data,
            IrisDimension dimension,
            IrisBiomeCustom customBiome,
            IDataFixer fixer,
            PlatformGenerationRegistry registry
    ) {
        IrisData requiredData = Objects.requireNonNull(data, "data");
        IrisDimension requiredDimension = Objects.requireNonNull(dimension, "dimension");
        IrisBiomeCustom requiredBiome = Objects.requireNonNull(customBiome, "customBiome");
        IDataFixer requiredFixer = Objects.requireNonNull(fixer, "fixer");
        PlatformGenerationRegistry requiredRegistry = Objects.requireNonNull(registry, "registry");
        String sourceJson = requiredBiome.generateJson(requiredFixer, requiredData.getContentGate());
        String semanticJson = CustomBiomeSemantics.effectiveJson(requiredBiome, requiredData.getContentGate());
        String authoredDefinitionFingerprint = RegistryFingerprints.customBiomeAuthoredDefinition(semanticJson);
        String identityFingerprint = RegistryFingerprints.customBiomeIdentity(
                authoredDefinitionFingerprint,
                requiredDimension.getLoadKey(),
                requiredBiome.getId()
        );
        String resourceKey = requiredRegistry.customBiomeResourceKey(identityFingerprint);
        registerClientName(requiredDimension.getLoadKey(), requiredBiome.getId(), resourceKey);
        PhysicalResourceKey physicalKey = RegistryDefinitions.key(BIOME_REGISTRY, resourceKey);
        PlatformGenerationRegistry.Definition canonicalDefinition = requiredRegistry.canonicalDefinition(
                BIOME_REGISTRY,
                resourceKey,
                sourceJson
        );
        RegistryDefinitions.requireCanonicalJson(canonicalDefinition, "canonical custom biome definition");
        String canonicalSource = canonicalDefinition.value();
        return new CustomBiomeDefinition(
                physicalKey,
                identityFingerprint,
                authoredDefinitionFingerprint,
                semanticJson,
                RegistryFingerprints.customBiomeDefinition(canonicalSource),
                canonicalSource,
                canonicalDefinition
        );
    }

    static String resourceKey(
            String dimensionKey,
            IrisBiomeCustom customBiome,
            ContentGate contentGate,
            UnaryOperator<String> resourceKeyForIdentity
    ) {
        String resourceKey = resourceKeyForIdentity.apply(RegistryFingerprints.customBiomeIdentity(
                RegistryFingerprints.customBiomeAuthoredDefinition(
                        CustomBiomeSemantics.effectiveJson(customBiome, contentGate)
                ),
                dimensionKey,
                customBiome.getId()
        ));
        registerClientName(dimensionKey, customBiome.getId(), resourceKey);
        return resourceKey;
    }

    /** The lowest recorded resource key whose semantics produce this biome's identity in the given dimension. */
    static String requireRecordedResourceKey(
            GenerationRegistryContract contract,
            String dimensionKey,
            String customBiomeId,
            PlatformGenerationRegistry registry
    ) throws IOException {
        String selectedKey = null;
        for (Map.Entry<PhysicalResourceKey, GeneratedSource> entry : contract.generatedSources().entrySet()) {
            if (!isCustomBiomeSource(entry.getKey(), entry.getValue())) {
                continue;
            }
            String expectedResourceKey = registry.customBiomeResourceKey(RegistryFingerprints.customBiomeIdentity(
                    entry.getValue().semanticSha256(),
                    dimensionKey,
                    customBiomeId
            ));
            if (!entry.getKey().resourceKey().equals(expectedResourceKey)) {
                continue;
            }
            GeneratedRegistrySources.requireSemanticFingerprint(
                    entry.getKey(),
                    entry.getValue(),
                    contract.definitions().get(entry.getKey())
            );
            if (selectedKey == null || expectedResourceKey.compareTo(selectedKey) < 0) {
                selectedKey = expectedResourceKey;
            }
        }
        if (selectedKey == null) {
            throw new IOException("Historical generation registry contract has no custom biome mapping for "
                    + requireText(dimensionKey, "Dimension load key") + ":"
                    + requireText(customBiomeId, "Custom biome ID") + ".");
        }
        registerClientName(dimensionKey, customBiomeId, selectedKey);
        return selectedKey;
    }

    static boolean isCustomBiomeSource(PhysicalResourceKey key, GeneratedSource source) {
        return key.registryKey().equals(BIOME_REGISTRY)
                && source.sourceSchema().equals(CUSTOM_BIOME_EFFECTIVE_SOURCE_SCHEMA);
    }

    static void registerClientName(String dimensionKey, String biomeId, String resourceKey) {
        String dimension = clientPathSegment(requireText(dimensionKey, "Dimension load key"));
        String biome = clientPathSegment(requireText(biomeId, "Custom biome ID"));
        RegistryClientNames.register(BIOME_REGISTRY, resourceKey, CLIENT_NAMESPACE + dimension + "/" + biome);
    }

    private static String clientPathSegment(String value) {
        return value.toLowerCase(Locale.ROOT).replaceAll(UNSAFE_PATH_CHARACTERS, "_");
    }
}
