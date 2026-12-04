package art.arcane.iris.pack.datapack;

import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.iris.generation.biome.IrisBiomeCustom;
import art.arcane.iris.generation.terrain.IrisDimension;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.pack.validation.ContentGate;
import art.arcane.iris.world.history.GenerationRegistryContract;
import art.arcane.iris.world.history.GenerationRegistryContract.PhysicalResourceKey;
import art.arcane.iris.world.history.GenerationRegistryContractFactory;

import java.io.File;
import java.io.IOException;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Pattern;

/**
 * The registry entries a compile must provide, each with the fingerprint of its content: dimension types,
 * custom biomes under every name they are known by, and biome tags. Two sources for one entry must agree.
 */
final class CompilerRegistryRequirements {
    private static final Pattern REGISTRY_KEY_PATTERN = Pattern.compile("[a-z0-9_.-]+:[a-z0-9/._-]+");

    private final IDataFixer fixer;
    private final Map<String, String> requirements = new LinkedHashMap<>();
    private final Map<String, Set<String>> biomeTags = new TreeMap<>();

    private CompilerRegistryRequirements(IDataFixer fixer) {
        this.fixer = fixer;
    }

    static Map<String, String> forPacks(List<File> packRoots, IDataFixer fixer) throws IOException {
        CompilerRegistryRequirements collected = new CompilerRegistryRequirements(fixer);
        CompilerPackHistories histories = new CompilerPackHistories();
        histories.forEachDimensionPack(packRoots, (packRoot, data, aliasContext) -> {
            for (IrisDimension dimension : CompilerLoadedPack.load(data).dimensions()) {
                collected.collect(dimension, aliasContext);
            }
        });
        for (GenerationRegistryContract contract : histories.retainedContracts(packRoots)) {
            collected.collectRetained(contract);
        }
        return collected.finish();
    }

    static Map<String, String> forDimension(IrisDimension dimension, IDataFixer fixer) throws IOException {
        CompilerRegistryRequirements collected = new CompilerRegistryRequirements(fixer);
        BiomeAliasContext aliasContext = BiomeAliasContext.contentAddressedOnly();
        collected.collect(dimension, aliasContext);
        collected.collectDimensionStack(dimension, aliasContext);
        return collected.finish();
    }

    private void collectRetained(GenerationRegistryContract contract) throws IOException {
        for (PhysicalResourceKey key : contract.generatedSources().keySet()) {
            put(RetainedRegistrySources.registryPath(key) + "/" + key.resourceKey(),
                    CompilerDigest.fingerprintContent(
                            GenerationRegistryContractFactory.renderGeneratedSource(contract, key, fixer)));
        }
        contract.biomeTags().forEach((biome, tags) ->
                biomeTags.computeIfAbsent(biome, ignored -> new TreeSet<>()).addAll(tags));
    }

    private Map<String, String> finish() throws IOException {
        for (Map.Entry<String, Set<String>> entry : biomeTags.entrySet()) {
            put("worldgen/biome_tags/" + entry.getKey(),
                    CompilerDigest.fingerprintContent(String.join("\n", entry.getValue())));
        }
        return Map.copyOf(requirements);
    }

    private void collectDimensionStack(IrisDimension hostDimension, BiomeAliasContext aliasContext)
            throws IOException {
        if (!hostDimension.hasDimensionStack()) {
            return;
        }
        IrisData data = hostDimension.getLoader();
        if (data == null) {
            throw new IOException("Dimension stack host '" + hostDimension.getLoadKey()
                    + "' has no pack loader");
        }
        LinkedHashSet<String> visited = new LinkedHashSet<>();
        visited.add(hostDimension.getLoadKey());
        for (String dimensionKey : hostDimension.getDimensionStack().getDimensions()) {
            if (dimensionKey == null || dimensionKey.isBlank() || !visited.add(dimensionKey)) {
                continue;
            }
            IrisDimension sourceDimension = data.getDimensionLoader().load(dimensionKey);
            if (sourceDimension == null) {
                throw new IOException("Dimension stack host '" + hostDimension.getLoadKey()
                        + "' references missing dimension '" + dimensionKey + "'");
            }
            collect(sourceDimension, aliasContext);
        }
    }

    private void collect(IrisDimension dimension, BiomeAliasContext aliasContext) throws IOException {
        String dimensionTypeResourceKey = "iris:" + dimension.getDimensionTypeKey();
        String dimensionTypeSource = aliasContext.generatedSource(
                GenerationRegistryContractFactory.DIMENSION_TYPE_REGISTRY,
                dimensionTypeResourceKey,
                dimension.getDimensionType().toJson(fixer),
                fixer
        );
        put("dimension_type/" + dimensionTypeResourceKey, CompilerDigest.fingerprintContent(dimensionTypeSource));
        ContentGate contentGate = dimension.getLoader() == null ? null : dimension.getLoader().getContentGate();
        for (IrisBiome biome : dimension.getAllBiomes(dimension::getLoader)) {
            if (biome == null || !biome.isCustom()) {
                continue;
            }
            String derivativeKey = biome.getVanillaDerivativeKey();
            for (IrisBiomeCustom customBiome : biome.getCustomDerivitives()) {
                if (customBiome != null) {
                    collectCustomBiome(dimension, biome, derivativeKey, customBiome, contentGate, aliasContext);
                }
            }
        }
    }

    /** Requires the custom biome under its physical key, and under its legacy aliases where they still apply. */
    private void collectCustomBiome(IrisDimension dimension, IrisBiome biome, String derivativeKey,
                                    IrisBiomeCustom customBiome, ContentGate contentGate,
                                    BiomeAliasContext aliasContext) throws IOException {
        String json = customBiome.generateJson(fixer, contentGate);
        String currentPhysicalKey = GenerationRegistryContractFactory.customBiomeResourceKey(
                dimension.getLoadKey(),
                customBiome,
                contentGate
        );
        String physicalKey = aliasContext.physicalResourceKey(dimension, biome, customBiome, currentPhysicalKey);
        LinkedHashSet<String> resourceKeys = new LinkedHashSet<>();
        resourceKeys.add(physicalKey);
        Collection<String> aliases = aliasContext.aliases(dimension, biome, customBiome, physicalKey);
        if (!aliases.isEmpty() && physicalKey.equals(dimension.getLoader()
                .customBiomeResourceKey(dimension, customBiome.getId()))) {
            resourceKeys.addAll(aliases);
        }
        TreeSet<String> tags = new TreeSet<>();
        for (String tag : customBiome.getEffectiveTags(derivativeKey)) {
            String normalizedTag = normalizeRegistryKey(tag);
            if (normalizedTag != null) {
                tags.add(normalizedTag);
            }
        }
        for (String resourceKey : resourceKeys) {
            String emittedJson = aliasContext.generatedSource(
                    GenerationRegistryContractFactory.BIOME_REGISTRY,
                    resourceKey,
                    json,
                    fixer
            );
            put("worldgen/biome/" + resourceKey, CompilerDigest.fingerprintContent(emittedJson));
            biomeTags.computeIfAbsent(resourceKey, ignored -> new TreeSet<>()).addAll(tags);
        }
    }

    private void put(String resourceKey, String contentFingerprint) throws IOException {
        String previous = requirements.putIfAbsent(resourceKey, contentFingerprint);
        if (previous != null && !previous.equals(contentFingerprint)) {
            throw new IOException("Conflicting Iris datapack registry resource '" + resourceKey + "'.");
        }
    }

    private static String normalizeRegistryKey(String key) {
        if (key == null || key.isBlank()) {
            return null;
        }
        String normalized = key.trim().toLowerCase(Locale.ROOT);
        if (normalized.indexOf(':') < 0) {
            normalized = "minecraft:" + normalized;
        }
        return REGISTRY_KEY_PATTERN.matcher(normalized).matches() ? normalized : null;
    }
}
