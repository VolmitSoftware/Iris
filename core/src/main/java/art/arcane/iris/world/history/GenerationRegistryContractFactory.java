package art.arcane.iris.world.history;

import art.arcane.iris.generation.biome.IrisBiomeCustom;
import art.arcane.iris.generation.biome.IrisBiomeCustomSpawn;
import art.arcane.iris.generation.terrain.IrisDimension;
import art.arcane.iris.pack.datapack.DataVersion;
import art.arcane.iris.pack.datapack.IDataFixer;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.pack.validation.ContentGate;
import art.arcane.iris.spi.IrisPlatforms;
import art.arcane.iris.spi.PlatformGenerationRegistry;
import art.arcane.iris.spi.PlatformRegistries;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Collection;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.UnaryOperator;

import static art.arcane.iris.world.history.RegistryArguments.requireSha256;
import static art.arcane.iris.world.history.RegistryArguments.requireText;

public final class GenerationRegistryContractFactory {
    public static final String BIOME_REGISTRY = "minecraft:worldgen/biome";
    public static final String STRUCTURE_REGISTRY = "minecraft:worldgen/structure";
    public static final String DIMENSION_TYPE_REGISTRY = "minecraft:dimension_type";
    public static final String BLOCK_REGISTRY = "minecraft:block";
    public static final String ENTITY_TYPE_REGISTRY = "minecraft:entity_type";

    public static final String CUSTOM_BIOME_EFFECTIVE_SOURCE_SCHEMA =
            "iris-custom-biome-effective-v1";
    public static final String DIMENSION_TYPE_EFFECTIVE_SOURCE_SCHEMA =
            "iris-dimension-type-effective-v1";

    private GenerationRegistryContractFactory() {
    }

    public static GenerationRegistryContract create(
            IrisData data,
            IrisDimension dimension,
            String packFingerprint
    ) throws IOException {
        return create(data, dimension, packFingerprint, CustomBiomeAliasPolicy.CONTENT_ADDRESSED_ONLY);
    }

    public static GenerationRegistryContract create(
            IrisData data,
            IrisDimension dimension,
            String packFingerprint,
            CustomBiomeAliasPolicy aliasPolicy
    ) throws IOException {
        PlatformRegistries registries = Objects.requireNonNull(data, "data").getEnvironment().platform().get().registries();
        return create(
                data,
                dimension,
                packFingerprint,
                DataVersion.getRuntime().get(),
                registries,
                registries.generationRegistry(),
                aliasPolicy
        );
    }

    public static GenerationRegistryContract create(
            IrisData data,
            IrisDimension dimension,
            String packFingerprint,
            IDataFixer fixer,
            PlatformRegistries registries,
            PlatformGenerationRegistry generationRegistry
    ) throws IOException {
        return create(
                data,
                dimension,
                packFingerprint,
                fixer,
                registries,
                generationRegistry,
                CustomBiomeAliasPolicy.CONTENT_ADDRESSED_ONLY
        );
    }

    public static GenerationRegistryContract create(
            IrisData data,
            IrisDimension dimension,
            String packFingerprint,
            IDataFixer fixer,
            PlatformRegistries registries,
            PlatformGenerationRegistry generationRegistry,
            CustomBiomeAliasPolicy aliasPolicy
    ) throws IOException {
        IrisData requiredData = Objects.requireNonNull(data, "data");
        IrisDimension requiredDimension = Objects.requireNonNull(dimension, "dimension");
        String requiredPackFingerprint = requireSha256(packFingerprint, "Pack fingerprint");
        IDataFixer requiredFixer = Objects.requireNonNull(fixer, "fixer");
        PlatformRegistries requiredRegistries = Objects.requireNonNull(registries, "registries");
        PlatformGenerationRegistry requiredGenerationRegistry = Objects.requireNonNull(
                generationRegistry,
                "generationRegistry"
        );
        CustomBiomeAliasPolicy requiredAliasPolicy = Objects.requireNonNull(aliasPolicy, "aliasPolicy");
        RegistryArguments.requireRuntimeIdentity(requiredGenerationRegistry);
        Path packRoot = requiredData.getDataFolder().toPath().toAbsolutePath().normalize();
        return new RegistryContractCapture(requiredData, requiredFixer, requiredGenerationRegistry, requiredAliasPolicy)
                .capture(requiredDimension, requiredRegistries, packRoot, requiredPackFingerprint);
    }

    public static CustomBiomeDefinition customBiomeDefinition(
            IrisData data,
            IrisDimension dimension,
            IrisBiomeCustom customBiome
    ) {
        PlatformGenerationRegistry registry = Objects.requireNonNull(data, "data").getEnvironment().platform().get()
                .registries().generationRegistry();
        return customBiomeDefinition(
                data,
                dimension,
                customBiome,
                DataVersion.getRuntime().get(),
                registry
        );
    }

    public static CustomBiomeDefinition customBiomeDefinition(
            IrisData data,
            IrisDimension dimension,
            IrisBiomeCustom customBiome,
            IDataFixer fixer,
            PlatformGenerationRegistry registry
    ) {
        return CustomBiomeIdentities.define(data, dimension, customBiome, fixer, registry);
    }

    public static String customBiomeResourceKey(
            String dimensionKey,
            IrisBiomeCustom customBiome
    ) {
        return customBiomeResourceKey(dimensionKey, customBiome, (ContentGate) null);
    }

    public static String customBiomeResourceKey(
            String dimensionKey,
            IrisBiomeCustom customBiome,
            ContentGate contentGate
    ) {
        IrisBiomeCustom requiredBiome = Objects.requireNonNull(customBiome, "customBiome");
        return CustomBiomeIdentities.resourceKey(
                dimensionKey,
                requiredBiome,
                contentGate,
                PlatformGenerationRegistry::contentAddressedCustomBiomeResourceKey
        );
    }

    public static String customBiomeResourceKey(
            String dimensionKey,
            IrisBiomeCustom customBiome,
            PlatformGenerationRegistry registry
    ) {
        return customBiomeResourceKey(dimensionKey, customBiome, (ContentGate) null, registry);
    }

    public static String customBiomeResourceKey(
            String dimensionKey,
            IrisBiomeCustom customBiome,
            ContentGate contentGate,
            PlatformGenerationRegistry registry
    ) {
        IrisBiomeCustom requiredBiome = Objects.requireNonNull(customBiome, "customBiome");
        PlatformGenerationRegistry requiredRegistry = Objects.requireNonNull(registry, "registry");
        return CustomBiomeIdentities.resourceKey(
                dimensionKey,
                requiredBiome,
                contentGate,
                requiredRegistry::customBiomeResourceKey
        );
    }

    public static String fingerprintCustomBiomeIdentity(
            String authoredDefinitionFingerprint,
            String dimensionKey,
            String customBiomeId
    ) {
        return RegistryFingerprints.customBiomeIdentity(authoredDefinitionFingerprint, dimensionKey, customBiomeId);
    }

    public static String requireCustomBiomeResourceKey(
            GenerationRegistryContract contract,
            String dimensionKey,
            String customBiomeId
    ) throws IOException {
        return requireCustomBiomeResourceKey(
                contract,
                dimensionKey,
                customBiomeId,
                IrisPlatforms.get().registries().generationRegistry()
        );
    }

    public static String requireCustomBiomeResourceKey(
            GenerationRegistryContract contract,
            String dimensionKey,
            String customBiomeId,
            PlatformGenerationRegistry generationRegistry
    ) throws IOException {
        GenerationRegistryContract requiredContract = Objects.requireNonNull(contract, "contract");
        PlatformGenerationRegistry registry = Objects.requireNonNull(
                generationRegistry,
                "generationRegistry"
        );
        return CustomBiomeIdentities.requireRecordedResourceKey(requiredContract, dimensionKey, customBiomeId, registry);
    }

    public static String fingerprintCustomBiomeAuthoredDefinition(IrisBiomeCustom customBiome) {
        return fingerprintCustomBiomeEffectiveDefinition(customBiome, null);
    }

    public static String customBiomeAuthoredDefinitionJson(IrisBiomeCustom customBiome) {
        return customBiomeEffectiveSemanticJson(customBiome, null);
    }

    public static String fingerprintCustomBiomeEffectiveDefinition(
            IrisBiomeCustom customBiome,
            ContentGate contentGate
    ) {
        return fingerprintCustomBiomeAuthoredDefinition(
                customBiomeEffectiveSemanticJson(customBiome, contentGate)
        );
    }

    public static String customBiomeEffectiveSemanticJson(
            IrisBiomeCustom customBiome,
            ContentGate contentGate
    ) {
        return CustomBiomeSemantics.effectiveJson(customBiome, contentGate);
    }

    public static String fingerprintCustomBiomeAuthoredDefinition(String semanticJson) {
        return RegistryFingerprints.customBiomeAuthoredDefinition(semanticJson);
    }

    public static String fingerprintCustomBiomeDefinition(String sourceJson) {
        return RegistryFingerprints.customBiomeDefinition(sourceJson);
    }

    public static GenerationRegistryContract captureRequiredDefinitions(
            Collection<GenerationRegistryContract> requiredContracts
    ) throws IOException {
        return captureRequiredDefinitions(
                requiredContracts,
                DataVersion.getRuntime().get(),
                IrisPlatforms.get().registries().generationRegistry()
        );
    }

    public static GenerationRegistryContract captureRequiredDefinitions(
            Collection<GenerationRegistryContract> requiredContracts,
            PlatformGenerationRegistry generationRegistry
    ) throws IOException {
        return captureRequiredDefinitions(
                requiredContracts,
                DataVersion.getRuntime().get(),
                generationRegistry
        );
    }

    public static GenerationRegistryContract captureRequiredDefinitions(
            Collection<GenerationRegistryContract> requiredContracts,
            IDataFixer fixer,
            PlatformGenerationRegistry generationRegistry
    ) throws IOException {
        Collection<GenerationRegistryContract> required = Objects.requireNonNull(
                requiredContracts,
                "requiredContracts"
        );
        IDataFixer requiredFixer = Objects.requireNonNull(fixer, "fixer");
        PlatformGenerationRegistry registry = Objects.requireNonNull(generationRegistry, "generationRegistry");
        RegistryArguments.requireRuntimeIdentity(registry);
        return RetainedRegistryValidation.validate(required, requiredFixer, registry);
    }

    public static String renderGeneratedSource(
            GenerationRegistryContract contract,
            GenerationRegistryContract.PhysicalResourceKey key,
            IDataFixer fixer
    ) throws IOException {
        GenerationRegistryContract requiredContract = Objects.requireNonNull(contract, "contract");
        GenerationRegistryContract.PhysicalResourceKey requiredKey = Objects.requireNonNull(key, "key");
        IDataFixer requiredFixer = Objects.requireNonNull(fixer, "fixer");
        GenerationRegistryContract.GeneratedSource source = requiredContract.generatedSources().get(requiredKey);
        if (source == null) {
            throw new IOException("Historical generated registry source is missing for "
                    + requiredKey.registryKey() + " / " + requiredKey.resourceKey() + ".");
        }
        GeneratedRegistrySources.requireSemanticFingerprint(
                requiredKey,
                source,
                requiredContract.definitions().get(requiredKey)
        );
        return GeneratedRegistrySources.render(requiredKey, source, requiredFixer);
    }

    public static String fingerprintDefinition(
            GenerationRegistryContract.PhysicalResourceKey key,
            PlatformGenerationRegistry.Definition definition,
            String runtimeIdentity
    ) {
        return RegistryFingerprints.definition(key, definition, runtimeIdentity);
    }

    public static String fingerprintGeneratedSemantic(
            GenerationRegistryContract.PhysicalResourceKey key,
            GenerationRegistryContract.GeneratedSource source
    ) {
        return RegistryFingerprints.generatedSemantic(key, source);
    }

    public enum CustomBiomeAliasPolicy {
        CONTENT_ADDRESSED_ONLY,
        RETAIN_LEGACY_ALIASES
    }

    public static final class CustomBiomeResourceResolver {
        private final GenerationRegistryContract contract;
        private final UnaryOperator<String> resourceKeyFactory;
        private final Set<String> includedEntities;
        private final Map<String, Map<IrisBiomeCustom, String>> resolved = new LinkedHashMap<>();

        public CustomBiomeResourceResolver(
                GenerationRegistryContract contract,
                UnaryOperator<String> resourceKeyFactory
        ) {
            this.contract = Objects.requireNonNull(contract, "contract");
            this.resourceKeyFactory = Objects.requireNonNull(resourceKeyFactory, "resourceKeyFactory");
            Set<String> entities = new HashSet<>();
            for (Map.Entry<GenerationRegistryContract.PhysicalResourceKey, GenerationRegistryContract.GeneratedSource>
                    entry : contract.generatedSources().entrySet()) {
                if (!CustomBiomeIdentities.isCustomBiomeSource(entry.getKey(), entry.getValue())) {
                    continue;
                }
                IrisBiomeCustom frozenBiome = CustomBiomeSemantics.fromJson(entry.getKey(), entry.getValue().semanticJson());
                for (IrisBiomeCustomSpawn spawn : frozenBiome.getSpawns()) {
                    entities.add(spawn.getTypeKey());
                }
            }
            includedEntities = Set.copyOf(entities);
        }

        public synchronized String resolve(String dimensionKey, IrisBiomeCustom customBiome) throws IOException {
            String dimension = requireText(dimensionKey, "Dimension load key").toLowerCase(Locale.ROOT);
            IrisBiomeCustom requiredBiome = Objects.requireNonNull(customBiome, "customBiome");
            Map<IrisBiomeCustom, String> dimensionKeys = resolved.computeIfAbsent(
                    dimension,
                    ignored -> new IdentityHashMap<>()
            );
            String existing = dimensionKeys.get(requiredBiome);
            if (existing != null) {
                return existing;
            }
            String semanticFingerprint = RegistryFingerprints.customBiomeAuthoredDefinition(
                    CustomBiomeSemantics.toJson(requiredBiome, includedEntities::contains)
            );
            String resourceKey = resourceKeyFactory.apply(RegistryFingerprints.customBiomeIdentity(
                    semanticFingerprint,
                    dimension,
                    requiredBiome.getId()
            ));
            GenerationRegistryContract.PhysicalResourceKey physicalKey = RegistryDefinitions.key(BIOME_REGISTRY, resourceKey);
            GenerationRegistryContract.GeneratedSource source = contract.generatedSources().get(physicalKey);
            if (source == null || !semanticFingerprint.equals(source.semanticSha256())) {
                throw new IOException("Historical generation registry contract has no exact custom biome definition for "
                        + dimension + ":" + requiredBiome.getId() + ".");
            }
            GeneratedRegistrySources.requireSemanticFingerprint(
                    physicalKey,
                    source,
                    contract.definitions().get(physicalKey)
            );
            CustomBiomeIdentities.registerClientName(dimension, requiredBiome.getId(), resourceKey);
            dimensionKeys.put(requiredBiome, resourceKey);
            return resourceKey;
        }
    }

    public record CustomBiomeDefinition(
            GenerationRegistryContract.PhysicalResourceKey physicalKey,
            String identityFingerprint,
            String semanticFingerprint,
            String semanticJson,
            String contentFingerprint,
            String sourceJson,
            PlatformGenerationRegistry.Definition definition
    ) {
        public CustomBiomeDefinition {
            physicalKey = Objects.requireNonNull(physicalKey, "physicalKey");
            if (!BIOME_REGISTRY.equals(physicalKey.registryKey())) {
                throw new IllegalArgumentException("Custom biome definition must use the biome registry.");
            }
            identityFingerprint = requireSha256(
                    identityFingerprint,
                    "Custom biome identity fingerprint"
            );
            semanticFingerprint = requireSha256(
                    semanticFingerprint,
                    "Custom biome semantic fingerprint"
            );
            semanticJson = requireText(semanticJson, "Custom biome semantic JSON");
            contentFingerprint = requireSha256(contentFingerprint, "Custom biome content fingerprint");
            sourceJson = requireText(sourceJson, "Custom biome source JSON");
            definition = Objects.requireNonNull(definition, "definition");
        }
    }
}
