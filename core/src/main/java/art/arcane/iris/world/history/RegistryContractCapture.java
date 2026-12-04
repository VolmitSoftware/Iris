package art.arcane.iris.world.history;

import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.iris.generation.biome.IrisBiomeCustom;
import art.arcane.iris.generation.terrain.IrisDimension;
import art.arcane.iris.generation.terrain.IrisRegion;
import art.arcane.iris.pack.datapack.IDataFixer;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.pack.loading.ResourceLoader;
import art.arcane.iris.spi.PlatformGenerationRegistry;
import art.arcane.iris.spi.PlatformRegistries;
import art.arcane.iris.structure.nativegen.IrisNativeStructure;
import art.arcane.iris.structure.placement.IrisStructurePlacement;
import art.arcane.iris.world.history.GenerationRegistryContract.GeneratedSource;
import art.arcane.iris.world.history.GenerationRegistryContract.PhysicalResourceKey;
import art.arcane.iris.world.history.GenerationRegistryContractFactory.CustomBiomeAliasPolicy;
import art.arcane.iris.world.history.GenerationRegistryContractFactory.CustomBiomeDefinition;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Pattern;

import static art.arcane.iris.world.history.GenerationRegistryContractFactory.BIOME_REGISTRY;
import static art.arcane.iris.world.history.GenerationRegistryContractFactory.BLOCK_REGISTRY;
import static art.arcane.iris.world.history.GenerationRegistryContractFactory.CUSTOM_BIOME_EFFECTIVE_SOURCE_SCHEMA;
import static art.arcane.iris.world.history.GenerationRegistryContractFactory.DIMENSION_TYPE_EFFECTIVE_SOURCE_SCHEMA;
import static art.arcane.iris.world.history.GenerationRegistryContractFactory.DIMENSION_TYPE_REGISTRY;
import static art.arcane.iris.world.history.GenerationRegistryContractFactory.ENTITY_TYPE_REGISTRY;
import static art.arcane.iris.world.history.GenerationRegistryContractFactory.STRUCTURE_REGISTRY;
import static art.arcane.iris.world.history.RegistryArguments.requireText;
import static art.arcane.iris.world.history.RegistryDefinitions.key;

/**
 * Captures the registry contract of one pack: the dimension types and custom biomes it generates, and the platform
 * biomes, structures, blocks and entities it references. Definitions keep insertion order; fingerprints are sorted.
 */
final class RegistryContractCapture {
    private static final String DEFAULT_NAMESPACE = "minecraft:";
    private static final Pattern BIOME_TAG = Pattern.compile("[a-z0-9_.-]+:[a-z0-9/._-]+");

    private final IrisData data;
    private final IDataFixer fixer;
    private final PlatformGenerationRegistry registry;
    private final CustomBiomeAliasPolicy aliasPolicy;
    private final String packName;
    private final Map<PhysicalResourceKey, PlatformGenerationRegistry.Definition> definitions = new LinkedHashMap<>();
    private final Map<PhysicalResourceKey, GeneratedSource> generatedSources = new LinkedHashMap<>();
    private final Map<String, Set<String>> biomeTags = new TreeMap<>();

    RegistryContractCapture(
            IrisData data,
            IDataFixer fixer,
            PlatformGenerationRegistry registry,
            CustomBiomeAliasPolicy aliasPolicy
    ) {
        this.data = data;
        this.fixer = fixer;
        this.registry = registry;
        this.aliasPolicy = aliasPolicy;
        this.packName = data.getDataFolder().getName();
    }

    GenerationRegistryContract capture(
            IrisDimension owner,
            PlatformRegistries registries,
            Path packRoot,
            String packFingerprint
    ) throws IOException {
        List<IrisBiome> reachableBiomes = new ArrayList<>(owner.getReachableBiomes(() -> data));
        for (IrisDimension registryDimension : registryDimensions(owner)) {
            boolean isOwner = registryDimension == owner;
            addDimension(registryDimension, isOwner, isOwner ? reachableBiomes : List.of());
        }
        addNativeStructures(owner, reachableBiomes);
        PackPlatformReferences referenced = PackPlatformReferences.scan(packRoot, registries);
        addPlatformDefinitions(BLOCK_REGISTRY, referenced.blockKeys());
        addPlatformDefinitions(ENTITY_TYPE_REGISTRY, referenced.entityKeys());
        GenerationRegistryContract captured = contract().withBiomeTags(biomeTags);
        requireUnchangedPack(packRoot, packFingerprint);
        return captured;
    }

    private List<IrisDimension> registryDimensions(IrisDimension owner) throws IOException {
        ResourceLoader<IrisDimension> loader = data.getDimensionLoader();
        String[] possibleKeys = loader.getPossibleKeys();
        if (possibleKeys == null || possibleKeys.length == 0) {
            throw new IOException("Iris pack has no dimension definitions: " + data.getDataFolder());
        }
        String ownerKey = requireText(owner.getLoadKey(), "Dimension load key");
        List<IrisDimension> dimensions = new ArrayList<>(possibleKeys.length);
        boolean foundOwner = false;
        for (String possibleKey : possibleKeys) {
            boolean isOwner = ownerKey.equals(possibleKey);
            foundOwner |= isOwner;
            IrisDimension dimension = isOwner ? owner : loader.load(possibleKey);
            if (dimension == null) {
                throw new IOException("Unable to load Iris dimension '" + possibleKey + "' from " + data.getDataFolder());
            }
            dimensions.add(dimension);
        }
        if (!foundOwner) {
            throw new IOException("Iris pack does not contain its generation dimension '" + ownerKey + "'.");
        }
        return dimensions;
    }

    /** Every dimension in the pack contributes its generated definitions; only the owner references platform ones. */
    private void addDimension(IrisDimension dimension, boolean isOwner, List<IrisBiome> referencedBiomes)
            throws IOException {
        String dimensionKey = requireText(dimension.getLoadKey(), "Dimension load key");
        if (!dimension.borrowsDimensionType(registry)) {
            addGeneratedDimensionType(dimension, dimensionKey);
        } else if (isOwner) {
            addPlatformDefinitions(
                    DIMENSION_TYPE_REGISTRY,
                    List.of(dimension.dimensionTypeResourceKey(registry, packName))
            );
        }
        List<IrisBiome> registryBiomes = new ArrayList<>(dimension.getAllBiomes(() -> data));
        registryBiomes.addAll(referencedBiomes);
        new DimensionBiomes(dimension, dimensionKey).add(registryBiomes, referencedBiomes);
    }

    private void addGeneratedDimensionType(IrisDimension dimension, String dimensionKey) throws IOException {
        String resourceKey = registry.dimensionTypeResourceKey(
                packName,
                dimensionKey,
                dimension.getDimensionTypeKey()
        );
        PlatformGenerationRegistry.Definition canonicalDefinition = registry.canonicalDefinition(
                DIMENSION_TYPE_REGISTRY,
                resourceKey,
                dimension.getDimensionType().toJson(fixer)
        );
        RegistryDefinitions.requireCanonicalJson(canonicalDefinition, "canonical dimension type definition");
        putGeneratedDefinition(
                key(DIMENSION_TYPE_REGISTRY, resourceKey),
                DIMENSION_TYPE_EFFECTIVE_SOURCE_SCHEMA,
                GenerationEpochContractFactory.fingerprintDimensionType(dimension.getDimensionType()),
                GenerationEpochContractFactory.dimensionTypeSemanticJson(dimension.getDimensionType()),
                canonicalDefinition
        );
    }

    private void addNativeStructures(IrisDimension dimension, List<IrisBiome> biomes) throws IOException {
        TreeSet<String> structureKeys = new TreeSet<>();
        collectNativeStructures(structureKeys, dimension.getStructures());
        for (IrisRegion region : dimension.getAllRegions(() -> data)) {
            if (region != null) {
                collectNativeStructures(structureKeys, region.getStructures());
            }
        }
        for (IrisBiome biome : biomes) {
            if (biome != null) {
                collectNativeStructures(structureKeys, biome.getStructures());
            }
        }
        addPlatformDefinitions(STRUCTURE_REGISTRY, structureKeys);
    }

    private static void collectNativeStructures(Set<String> keys, List<IrisStructurePlacement> placements) {
        if (placements == null) {
            return;
        }
        for (IrisStructurePlacement placement : placements) {
            if (placement == null || placement.getNativeStructures() == null) {
                continue;
            }
            for (IrisNativeStructure structure : placement.getNativeStructures()) {
                if (structure != null) {
                    addResourceKey(keys, structure.getStructure());
                }
            }
        }
    }

    private void addPlatformDefinitions(String registryKey, Collection<String> resourceKeys) throws IOException {
        TreeSet<String> sorted = new TreeSet<>(resourceKeys);
        for (String resourceKey : sorted) {
            PhysicalResourceKey physicalKey = key(registryKey, resourceKey);
            if (definitions.containsKey(physicalKey)) {
                continue;
            }
            putDefinition(physicalKey, RegistryDefinitions.require(registry, physicalKey));
        }
    }

    private void putDefinition(PhysicalResourceKey key, PlatformGenerationRegistry.Definition definition)
            throws IOException {
        PlatformGenerationRegistry.Definition previous = definitions.putIfAbsent(key, definition);
        if (previous == null || previous.equals(definition)) {
            return;
        }
        throw new IOException("Generation pack defines conflicting registry resources for "
                + key.registryKey() + " / " + key.resourceKey() + ".");
    }

    private void putGeneratedDefinition(
            PhysicalResourceKey key,
            String sourceSchema,
            String semanticFingerprint,
            String semanticJson,
            PlatformGenerationRegistry.Definition definition
    ) throws IOException {
        String rendererIdentity = GeneratedRegistrySources.rendererIdentity(fixer);
        RegistryDefinitions.requireCanonicalJson(definition, "generated registry definition");
        putDefinition(key, definition);
        GeneratedSource source = new GeneratedSource(
                sourceSchema,
                semanticFingerprint,
                semanticJson,
                rendererIdentity,
                RegistryFingerprints.definition(key, definition, RegistryFingerprints.GENERATED_RUNTIME_IDENTITY),
                definition.value()
        );
        GeneratedSource previousSource = generatedSources.putIfAbsent(key, source);
        if (previousSource != null && !previousSource.equals(source)) {
            throw new IOException("Generation pack defines conflicting generated registry sources for "
                    + key.registryKey() + " / " + key.resourceKey() + ".");
        }
    }

    private void putCustomBiomeDefinition(PhysicalResourceKey key, CustomBiomeDefinition generated)
            throws IOException {
        putGeneratedDefinition(
                key,
                CUSTOM_BIOME_EFFECTIVE_SOURCE_SCHEMA,
                generated.semanticFingerprint(),
                generated.semanticJson(),
                generated.definition()
        );
    }

    private GenerationRegistryContract contract() {
        TreeMap<PhysicalResourceKey, String> fingerprints = new TreeMap<>();
        for (Map.Entry<PhysicalResourceKey, PlatformGenerationRegistry.Definition> entry : definitions.entrySet()) {
            GeneratedSource generatedSource = generatedSources.get(entry.getKey());
            fingerprints.put(
                    entry.getKey(),
                    generatedSource == null
                            ? RegistryFingerprints.definition(entry.getKey(), entry.getValue(), registry.runtimeIdentity())
                            : RegistryFingerprints.generatedSemantic(entry.getKey(), generatedSource)
            );
        }
        return GenerationRegistryContract.fromDefinitionsAndGeneratedSources(fingerprints, generatedSources);
    }

    private static void requireUnchangedPack(Path packRoot, String packFingerprint) throws IOException {
        String actualPackFingerprint = GenerationPackFingerprint.compute(
                packRoot,
                GenerationPackFingerprint.CURRENT_VERSION
        );
        if (!packFingerprint.equals(actualPackFingerprint)) {
            throw new IOException("Iris generation registry capture rejected a changed pack.");
        }
    }

    private static String withDefaultNamespace(String value) {
        String normalized = value.trim().toLowerCase(Locale.ROOT);
        return normalized.contains(":") ? normalized : DEFAULT_NAMESPACE + normalized;
    }

    private static void addResourceKey(Set<String> keys, String value) {
        if (value == null || value.isBlank()) {
            return;
        }
        keys.add(withDefaultNamespace(value));
    }

    private static String lowerResourceKey(String first, String second) {
        return first.compareTo(second) <= 0 ? first : second;
    }

    private static CustomBiomeDefinition lowerResourceKey(CustomBiomeDefinition first, CustomBiomeDefinition second) {
        return first.physicalKey().resourceKey().compareTo(second.physicalKey().resourceKey()) <= 0 ? first : second;
    }

    /** The custom biomes of one dimension, and the platform biome keys its referenced biomes map to. */
    private final class DimensionBiomes {
        private final IrisDimension dimension;
        private final String dimensionKey;
        private final Map<String, String> customResourceKeys = new LinkedHashMap<>();
        private final Map<String, CustomBiomeDefinition> legacyDefinitions = new TreeMap<>();

        private DimensionBiomes(IrisDimension dimension, String dimensionKey) {
            this.dimension = dimension;
            this.dimensionKey = dimensionKey;
        }

        private void add(List<IrisBiome> biomes, List<IrisBiome> referencedBiomes) throws IOException {
            for (IrisBiome biome : biomes) {
                addCustomBiomes(biome);
            }
            addLegacyAliases();
            addReferencedPlatformBiomes(referencedBiomes);
        }

        private void addCustomBiomes(IrisBiome biome) throws IOException {
            if (biome == null) {
                return;
            }
            List<IrisBiomeCustom> customBiomes = biome.getCustomDerivitives();
            if (customBiomes == null) {
                return;
            }
            for (IrisBiomeCustom customBiome : customBiomes) {
                if (customBiome != null) {
                    addCustomBiome(biome, customBiome);
                }
            }
        }

        private void addCustomBiome(IrisBiome biome, IrisBiomeCustom customBiome) throws IOException {
            String customBiomeId = requireText(customBiome.getId(), "Custom biome ID");
            CustomBiomeDefinition generated = CustomBiomeIdentities.define(data, dimension, customBiome, fixer, registry);
            putCustomBiomeDefinition(generated.physicalKey(), generated);
            String resourceKey = generated.physicalKey().resourceKey();
            Set<String> tags = biomeTags.computeIfAbsent(resourceKey, ignored -> new TreeSet<>());
            for (String rawTag : customBiome.getEffectiveTags(biome.getVanillaDerivativeKey())) {
                addBiomeTag(tags, rawTag);
            }
            String logicalKey = dimensionKey.toLowerCase(Locale.ROOT) + ":" + customBiomeId.toLowerCase(Locale.ROOT);
            customResourceKeys.merge(logicalKey, resourceKey, RegistryContractCapture::lowerResourceKey);
            if (aliasPolicy == CustomBiomeAliasPolicy.RETAIN_LEGACY_ALIASES) {
                for (String alias : registry.legacyCustomBiomeResourceKeys(packName, dimensionKey, customBiomeId)) {
                    legacyDefinitions.merge(alias, generated, RegistryContractCapture::lowerResourceKey);
                }
            }
        }

        private void addLegacyAliases() throws IOException {
            for (Map.Entry<String, CustomBiomeDefinition> entry : legacyDefinitions.entrySet()) {
                CustomBiomeDefinition generated = entry.getValue();
                biomeTags.put(entry.getKey(), new TreeSet<>(biomeTags.get(generated.physicalKey().resourceKey())));
                putCustomBiomeDefinition(key(BIOME_REGISTRY, entry.getKey()), generated);
            }
        }

        private void addReferencedPlatformBiomes(List<IrisBiome> referencedBiomes) throws IOException {
            TreeSet<String> platformBiomeKeys = new TreeSet<>();
            for (IrisBiome biome : referencedBiomes) {
                if (biome == null) {
                    continue;
                }
                addMappedBiomeResourceKey(platformBiomeKeys, biome.getDerivativeKey());
                addMappedBiomeResourceKey(platformBiomeKeys, biome.getVanillaDerivativeKey());
                addMappedBiomeResourceKey(platformBiomeKeys, biome.getStructureDerivativeKey());
                addMappedBiomeResourceKeys(platformBiomeKeys, biome.getBiomeScatter());
                addMappedBiomeResourceKeys(platformBiomeKeys, biome.getBiomeSkyScatter());
            }
            addPlatformDefinitions(BIOME_REGISTRY, platformBiomeKeys);
        }

        private void addMappedBiomeResourceKeys(Set<String> keys, List<String> values) {
            if (values == null) {
                return;
            }
            for (String value : values) {
                addMappedBiomeResourceKey(keys, value);
            }
        }

        private void addMappedBiomeResourceKey(Set<String> keys, String value) {
            if (value == null || value.isBlank()) {
                return;
            }
            String normalized = withDefaultNamespace(value);
            keys.add(customResourceKeys.getOrDefault(normalized, normalized));
        }

        private static void addBiomeTag(Set<String> tags, String rawTag) {
            if (rawTag == null || rawTag.isBlank()) {
                return;
            }
            String tag = rawTag.trim().toLowerCase(Locale.ROOT);
            if (tag.indexOf(':') < 0) {
                tag = DEFAULT_NAMESPACE + tag;
            }
            if (BIOME_TAG.matcher(tag).matches()) {
                tags.add(tag);
            }
        }
    }
}
