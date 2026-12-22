package art.arcane.iris.testsupport;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

/** BuiltInRegistries.BLOCK snapshots, grouped by the exact set of versions sharing each ID. */
public final class AtlasRegistries {
    private AtlasRegistries() {
    }

    public static Map<String, Set<String>> read() throws IOException {
        var stream = Objects.requireNonNull(AtlasRegistries.class.getResourceAsStream("/studio-assets/registries.txt"));
        Map<String, Set<String>> blocks = new TreeMap<>();
        List<String> versions = List.of();
        try (var reader = new BufferedReader(new InputStreamReader(stream, StandardCharsets.UTF_8))) {
            for (String line; (line = reader.readLine()) != null; ) {
                if (line.startsWith("[") && line.endsWith("]")) {
                    versions = List.of(line.substring(1, line.length() - 1).split(" "));
                } else if (!line.isBlank()) {
                    for (String version : versions) {
                        blocks.computeIfAbsent(version, ignored -> new TreeSet<>()).add(line);
                    }
                }
            }
        }
        return blocks;
    }
}
