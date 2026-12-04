package art.arcane.iris.generation.terrain;

import java.util.Locale;

/** Registry-safe names for a dimension's dimension type and custom biomes. */
final class DimensionRegistryKeys {
    private static final String FALLBACK_DIMENSION = "dimension";

    private DimensionRegistryKeys() {
    }

    static String customBiomeKey(String dimensionLoadKey, String customBiomeId) {
        return customBiomeKeyPrefix(dimensionLoadKey) + sanitizeRegistryPath(customBiomeId, "biome");
    }

    static String customBiomeKeyPrefix(String dimensionLoadKey) {
        String dimensionPath = sanitizeRegistryPath(dimensionLoadKey, FALLBACK_DIMENSION);
        int separator = dimensionPath.indexOf('/');
        if (separator < 0) {
            return sanitizeRegistryNamespace(dimensionPath) + ":";
        }
        String namespace = sanitizeRegistryNamespace(dimensionPath.substring(0, separator));
        return namespace + ":" + dimensionPath.substring(separator + 1) + "/";
    }

    static String dimensionTypeKey(String value) {
        if (value == null || value.isBlank()) {
            return FALLBACK_DIMENSION;
        }

        String sanitized = value.trim().toLowerCase(Locale.ROOT).replace("\\", "/");
        sanitized = sanitized.replaceAll("[^a-z0-9_\\-./]", "_");
        sanitized = sanitized.replaceAll("/+", "/");
        sanitized = sanitized.replaceAll("^/+", "");
        sanitized = sanitized.replaceAll("/+$", "");
        if (sanitized.contains("..")) {
            sanitized = sanitized.replace("..", "_");
        }

        sanitized = sanitized.replace("/", "_");
        return sanitized.isBlank() ? FALLBACK_DIMENSION : sanitized;
    }

    private static String sanitizeRegistryNamespace(String value) {
        if (isCanonicalRegistryValue(value, false)) {
            return value;
        }
        String sanitized = value.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9_.-]", "_");
        return sanitized.isBlank() ? FALLBACK_DIMENSION : sanitized;
    }

    private static String sanitizeRegistryPath(String value, String fallback) {
        if (isCanonicalRegistryValue(value, true)) {
            return value;
        }
        if (value == null || value.isBlank()) {
            return fallback;
        }
        String sanitized = value.trim().toLowerCase(Locale.ROOT).replace("\\", "/");
        sanitized = sanitized.replaceAll("[^a-z0-9/._-]", "_");
        sanitized = sanitized.replaceAll("/+", "/");
        sanitized = sanitized.replaceAll("^/+", "");
        sanitized = sanitized.replaceAll("/+$", "");
        while (sanitized.contains("..")) {
            sanitized = sanitized.replace("..", "_");
        }
        return sanitized.isBlank() ? fallback : sanitized;
    }

    private static boolean isCanonicalRegistryValue(String value, boolean path) {
        if (value == null || value.isEmpty()) {
            return false;
        }
        char previous = 0;
        for (int i = 0; i < value.length(); i++) {
            char current = value.charAt(i);
            boolean allowed = current == '/' ? isInnerPathSeparator(value, i, previous, path) : isRegistryCharacter(current);
            if (!allowed || path && current == '.' && previous == '.') {
                return false;
            }
            previous = current;
        }
        return true;
    }

    private static boolean isInnerPathSeparator(String value, int index, char previous, boolean path) {
        return path && index != 0 && index != value.length() - 1 && previous != '/';
    }

    private static boolean isRegistryCharacter(char character) {
        return character >= 'a' && character <= 'z' || character >= '0' && character <= '9'
                || character == '_' || character == '-' || character == '.';
    }
}
