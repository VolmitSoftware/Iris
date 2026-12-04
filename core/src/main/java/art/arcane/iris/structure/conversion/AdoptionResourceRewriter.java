package art.arcane.iris.structure.conversion;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.Objects;

import static art.arcane.iris.structure.conversion.AdoptionJsonFields.requiredArray;
import static art.arcane.iris.structure.conversion.AdoptionJsonFields.requiredReference;
import static art.arcane.iris.structure.conversion.AdoptionJsonFields.requiredString;
import static art.arcane.iris.structure.conversion.AdoptionResourceLayout.JSON_EXTENSION;
import static art.arcane.iris.structure.conversion.AdoptionResourceLayout.LOOT;
import static art.arcane.iris.structure.conversion.AdoptionResourceLayout.OBJECTS;
import static art.arcane.iris.structure.conversion.AdoptionResourceLayout.OBJECT_EXTENSION;
import static art.arcane.iris.structure.conversion.AdoptionResourceLayout.PIECES;
import static art.arcane.iris.structure.conversion.AdoptionResourceLayout.POOLS;
import static art.arcane.iris.structure.conversion.AdoptionResourceLayout.STRUCTURES;
import static art.arcane.iris.structure.conversion.AdoptionResourceLayout.isIn;

/** Rewrites the references inside cloned graph resources so they point at the clone's private copies. */
final class AdoptionResourceRewriter {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    private final Map<String, String> mappings;

    AdoptionResourceRewriter(Map<String, String> mappings) {
        this.mappings = mappings;
    }

    byte[] rewrite(String sourcePath, byte[] content) throws IOException {
        if (isIn(sourcePath, OBJECTS) || isIn(sourcePath, LOOT)) {
            return content;
        }
        JsonObject root;
        try {
            root = JsonParser.parseString(new String(content, StandardCharsets.UTF_8)).getAsJsonObject();
        } catch (RuntimeException exception) {
            throw new IOException("Cannot parse graph resource " + sourcePath, exception);
        }
        if (isIn(sourcePath, STRUCTURES)) {
            rewriteStructure(root, sourcePath);
        } else if (isIn(sourcePath, POOLS)) {
            rewritePool(root, sourcePath);
        } else if (isIn(sourcePath, PIECES)) {
            rewritePiece(root, sourcePath);
        }
        return (GSON.toJson(root) + "\n").getBytes(StandardCharsets.UTF_8);
    }

    private void rewriteStructure(JsonObject root, String owner) throws IOException {
        rewriteString(root, "startPool", POOLS, JSON_EXTENSION, owner);
        rewriteArray(root, "loot", LOOT, JSON_EXTENSION, owner);
    }

    private void rewritePool(JsonObject root, String owner) throws IOException {
        JsonArray pieces = root.getAsJsonArray("pieces");
        if (pieces != null) {
            for (JsonElement element : pieces) {
                if (element.isJsonObject() && element.getAsJsonObject().has("piece")) {
                    rewriteString(element.getAsJsonObject(), "piece", PIECES, JSON_EXTENSION, owner);
                }
            }
        }
        if (root.has("fallback")) {
            rewriteString(root, "fallback", POOLS, JSON_EXTENSION, owner);
        }
    }

    private void rewritePiece(JsonObject root, String owner) throws IOException {
        rewriteString(root, "object", OBJECTS, OBJECT_EXTENSION, owner);
        JsonArray connectors = root.getAsJsonArray("connectors");
        if (connectors == null) {
            return;
        }
        for (JsonElement element : connectors) {
            if (element.isJsonObject()) {
                rewriteString(element.getAsJsonObject(), "pool", POOLS, JSON_EXTENSION, owner);
            }
        }
    }

    private void rewriteString(JsonObject object, String field, String folder, String extension, String owner)
            throws IOException {
        String reference = requiredReference(object, field, owner);
        if (reference.isBlank()) {
            return;
        }
        object.addProperty(field, mappedKey(folder, reference, extension, owner));
    }

    private void rewriteArray(JsonObject object, String field, String folder, String extension, String owner)
            throws IOException {
        if (!object.has(field)) {
            return;
        }
        JsonArray rewritten = new JsonArray();
        for (JsonElement value : requiredArray(object, field, owner)) {
            rewritten.add(mappedKey(folder, requiredString(value, field, owner), extension, owner));
        }
        object.add(field, rewritten);
    }

    /** The source closure maps every reference it follows, so a missing mapping means the two disagree. */
    private String mappedKey(String folder, String key, String extension, String owner) {
        String sourcePath = folder + "/" + key + extension;
        String targetPath = Objects.requireNonNull(mappings.get(sourcePath),
                "Graph resource " + owner + " references unmapped resource " + sourcePath);
        return AdoptionResourceLayout.internalKey(targetPath, folder, extension);
    }
}
