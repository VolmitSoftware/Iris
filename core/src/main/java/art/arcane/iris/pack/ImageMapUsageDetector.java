package art.arcane.iris.pack;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

/** Detects whether a pack uses image maps at all, so packs without them skip image-map validation. */
final class ImageMapUsageDetector {
    private ImageMapUsageDetector() {
    }

    /** True when the pack has image-map resources, references one, or has JSON that cannot be checked. */
    static boolean usesImageMaps(File packFolder) throws IOException {
        File imageMapsFolder = new File(packFolder, "image-maps");
        if (imageMapsFolder.isDirectory()) {
            try (Stream<Path> paths = Files.walk(imageMapsFolder.toPath())) {
                if (paths.anyMatch(path -> Files.isRegularFile(path)
                        && path.getFileName().toString().endsWith(".json"))) {
                    return true;
                }
            }
        }
        try (Stream<Path> paths = Files.walk(packFolder.toPath())) {
            List<Path> jsonFiles = paths
                    .filter(Files::isRegularFile)
                    .filter(path -> path.getFileName().toString().endsWith(".json"))
                    .toList();
            for (Path jsonFile : jsonFiles) {
                try {
                    if (containsImageMapKey(JsonParser.parseString(Files.readString(jsonFile)))) {
                        return true;
                    }
                } catch (JsonParseException error) {
                    return true;
                }
            }
        }
        return false;
    }

    private static boolean containsImageMapKey(JsonElement element) {
        if (element == null || element.isJsonNull() || element.isJsonPrimitive()) {
            return false;
        }
        if (element.isJsonArray()) {
            for (JsonElement child : element.getAsJsonArray()) {
                if (containsImageMapKey(child)) {
                    return true;
                }
            }
            return false;
        }
        JsonObject object = element.getAsJsonObject();
        if (object.has("imageMap") || object.has("imageMaps")) {
            return true;
        }
        for (Map.Entry<String, JsonElement> entry : object.entrySet()) {
            if (containsImageMapKey(entry.getValue())) {
                return true;
            }
        }
        return false;
    }
}
