package art.arcane.iris.world.history;

import art.arcane.iris.spi.PlatformGenerationRegistry;
import art.arcane.iris.world.history.GenerationRegistryContract.GeneratedSource;
import art.arcane.iris.world.history.GenerationRegistryContract.PhysicalResourceKey;

import java.util.Locale;
import java.util.Objects;

import static art.arcane.iris.world.history.RegistryArguments.parseJson;
import static art.arcane.iris.world.history.RegistryArguments.requireSha256;
import static art.arcane.iris.world.history.RegistryArguments.requireText;

/** The persisted fingerprints of registry definitions and custom biome identities. */
final class RegistryFingerprints {
    /** Generated definitions are fingerprinted by content alone; this identity is only checked for presence. */
    static final String GENERATED_RUNTIME_IDENTITY = "generated";

    private static final int DEFINITION_FINGERPRINT_SCHEMA = 1;
    private static final String DEFINITION_FINGERPRINT_DOMAIN = "iris-generation-registry-definition";
    private static final String GENERATED_SEMANTIC_FINGERPRINT_DOMAIN =
            "iris-generation-registry-semantic-definition";
    private static final int CUSTOM_BIOME_DEFINITION_FINGERPRINT_SCHEMA = 1;
    private static final String CUSTOM_BIOME_DEFINITION_FINGERPRINT_DOMAIN =
            "iris-custom-biome-definition";
    private static final int CUSTOM_BIOME_AUTHORED_DEFINITION_FINGERPRINT_SCHEMA = 1;
    private static final String CUSTOM_BIOME_AUTHORED_DEFINITION_FINGERPRINT_DOMAIN =
            "iris-custom-biome-authored-definition";
    private static final int CUSTOM_BIOME_IDENTITY_FINGERPRINT_SCHEMA = 1;
    private static final String CUSTOM_BIOME_IDENTITY_FINGERPRINT_DOMAIN =
            "iris-custom-biome-physical-identity";

    private RegistryFingerprints() {
    }

    static String definition(
            PhysicalResourceKey key,
            PlatformGenerationRegistry.Definition definition,
            String runtimeIdentity
    ) {
        PhysicalResourceKey requiredKey = Objects.requireNonNull(key, "key");
        PlatformGenerationRegistry.Definition requiredDefinition = Objects.requireNonNull(
                definition,
                "definition"
        );
        Objects.requireNonNull(runtimeIdentity, "runtimeIdentity");
        RegistryDigest digest = RegistryDigest.start(DEFINITION_FINGERPRINT_DOMAIN, DEFINITION_FINGERPRINT_SCHEMA)
                .string(requiredKey.registryKey())
                .string(requiredKey.resourceKey())
                .string(requiredDefinition.encoding().name());
        return switch (requiredDefinition.encoding()) {
            case JSON -> digest.json(parseJson(requiredDefinition.value())).hex();
            case CONSERVATIVE_IDENTITY -> digest.string(requiredDefinition.value()).hex();
        };
    }

    static String generatedSemantic(PhysicalResourceKey key, GeneratedSource source) {
        PhysicalResourceKey requiredKey = Objects.requireNonNull(key, "key");
        GeneratedSource requiredSource = Objects.requireNonNull(source, "source");
        return RegistryDigest.start(GENERATED_SEMANTIC_FINGERPRINT_DOMAIN, DEFINITION_FINGERPRINT_SCHEMA)
                .string(requiredKey.registryKey())
                .string(requiredKey.resourceKey())
                .string(requiredSource.sourceSchema())
                .string(requiredSource.semanticSha256())
                .json(parseJson(requiredSource.semanticJson()))
                .hex();
    }

    static String customBiomeIdentity(
            String authoredDefinitionFingerprint,
            String dimensionKey,
            String customBiomeId
    ) {
        String requiredDefinitionFingerprint = requireSha256(
                authoredDefinitionFingerprint,
                "Custom biome authored definition fingerprint"
        );
        String requiredDimensionKey = requireText(dimensionKey, "Dimension load key").toLowerCase(Locale.ROOT);
        String requiredCustomBiomeId = requireText(customBiomeId, "Custom biome ID").toLowerCase(Locale.ROOT);
        return RegistryDigest.start(CUSTOM_BIOME_IDENTITY_FINGERPRINT_DOMAIN, CUSTOM_BIOME_IDENTITY_FINGERPRINT_SCHEMA)
                .string(requiredDefinitionFingerprint)
                .string(requiredDimensionKey)
                .string(requiredCustomBiomeId)
                .hex();
    }

    static String customBiomeAuthoredDefinition(String semanticJson) {
        return RegistryDigest.start(
                        CUSTOM_BIOME_AUTHORED_DEFINITION_FINGERPRINT_DOMAIN,
                        CUSTOM_BIOME_AUTHORED_DEFINITION_FINGERPRINT_SCHEMA
                )
                .json(parseJson(Objects.requireNonNull(semanticJson, "semanticJson")))
                .hex();
    }

    static String customBiomeDefinition(String sourceJson) {
        return RegistryDigest.start(CUSTOM_BIOME_DEFINITION_FINGERPRINT_DOMAIN, CUSTOM_BIOME_DEFINITION_FINGERPRINT_SCHEMA)
                .json(parseJson(Objects.requireNonNull(sourceJson, "sourceJson")))
                .hex();
    }
}
