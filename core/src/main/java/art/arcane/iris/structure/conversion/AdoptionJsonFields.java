package art.arcane.iris.structure.conversion;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.io.IOException;

/** Typed reads of graph resource fields that fail with the owning resource named. */
final class AdoptionJsonFields {
    private AdoptionJsonFields() {
    }

    static String requiredReference(JsonObject object, String field, String owner) throws IOException {
        return requiredString(object.get(field), field, owner);
    }

    static String requiredString(JsonElement value, String field, String owner) throws IOException {
        if (value == null || !value.isJsonPrimitive() || !value.getAsJsonPrimitive().isString()) {
            throw invalidField(field, owner);
        }
        return value.getAsString();
    }

    static JsonArray requiredArray(JsonObject object, String field, String owner) throws IOException {
        JsonElement value = object.get(field);
        if (value == null || !value.isJsonArray()) {
            throw invalidField(field, owner);
        }
        return value.getAsJsonArray();
    }

    private static IOException invalidField(String field, String owner) {
        return new IOException("Graph resource " + owner + " has invalid field " + field);
    }
}
