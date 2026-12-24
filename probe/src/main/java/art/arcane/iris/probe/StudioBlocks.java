/*
 * Iris is a World Generator for Minecraft Servers
 * Copyright (c) 2026 Arcane Arts (Volmit Software)
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */

package art.arcane.iris.probe;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/** The game's blocks and their states for Iris Studio, whose previews run without a server. */
public final class StudioBlocks {
    private static final String REGISTRIES = "iris.studio.registries";

    private StudioBlocks() {
    }

    /** Knows the blocks of the registries file that {@code -Diris.studio.registries} names, and the ones of mods in the pack. */
    public static void load(Path pack) throws IOException {
        String registries = System.getProperty(REGISTRIES);
        if (registries == null) {
            throw new IllegalArgumentException("Set -D" + REGISTRIES);
        }
        StubPlatform.blocks(BlockTable.read(Path.of(registries)).with(modded(pack)));
    }

    static Set<String> modded(Path pack) throws IOException {
        // The desktop app hands the pack over as a link.
        try (Stream<Path> files = Files.walk(pack.toRealPath())) {
            List<Path> resources = files.filter(file -> file.toString().endsWith(".json") || file.toString().endsWith(".iob")).toList();
            return resources.parallelStream().flatMap(StudioBlocks::namesIn).collect(Collectors.toSet());
        }
    }

    // Bytes instead of a pattern on text: this runs over the whole pack for every world.
    private static Stream<String> namesIn(Path file) {
        byte[] content;
        try {
            content = Files.readAllBytes(file);
        } catch (IOException failure) {
            throw new UncheckedIOException(failure);
        }
        Set<String> names = new HashSet<>();
        int taken = 0;
        for (int colon = 0; colon < content.length; colon++) {
            if (content[colon] != ':') {
                continue;
            }
            int start = colon;
            while (start > taken && isPart(content[start - 1])) {
                start--;
            }
            int end = colon + 1;
            while (end < content.length && (isPart(content[end]) || content[end] == '/')) {
                end++;
            }
            if (start == colon || end == colon + 1) {
                continue;
            }
            taken = end;
            String name = new String(content, start, end - start, StandardCharsets.ISO_8859_1);
            if (!name.contains("inecraft:")) {
                names.add(name);
                // In an object the length of a name comes before it, and can look like its first letter.
                if (colon - start > 1) {
                    names.add(name.substring(1));
                }
            }
        }
        return names.stream();
    }

    private static boolean isPart(byte letter) {
        return letter >= 'a' && letter <= 'z' || letter >= '0' && letter <= '9' || letter == '_' || letter == '.' || letter == '-';
    }
}
