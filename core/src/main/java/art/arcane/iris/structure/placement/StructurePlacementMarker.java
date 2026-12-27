package art.arcane.iris.structure.placement;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Objects;

public final class StructurePlacementMarker {
    private static final String FAMILY_PREFIX = "@iris-structure:";
    private static final String VERSION_PREFIX = FAMILY_PREFIX + "v1:";
    /** Divides a marker from the one loot table its container is filled from. */
    private static final char LOOT = '!';

    private StructurePlacementMarker() {
    }

    public static String encodeStructure(String objectKey, int placementId, String structureKey) {
        String normalizedObjectKey = requireKey(objectKey, "objectKey");
        String normalizedStructureKey = requireKey(structureKey, "structureKey");
        return VERSION_PREFIX
                + encodeKey(normalizedObjectKey)
                + ":" + placementId
                + ":" + encodeKey(normalizedStructureKey);
    }

    /**
     * The marker of a container of {@code objectKey} that is filled from {@code table} alone.
     *
     * @param marker the marker its placement already wrote there, or whatever an earlier object left; may be null
     */
    public static String withLoot(String marker, String objectKey, String table) {
        String loot = requireKey(table, "table");
        Decoded placed = decode(marker);
        String placement = placed != null && placed.objectKey().equals(objectKey)
                ? withoutLoot(marker) : requireKey(objectKey, "objectKey") + "@0";
        return placement + LOOT + encodeKey(loot);
    }

    /** Whether an object wrote the marker on its own, not as a piece of a structure. */
    public static boolean isObject(String marker) {
        Decoded decoded = decode(marker);
        return decoded != null && !decoded.structureAware();
    }

    /** The marker shared by every block of the placement. */
    public static String withoutLoot(String marker) {
        int loot = marker == null ? -1 : lootIndex(marker);
        return loot < 0 ? marker : marker.substring(0, loot);
    }

    private static int lootIndex(String marker) {
        return marker.indexOf(LOOT, marker.lastIndexOf('@') + 1);
    }

    public static Decoded decode(String marker) {
        if (marker == null || marker.isBlank()) {
            return null;
        }
        String placement = withoutLoot(marker);
        Decoded decoded = placement.startsWith(FAMILY_PREFIX) ? decodeStructure(placement) : decodeObject(placement);
        if (decoded == null || placement.length() == marker.length()) {
            return decoded;
        }
        try {
            String loot = decodeCanonicalKey(marker.substring(placement.length() + 1));
            return loot.isBlank() ? null : new Decoded(decoded.objectKey(), decoded.placementId(), decoded.structureKey(), loot);
        } catch (IllegalArgumentException exception) {
            return null;
        }
    }

    private static Decoded decodeStructure(String marker) {
        if (!marker.startsWith(VERSION_PREFIX)) {
            return null;
        }
        String[] fields = marker.split(":", -1);
        if (fields.length != 5 || !fields[0].equals("@iris-structure") || !fields[1].equals("v1")) {
            return null;
        }
        try {
            String objectKey = decodeCanonicalKey(fields[2]);
            int placementId = Integer.parseInt(fields[3]);
            String structureKey = decodeCanonicalKey(fields[4]);
            if (objectKey.isBlank() || structureKey.isBlank()) {
                return null;
            }
            return new Decoded(objectKey, placementId, structureKey, null);
        } catch (IllegalArgumentException exception) {
            return null;
        }
    }

    private static Decoded decodeObject(String marker) {
        int separator = marker.indexOf('@');
        if (separator <= 0 || separator != marker.lastIndexOf('@') || separator == marker.length() - 1) {
            return null;
        }
        String objectKey = marker.substring(0, separator);
        if (objectKey.isEmpty() || objectKey.equals("null")) {
            return null;
        }
        try {
            return new Decoded(objectKey, Integer.parseInt(marker.substring(separator + 1)), null, null);
        } catch (NumberFormatException exception) {
            return null;
        }
    }

    private static String requireKey(String key, String name) {
        String required = Objects.requireNonNull(key, name);
        if (required.isBlank()) {
            throw new IllegalArgumentException(name + " must not be blank");
        }
        return required;
    }

    private static String encodeKey(String key) {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(key.getBytes(StandardCharsets.UTF_8));
    }

    private static String decodeCanonicalKey(String key) {
        String decoded = new String(Base64.getUrlDecoder().decode(key), StandardCharsets.UTF_8);
        if (!encodeKey(decoded).equals(key)) {
            throw new IllegalArgumentException("Non-canonical marker key");
        }
        return decoded;
    }

    /** @param loot the one loot table of a container that has its own; null for every other block */
    public record Decoded(String objectKey, int placementId, String structureKey, String loot) {
        public boolean structureAware() {
            return structureKey != null;
        }
    }
}
