package art.arcane.iris.world.history;

import art.arcane.iris.spi.PlatformGenerationRegistry;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.util.Objects;
import java.util.regex.Pattern;

/** Argument checks and JSON parsing shared by registry contract capture and validation. */
final class RegistryArguments {
    private static final Pattern SHA_256_PATTERN = Pattern.compile("[0-9a-f]{64}");

    private RegistryArguments() {
    }

    static String requireSha256(String value, String label) {
        String required = Objects.requireNonNull(value, label);
        if (!SHA_256_PATTERN.matcher(required).matches()) {
            throw new IllegalArgumentException(label + " must be a lowercase SHA-256 value.");
        }
        return required;
    }

    static String requireText(String value, String label) {
        String required = Objects.requireNonNull(value, label).trim();
        if (required.isEmpty()) {
            throw new IllegalArgumentException(label + " must not be blank.");
        }
        return required;
    }

    static void requireRuntimeIdentity(PlatformGenerationRegistry registry) {
        requireText(registry.runtimeIdentity(), "Platform generation runtime identity");
    }

    static JsonElement parseJson(String value) {
        try {
            return JsonParser.parseString(value);
        } catch (RuntimeException exception) {
            throw new IllegalArgumentException("Platform registry definition is not valid JSON.", exception);
        }
    }

    static JsonObject requireJsonObject(String json, String label) {
        JsonElement element = parseJson(Objects.requireNonNull(json, label));
        if (!element.isJsonObject()) {
            throw new IllegalArgumentException(label + " must be an object.");
        }
        return element.getAsJsonObject();
    }
}
