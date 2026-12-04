package art.arcane.iris.world.history;

import art.arcane.iris.pack.PackDirectoryResolver;
import art.arcane.iris.spi.PlatformRegistries;
import art.arcane.iris.structure.object.IrisObjectIO;
import com.google.gson.JsonElement;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Stream;

/** The platform block and entity keys a pack's JSON files and object palettes mention, limited to keys the platform knows. */
record PackPlatformReferences(Set<String> blockKeys, Set<String> entityKeys) {
    private static final int MIN_KNOWN_KEY_CAPACITY = 16;
    private static final String DEFAULT_NAMESPACE = "minecraft:";

    static PackPlatformReferences scan(Path packRoot, PlatformRegistries registries) throws IOException {
        KeyCollector collector = new KeyCollector(
                normalizedKeys(registries.blockTypeKeys()),
                normalizedKeys(registries.entityKeys())
        );
        try (Stream<Path> stream = Files.walk(packRoot)) {
            List<Path> files = stream.filter(path -> isVisibleRegularFile(packRoot, path))
                    .sorted(Comparator.comparing(path -> packRoot.relativize(path).toString()))
                    .toList();
            for (Path file : files) {
                collector.collectFile(file);
            }
        } catch (RuntimeException exception) {
            throw new IOException("Unable to inspect Iris pack platform registry references.", exception);
        }
        return new PackPlatformReferences(Set.copyOf(collector.blocks), Set.copyOf(collector.entities));
    }

    private static boolean isVisibleRegularFile(Path root, Path path) {
        if (path.equals(root) || !Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS)) {
            return false;
        }
        Path relative = root.relativize(path);
        if (relative.getNameCount() > 0
                && PackDirectoryResolver.isHiddenName(relative.getName(0).toString())) {
            return false;
        }
        return !Files.isSymbolicLink(path);
    }

    private static Set<String> normalizedKeys(List<String> keys) throws IOException {
        if (keys == null) {
            throw new IOException("Platform registry key enumeration returned null.");
        }
        Set<String> normalized = new HashSet<>(Math.max(MIN_KNOWN_KEY_CAPACITY, keys.size() * 2));
        for (String key : keys) {
            if (key != null && !key.isBlank()) {
                normalized.add(withoutBlockState(key.toLowerCase(Locale.ROOT)));
            }
        }
        return normalized;
    }

    private static String withoutBlockState(String key) {
        int stateStart = key.indexOf('[');
        return stateStart < 0 ? key : key.substring(0, stateStart);
    }

    private static final class KeyCollector {
        private final Set<String> knownBlocks;
        private final Set<String> knownEntities;
        private final Set<String> blocks = new TreeSet<>();
        private final Set<String> entities = new TreeSet<>();

        private KeyCollector(Set<String> knownBlocks, Set<String> knownEntities) {
            this.knownBlocks = knownBlocks;
            this.knownEntities = knownEntities;
        }

        private void collectFile(Path file) throws IOException {
            String fileName = file.getFileName().toString();
            if (fileName.endsWith(".json")) {
                collectJson(JsonParser.parseString(Files.readString(file, StandardCharsets.UTF_8)));
            } else if (fileName.endsWith(".iob")) {
                for (String blockState : IrisObjectIO.readPaletteKeys(file.toFile())) {
                    addKnownKey(blocks, blockState, knownBlocks);
                }
            }
        }

        private void collectJson(JsonElement element) {
            if (element == null || element.isJsonNull()) {
                return;
            }
            if (element.isJsonObject()) {
                for (Map.Entry<String, JsonElement> entry : element.getAsJsonObject().entrySet()) {
                    collectJson(entry.getValue());
                }
                return;
            }
            if (element.isJsonArray()) {
                for (JsonElement child : element.getAsJsonArray()) {
                    collectJson(child);
                }
                return;
            }
            JsonPrimitive primitive = element.getAsJsonPrimitive();
            if (!primitive.isString()) {
                return;
            }
            String value = primitive.getAsString();
            addKnownKey(blocks, value, knownBlocks);
            addKnownKey(entities, value, knownEntities);
        }

        private static void addKnownKey(Set<String> destination, String value, Set<String> known) {
            if (value == null) {
                return;
            }
            String normalized = withoutBlockState(value.trim().toLowerCase(Locale.ROOT));
            if (!normalized.contains(":")) {
                normalized = DEFAULT_NAMESPACE + normalized;
            }
            if (known.contains(normalized)) {
                destination.add(normalized);
            }
        }
    }
}
