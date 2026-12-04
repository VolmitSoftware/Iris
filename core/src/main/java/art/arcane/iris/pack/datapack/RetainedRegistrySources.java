package art.arcane.iris.pack.datapack;

import art.arcane.iris.world.history.GenerationRegistryContract;
import art.arcane.iris.world.history.GenerationRegistryContract.PhysicalResourceKey;
import art.arcane.iris.world.history.GenerationRegistryContractFactory;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

/**
 * Writes the registry sources and biome tags that world histories retain into every datapack root, so worlds
 * keep the registry entries they were generated with.
 */
final class RetainedRegistrySources {
    private RetainedRegistrySources() {
    }

    static void install(List<File> packRoots, Collection<File> datapackRoots, IDataFixer fixer,
                        CompilerPackHistories histories) throws IOException {
        Map<PhysicalResourceKey, String> sources = new TreeMap<>();
        Map<String, Set<String>> tags = new TreeMap<>();
        for (GenerationRegistryContract contract : histories.retainedContracts(packRoots)) {
            collectContract(contract, fixer, sources, tags);
        }
        for (File root : datapackRoots) {
            writeSources(root.toPath(), sources);
            for (Map.Entry<String, Set<String>> entry : tags.entrySet()) {
                writeRetainedBiomeTag(registryOutput(root.toPath(), "tags/worldgen/biome", entry.getKey()), entry.getValue());
            }
        }
    }

    /** The registry folder of a key, such as worldgen/biome for minecraft:worldgen/biome. */
    static String registryPath(PhysicalResourceKey key) {
        return key.registryKey().substring(key.registryKey().indexOf(':') + 1);
    }

    private static void collectContract(GenerationRegistryContract contract, IDataFixer fixer,
                                        Map<PhysicalResourceKey, String> sources, Map<String, Set<String>> tags)
            throws IOException {
        for (PhysicalResourceKey key : contract.generatedSources().keySet()) {
            String source = GenerationRegistryContractFactory.renderGeneratedSource(contract, key, fixer);
            String previous = sources.putIfAbsent(key, source);
            if (previous != null && !JsonParser.parseString(previous).equals(JsonParser.parseString(source))) {
                throw new IOException("Conflicting retained registry source for " + key);
            }
        }
        contract.biomeTags().forEach((biome, memberships) -> {
            for (String tag : memberships) {
                tags.computeIfAbsent(tag, ignored -> new TreeSet<>()).add(biome);
            }
        });
    }

    private static void writeSources(Path root, Map<PhysicalResourceKey, String> sources) throws IOException {
        for (Map.Entry<PhysicalResourceKey, String> entry : sources.entrySet()) {
            Path output = registryOutput(root, registryPath(entry.getKey()), entry.getKey().resourceKey());
            if (Files.exists(output)) {
                String previous = Files.readString(output, StandardCharsets.UTF_8);
                if (!JsonParser.parseString(previous).equals(JsonParser.parseString(entry.getValue()))) {
                    throw new IOException("Conflicting retained registry output at " + output);
                }
                continue;
            }
            Files.createDirectories(output.getParent());
            Files.writeString(output, entry.getValue(), StandardCharsets.UTF_8);
        }
    }

    private static void writeRetainedBiomeTag(Path output, Set<String> biomes) throws IOException {
        Set<String> merged = new TreeSet<>(biomes);
        if (Files.exists(output)) {
            JsonObject existing = JsonParser.parseString(Files.readString(output, StandardCharsets.UTF_8)).getAsJsonObject();
            for (JsonElement value : existing.getAsJsonArray("values")) {
                merged.add(value.getAsString());
            }
        }
        JsonArray values = new JsonArray();
        merged.forEach(values::add);
        JsonObject tag = new JsonObject();
        tag.addProperty("replace", false);
        tag.add("values", values);
        Files.createDirectories(output.getParent());
        Files.writeString(output, tag.toString(), StandardCharsets.UTF_8);
    }

    private static Path registryOutput(Path root, String registryPath, String resourceKey) throws IOException {
        int separator = resourceKey.indexOf(':');
        Path directory = root.toAbsolutePath().normalize().resolve("data")
                .resolve(resourceKey.substring(0, separator)).resolve(registryPath);
        Path output = directory.resolve(resourceKey.substring(separator + 1) + ".json").normalize();
        if (!output.startsWith(directory)) {
            throw new IOException("Unsafe retained registry resource key " + resourceKey);
        }
        return output;
    }
}
