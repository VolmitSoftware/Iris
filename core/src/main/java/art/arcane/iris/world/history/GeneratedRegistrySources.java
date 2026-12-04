package art.arcane.iris.world.history;

import art.arcane.iris.generation.terrain.IrisDimensionType;
import art.arcane.iris.generation.terrain.IrisDimensionTypeOptions;
import art.arcane.iris.pack.datapack.IDataFixer;
import art.arcane.iris.pack.validation.ContentGate;
import art.arcane.iris.spi.PlatformGenerationRegistry;
import art.arcane.iris.world.history.GenerationRegistryContract.GeneratedSource;
import art.arcane.iris.world.history.GenerationRegistryContract.PhysicalResourceKey;
import com.google.gson.Gson;
import com.google.gson.JsonObject;

import java.io.IOException;
import java.util.Map;

import static art.arcane.iris.world.history.GenerationManifest.JsonSchema.requireFields;
import static art.arcane.iris.world.history.GenerationManifest.JsonSchema.requireInt;
import static art.arcane.iris.world.history.GenerationManifest.JsonSchema.requireObject;
import static art.arcane.iris.world.history.GenerationManifest.JsonSchema.requireString;
import static art.arcane.iris.world.history.GenerationRegistryContractFactory.CUSTOM_BIOME_EFFECTIVE_SOURCE_SCHEMA;
import static art.arcane.iris.world.history.GenerationRegistryContractFactory.DIMENSION_TYPE_EFFECTIVE_SOURCE_SCHEMA;
import static art.arcane.iris.world.history.RegistryArguments.parseJson;

/**
 * Generated registry sources recorded by a contract: their semantic fingerprints are checked, and their semantics are
 * rendered again with the current data fixer instead of trusting the recorded rendering.
 */
final class GeneratedRegistrySources {
    private static final String DIMENSION_TYPE_CONTEXT = "dimension type semantic source";

    private GeneratedRegistrySources() {
    }

    // Recorded for diagnostics only. Validation always re-renders the semantics with the current fixer.
    static String rendererIdentity(IDataFixer fixer) {
        return fixer.getClass().getName();
    }

    static boolean sameSemantic(GeneratedSource left, GeneratedSource right) {
        return left.sourceSchema().equals(right.sourceSchema())
                && left.semanticSha256().equals(right.semanticSha256())
                && parseJson(left.semanticJson()).equals(parseJson(right.semanticJson()));
    }

    static PlatformGenerationRegistry.Definition canonicalDefinition(
            PhysicalResourceKey key,
            GeneratedSource source,
            IDataFixer fixer,
            PlatformGenerationRegistry registry
    ) throws IOException {
        String renderedSource = render(key, source, fixer);
        try {
            PlatformGenerationRegistry.Definition definition = registry.canonicalDefinition(
                    key.registryKey(),
                    key.resourceKey(),
                    renderedSource
            );
            RegistryDefinitions.requireCanonicalJson(definition, "historical generated registry definition");
            return definition;
        } catch (RuntimeException failure) {
            throw new IOException("Historical generated registry source is incompatible for "
                    + key.registryKey() + " / " + key.resourceKey() + ".", failure);
        }
    }

    static String render(PhysicalResourceKey key, GeneratedSource source, IDataFixer fixer) throws IOException {
        try {
            return switch (source.sourceSchema()) {
                case CUSTOM_BIOME_EFFECTIVE_SOURCE_SCHEMA -> CustomBiomeSemantics.fromJson(key, source.semanticJson())
                        .generateJson(fixer, new ContentGate(null, Map.of(), null));
                case DIMENSION_TYPE_EFFECTIVE_SOURCE_SCHEMA -> dimensionTypeFromJson(source.semanticJson()).toJson(fixer);
                default -> throw unsupportedSchema(source);
            };
        } catch (RuntimeException failure) {
            throw new IOException("Unable to render historical generated registry semantics for "
                    + key.registryKey() + " / " + key.resourceKey() + ".", failure);
        }
    }

    static void requireSemanticFingerprint(
            PhysicalResourceKey key,
            GeneratedSource source,
            String expectedDefinitionFingerprint
    ) throws IOException {
        if (!source.semanticSha256().equals(semanticFingerprint(key, source))) {
            throw new IOException("Historical generated registry semantic fingerprint changed for "
                    + key.registryKey() + " / " + key.resourceKey() + ".");
        }
        String contractFingerprint = RegistryFingerprints.generatedSemantic(key, source);
        if (!expectedDefinitionFingerprint.equals(contractFingerprint)) {
            throw new IOException("Historical generated registry contract changed for "
                    + key.registryKey() + " / " + key.resourceKey() + ".");
        }
    }

    private static String semanticFingerprint(PhysicalResourceKey key, GeneratedSource source) throws IOException {
        try {
            return switch (source.sourceSchema()) {
                case CUSTOM_BIOME_EFFECTIVE_SOURCE_SCHEMA ->
                        RegistryFingerprints.customBiomeAuthoredDefinition(source.semanticJson());
                case DIMENSION_TYPE_EFFECTIVE_SOURCE_SCHEMA -> GenerationEpochContractFactory.fingerprintDimensionType(
                        dimensionTypeFromJson(source.semanticJson())
                );
                default -> throw unsupportedSchema(source);
            };
        } catch (RuntimeException failure) {
            throw new IOException("Invalid historical generated registry semantics for "
                    + key.registryKey() + " / " + key.resourceKey() + ".", failure);
        }
    }

    private static IOException unsupportedSchema(GeneratedSource source) {
        return new IOException("Unsupported historical generated registry source schema '"
                + source.sourceSchema() + "'.");
    }

    private static IrisDimensionType dimensionTypeFromJson(String semanticJson) {
        JsonObject semantic = RegistryArguments.requireJsonObject(semanticJson, "Dimension type semantic source");
        requireFields(semantic, DIMENSION_TYPE_CONTEXT, "base", "logicalHeight", "height", "minY", "options");
        JsonObject optionsJson = requireObject(semantic, "options", DIMENSION_TYPE_CONTEXT);
        requireFields(
                optionsJson, "dimension type options",
                "coordinateScale", "ambientLight", "fixedTime", "cloudHeight", "monsterSpawnBlockLightLimit",
                "ultrawarm", "natural", "piglinSafe", "respawnAnchorWorks", "bedWorks", "raids", "skylight", "ceiling"
        );
        IrisDimensionTypeOptions options = new Gson().fromJson(optionsJson, IrisDimensionTypeOptions.class).copy();
        return new IrisDimensionType(
                IDataFixer.Dimension.valueOf(requireString(semantic, "base", DIMENSION_TYPE_CONTEXT)),
                options,
                requireInt(semantic, "logicalHeight", DIMENSION_TYPE_CONTEXT),
                requireInt(semantic, "height", DIMENSION_TYPE_CONTEXT),
                requireInt(semantic, "minY", DIMENSION_TYPE_CONTEXT)
        );
    }
}
