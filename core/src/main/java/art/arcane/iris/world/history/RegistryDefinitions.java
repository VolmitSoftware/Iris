package art.arcane.iris.world.history;

import art.arcane.iris.spi.PlatformGenerationRegistry;
import art.arcane.iris.world.history.GenerationRegistryContract.PhysicalResourceKey;

import java.io.IOException;
import java.util.Objects;

/** Reads definitions from the platform registry and checks that generated ones are canonical JSON. */
final class RegistryDefinitions {
    private RegistryDefinitions() {
    }

    static PhysicalResourceKey key(String registryKey, String resourceKey) {
        return new PhysicalResourceKey(registryKey, resourceKey);
    }

    static PlatformGenerationRegistry.Definition require(
            PlatformGenerationRegistry registry,
            PhysicalResourceKey key
    ) throws IOException {
        PlatformGenerationRegistry.Definition definition;
        try {
            definition = registry.definition(key.registryKey(), key.resourceKey());
        } catch (RuntimeException exception) {
            throw new IOException("Unable to capture generation registry definition for "
                    + key.registryKey() + " / " + key.resourceKey() + ".", exception);
        }
        if (definition == null) {
            throw new IOException("Missing generation registry definition for "
                    + key.registryKey() + " / " + key.resourceKey() + ".");
        }
        return definition;
    }

    static PlatformGenerationRegistry.Definition requireGenerated(
            PlatformGenerationRegistry registry,
            PhysicalResourceKey key
    ) throws IOException {
        try {
            PlatformGenerationRegistry.Definition definition = registry.generatedDefinition(
                    key.registryKey(),
                    key.resourceKey()
            );
            requireCanonicalJson(definition, "generated registry definition");
            return definition;
        } catch (RuntimeException exception) {
            throw new IOException("Unable to capture generated registry definition for "
                    + key.registryKey() + " / " + key.resourceKey() + ".", exception);
        }
    }

    static void requireCanonicalJson(PlatformGenerationRegistry.Definition definition, String label) {
        PlatformGenerationRegistry.Definition requiredDefinition = Objects.requireNonNull(definition, label);
        if (requiredDefinition.encoding() != PlatformGenerationRegistry.Encoding.JSON) {
            throw new IllegalArgumentException(label + " must use canonical JSON encoding.");
        }
        RegistryArguments.parseJson(requiredDefinition.value());
    }
}
