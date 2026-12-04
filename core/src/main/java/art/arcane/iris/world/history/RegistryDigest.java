package art.arcane.iris.world.history;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;

import java.math.BigDecimal;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;

/**
 * SHA-256 over length-prefixed strings, big-endian ints and canonical JSON, so a fingerprint ignores object key order
 * and numeric formatting. Every fingerprint starts with its domain and schema.
 */
final class RegistryDigest {
    private static final byte NULL_TAG = 0;
    private static final byte OBJECT_TAG = 1;
    private static final byte ARRAY_TAG = 2;
    private static final byte BOOLEAN_TAG = 3;
    private static final byte STRING_TAG = 4;
    private static final byte NUMBER_TAG = 5;

    private final MessageDigest digest;

    private RegistryDigest(MessageDigest digest) {
        this.digest = digest;
    }

    static RegistryDigest start(String domain, int schema) {
        return new RegistryDigest(sha256()).string(domain).integer(schema);
    }

    RegistryDigest string(String value) {
        byte[] bytes = value.getBytes(StandardCharsets.UTF_8);
        integer(bytes.length);
        digest.update(bytes);
        return this;
    }

    RegistryDigest integer(int value) {
        digest.update(ByteBuffer.allocate(Integer.BYTES).putInt(value).array());
        return this;
    }

    RegistryDigest json(JsonElement element) {
        updateJson(element);
        return this;
    }

    String hex() {
        return HexFormat.of().formatHex(digest.digest());
    }

    private void updateJson(JsonElement element) {
        if (element == null || element.isJsonNull()) {
            digest.update(NULL_TAG);
            return;
        }
        if (element.isJsonObject()) {
            updateObject(element.getAsJsonObject());
            return;
        }
        if (element.isJsonArray()) {
            updateArray(element.getAsJsonArray());
            return;
        }
        updatePrimitive(element.getAsJsonPrimitive());
    }

    private void updateObject(JsonObject object) {
        digest.update(OBJECT_TAG);
        List<Map.Entry<String, JsonElement>> entries = new ArrayList<>(object.entrySet());
        entries.sort(Map.Entry.comparingByKey());
        integer(entries.size());
        for (Map.Entry<String, JsonElement> entry : entries) {
            string(entry.getKey());
            updateJson(entry.getValue());
        }
    }

    private void updateArray(JsonArray array) {
        digest.update(ARRAY_TAG);
        integer(array.size());
        for (JsonElement child : array) {
            updateJson(child);
        }
    }

    private void updatePrimitive(JsonPrimitive primitive) {
        if (primitive.isBoolean()) {
            digest.update(BOOLEAN_TAG);
            digest.update(primitive.getAsBoolean() ? (byte) 1 : (byte) 0);
        } else if (primitive.isString()) {
            digest.update(STRING_TAG);
            string(primitive.getAsString());
        } else if (primitive.isNumber()) {
            digest.update(NUMBER_TAG);
            BigDecimal number = primitive.getAsBigDecimal().stripTrailingZeros();
            string(number.signum() == 0 ? "0" : number.toString());
        } else {
            throw new IllegalArgumentException("Platform registry definition contains an unsupported JSON value.");
        }
    }

    private static MessageDigest sha256() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is unavailable.", exception);
        }
    }
}
