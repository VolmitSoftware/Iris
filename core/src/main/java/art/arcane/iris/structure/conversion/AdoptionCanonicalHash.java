package art.arcane.iris.structure.conversion;

import art.arcane.iris.structure.authoring.StructureHash;

import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.TreeMap;

/** SHA-256 over a canonical line-per-entry text, so equal content hashes equally whatever the map order. */
final class AdoptionCanonicalHash {
    private AdoptionCanonicalHash() {
    }

    static String ofMap(Map<String, String> values) {
        StringBuilder canonical = new StringBuilder();
        appendMap(canonical, values);
        return of(canonical);
    }

    static String of(CharSequence canonical) {
        return StructureHash.sha256(canonical.toString().getBytes(StandardCharsets.UTF_8));
    }

    static void appendMap(StringBuilder canonical, Map<String, String> values) {
        for (Map.Entry<String, String> entry : new TreeMap<>(values).entrySet()) {
            canonical.append(entry.getKey()).append('=').append(entry.getValue()).append('\n');
        }
    }
}
