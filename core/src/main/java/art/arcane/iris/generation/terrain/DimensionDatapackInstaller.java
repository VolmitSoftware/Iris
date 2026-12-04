package art.arcane.iris.generation.terrain;

import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.iris.generation.biome.IrisBiomeCustom;
import art.arcane.iris.generation.biome.IrisCustomBiomeAliasResolver;
import art.arcane.iris.generation.block.DataProvider;
import art.arcane.iris.pack.datapack.DataVersion;
import art.arcane.iris.pack.datapack.IDataFixer;
import art.arcane.iris.pack.datapack.IrisDatapackCompiler.DimensionHeight;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.pack.validation.ContentGate;
import art.arcane.iris.spi.IrisLogging;
import art.arcane.iris.world.history.GenerationRegistryContractFactory;
import art.arcane.volmlib.util.collection.KList;
import art.arcane.volmlib.util.collection.KMap;
import art.arcane.volmlib.util.collection.KSet;
import art.arcane.volmlib.util.io.IO;
import art.arcane.volmlib.util.json.JSONArray;
import art.arcane.volmlib.util.json.JSONObject;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Pattern;

/** Writes a dimension's custom biomes, biome tags and dimension types into datapack roots. */
public final class DimensionDatapackInstaller {
    private static final Pattern RESOURCE_KEY_PATTERN = Pattern.compile("[a-z0-9_.-]+:[a-z0-9/._-]+");

    private DimensionDatapackInstaller() {
    }

    public static void installBiomes(
            IrisDimension dimension,
            IDataFixer fixer,
            DataProvider data,
            KList<File> datapackRoots,
            KSet<String> biomes,
            IrisCustomBiomeAliasResolver aliasResolver
    ) throws IOException {
        // Tag membership is accumulated in memory and flushed once per tag at the end of the walk. Writing a
        // tag file per (biome, tag) pair made staging quadratic: every write re-read, re-parsed and re-emitted
        // a file that grows with every biome added to that tag.
        KMap<String, KSet<String>> tagMembership = new KMap<>();
        IrisData packData = Objects.requireNonNull(data.getData(), "Iris biome datapack data");

        for (IrisBiome irisBiome : dimension.getAllBiomes(data)) {
            if (!irisBiome.isCustom()) {
                continue;
            }

            // Tag membership is inherited from the biome's vanilla derivative so that #minecraft:is_overworld
            // style selectors (vanilla's own, and every mod that writes them) hit Iris custom biomes. The
            // features and carvers arrays in the emitted biome JSON stay empty: native feature passthrough
            // comes from the chunk generator's generation-settings getter, not from the datapack.
            String derivativeKey = irisBiome.getVanillaDerivativeKey();

            ContentGate contentGate = packData.getContentGate();

            for (IrisBiomeCustom customBiome : irisBiome.getCustomDerivitives()) {
                String json = customBiome.generateJson(fixer, contentGate);
                String currentPhysicalKey = GenerationRegistryContractFactory.customBiomeResourceKey(
                        dimension.getLoadKey(),
                        customBiome,
                        contentGate
                );
                String physicalKey = aliasResolver.physicalResourceKey(
                        dimension,
                        irisBiome,
                        customBiome,
                        currentPhysicalKey
                );
                String logicalKey = dimension.getLoadKey().toLowerCase(Locale.ROOT)
                        + ":" + customBiome.getId().toLowerCase(Locale.ROOT);

                synchronized (biomes) {
                    biomes.add(physicalKey);
                }

                LinkedHashSet<String> resourceKeys = new LinkedHashSet<>();
                resourceKeys.add(physicalKey);
                Collection<String> aliases = aliasResolver.aliases(dimension, irisBiome, customBiome, physicalKey);
                if (aliases == null) {
                    throw new IOException("Custom biome alias resolver returned null for '" + logicalKey + "'.");
                }
                if (!aliases.isEmpty()
                        && physicalKey.equals(packData.customBiomeResourceKey(dimension, customBiome.getId()))) {
                    resourceKeys.addAll(aliases);
                }
                for (String resourceKey : resourceKeys) {
                    String normalizedKey = normalizeResourceKey(resourceKey);
                    if (normalizedKey == null) {
                        throw new IOException("Invalid custom biome resource key '" + resourceKey + "'.");
                    }
                    String emittedJson = aliasResolver.generatedSource(
                            GenerationRegistryContractFactory.BIOME_REGISTRY,
                            normalizedKey,
                            json,
                            fixer
                    );
                    for (File datapackRoot : datapackRoots) {
                        writeCustomBiomeDefinition(datapackRoot.toPath(), normalizedKey, emittedJson);
                    }
                    collectBiomeTags(
                            tagMembership,
                            normalizedKey,
                            customBiome.getEffectiveTags(derivativeKey)
                    );
                }
            }
        }

        for (File datapackRoot : datapackRoots) {
            installBiomeTags(datapackRoot, tagMembership);
        }
    }

    private static void writeCustomBiomeDefinition(
            Path datapackRoot,
            String resourceKey,
            String json
    ) throws IOException {
        int separator = resourceKey.indexOf(':');
        String namespace = resourceKey.substring(0, separator);
        String path = resourceKey.substring(separator + 1);
        Path biomeRoot = datapackRoot.resolve("data")
                .resolve(namespace)
                .resolve("worldgen")
                .resolve("biome")
                .toAbsolutePath()
                .normalize();
        Path output = biomeRoot.resolve(path + ".json").normalize();
        if (!output.startsWith(biomeRoot)) {
            throw new IOException("Unsafe custom biome resource key '" + resourceKey + "'.");
        }
        if (Files.isRegularFile(output)) {
            String existing = Files.readString(output, StandardCharsets.UTF_8);
            String existingFingerprint = GenerationRegistryContractFactory
                    .fingerprintCustomBiomeDefinition(existing);
            String candidateFingerprint = GenerationRegistryContractFactory
                    .fingerprintCustomBiomeDefinition(json);
            if (!existingFingerprint.equals(candidateFingerprint)) {
                throw new IOException("Conflicting custom biome output for '" + resourceKey + "'.");
            }
            return;
        }
        IrisLogging.debug("    Installing Data Pack Biome: " + output);
        writeAtomic(output, json);
    }

    public static void clearGeneratedBiomeTags(KList<File> datapackRoots) {
        for (File datapackRoot : datapackRoots) {
            File dataFolder = new File(datapackRoot, "data");
            File[] namespaces = dataFolder.listFiles(File::isDirectory);
            if (namespaces == null) {
                continue;
            }
            for (File namespace : namespaces) {
                IO.delete(new File(namespace, "tags/worldgen/biome"));
            }
        }
    }

    /**
     * Accumulates one biome's tag membership into the tag-to-biomes map. Normalization and rejection happen
     * here so a malformed author tag is reported once, against the biome that declared it.
     */
    static void collectBiomeTags(KMap<String, KSet<String>> tagMembership, String biomeKey, KList<String> tags) {
        if (tags == null || tags.isEmpty()) {
            return;
        }
        for (String rawTag : tags) {
            String tag = normalizeResourceKey(rawTag);
            if (tag == null) {
                IrisLogging.error("Invalid custom biome tag '" + rawTag + "' for " + biomeKey);
                continue;
            }
            tagMembership.computeIfAbsent(tag, ignored -> new KSet<>()).add(biomeKey);
        }
    }

    /**
     * Writes every accumulated tag exactly once into one datapack root, merging with whatever a previous
     * dimension or pack already wrote to the same file.
     */
    static void installBiomeTags(File datapackRoot, KMap<String, KSet<String>> tagMembership) throws IOException {
        if (tagMembership == null || tagMembership.isEmpty()) {
            return;
        }
        for (Map.Entry<String, KSet<String>> entry : tagMembership.entrySet()) {
            String tag = entry.getKey();
            int separator = tag.indexOf(':');
            String namespace = tag.substring(0, separator);
            String path = tag.substring(separator + 1);
            Path tagRoot = new File(datapackRoot, "data/" + namespace + "/tags/worldgen/biome").toPath()
                    .toAbsolutePath().normalize();
            Path output = tagRoot.resolve(path + ".json").normalize();
            if (!output.startsWith(tagRoot)) {
                IrisLogging.error("Unsafe custom biome tag '" + tag + "' for " + entry.getValue());
                continue;
            }
            writeBiomeTag(output, entry.getValue());
        }
    }

    private static String normalizeResourceKey(String key) {
        if (key == null || key.isBlank()) {
            return null;
        }
        String normalized = key.trim().toLowerCase(Locale.ROOT);
        if (normalized.indexOf(':') < 0) {
            normalized = "minecraft:" + normalized;
        }
        return RESOURCE_KEY_PATTERN.matcher(normalized).matches() ? normalized : null;
    }

    static void writeBiomeTag(Path output, Set<String> biomeKeys) throws IOException {
        if (biomeKeys == null || biomeKeys.isEmpty()) {
            return;
        }
        synchronized (DimensionDatapackInstaller.class) {
            Set<String> values = new TreeSet<>();
            if (Files.isRegularFile(output)) {
                JSONObject existing = new JSONObject(Files.readString(output, StandardCharsets.UTF_8));
                JSONArray existingValues = existing.optJSONArray("values");
                if (existingValues != null) {
                    for (int index = 0; index < existingValues.length(); index++) {
                        String value = existingValues.optString(index, null);
                        if (value != null && !value.isBlank()) {
                            values.add(value);
                        }
                    }
                }
            }
            values.addAll(biomeKeys);

            JSONArray outputValues = new JSONArray();
            for (String value : values) {
                outputValues.put(value);
            }
            JSONObject tag = new JSONObject();
            tag.put("replace", false);
            tag.put("values", outputValues);
            writeAtomic(output, tag.toString(4));
        }
    }

    private static void writeAtomic(Path output, String content) throws IOException {
        Files.createDirectories(output.getParent());
        Path temporary = Files.createTempFile(output.getParent(), output.getFileName().toString(), ".tmp");
        try {
            Files.writeString(temporary, content, StandardCharsets.UTF_8);
            try {
                Files.move(temporary, output, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(temporary, output, StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(temporary);
        }
    }

    public static void installDimensionType(
            IrisDimension dimension,
            IDataFixer fixer,
            KList<File> datapackRoots,
            IrisCustomBiomeAliasResolver sourceResolver
    ) throws IOException {
        IrisDimensionType type = dimension.getDimensionType();
        String dimensionTypeKey = dimension.getDimensionTypeKey();
        String resourceKey = "iris:" + dimensionTypeKey;
        String json = Objects.requireNonNull(sourceResolver, "sourceResolver").generatedSource(
                GenerationRegistryContractFactory.DIMENSION_TYPE_REGISTRY,
                resourceKey,
                type.toJson(fixer),
                fixer
        );

        IrisLogging.debug("    Installing Data Pack Dimension Type: \"" + resourceKey + '"');
        for (File datapackRoot : datapackRoots) {
            File output = new File(datapackRoot, "data/iris/dimension_type/" + dimensionTypeKey + ".json");
            output.getParentFile().mkdirs();
            IO.writeAll(output, json);
        }
    }

    public static void writeShared(
            KList<File> datapackRoots,
            DimensionHeight height,
            boolean adjustVanillaHeight
    ) throws IOException {
        IrisLogging.debug("    Installing Data Pack Vanilla Dimension Types");
        String[] jsonStrings = height.jsonStrings();
        for (File datapackRoot : datapackRoots) {
            write(datapackRoot, "overworld", jsonStrings[0], adjustVanillaHeight);
            write(datapackRoot, "the_nether", jsonStrings[1], adjustVanillaHeight);
            write(datapackRoot, "the_end", jsonStrings[2], adjustVanillaHeight);
        }

        // Ranged formats spanning every supported runtime (26.1.2 = 101, 26.2 = 107). The bootstrap
        // provisioner stages this datapack before the server (and INMS) exists, so the runtime
        // version cannot be resolved there; a range keeps the emitted bytes identical on both
        // install paths and both Paper versions parse ranged min_format/max_format.
        int minFormat = DataVersion.minSupportedPackFormat();
        int maxFormat = DataVersion.getLatest().getPackFormat();
        String raw = """
                        {
                            "pack": {
                                "description": "Iris Data Pack. This pack contains all installed Iris Packs' resources.",
                                "pack_format": %d,
                                "supported_formats": [%d, %d],
                                "min_format": %d,
                                "max_format": %d
                            }
                        }
                        """.formatted(maxFormat, minFormat, maxFormat, minFormat, maxFormat);

        for (File datapackRoot : datapackRoots) {
            File mcm = new File(datapackRoot, "pack.mcmeta");
            IO.writeAll(mcm, raw);
            IrisLogging.debug("    Installing Data Pack MCMeta: " + mcm.getPath());
        }
    }

    private static void write(File datapackRoot, String type, String json, boolean adjustVanillaHeight) throws IOException {
        if (json == null) {
            return;
        }
        File dimTypeVanilla = new File(datapackRoot, "data/minecraft/dimension_type/" + type + ".json");

        if (adjustVanillaHeight || dimTypeVanilla.exists()) {
            dimTypeVanilla.getParentFile().mkdirs();
            IO.writeAll(dimTypeVanilla, json);
        }
    }
}
