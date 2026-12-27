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

package art.arcane.iris.probe.studio;

import com.google.gson.JsonElement;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.SortedMap;

/** One export shared by the tests, because building it takes seconds. */
final class StudioDataFixture {
    static final String VERSION = "1.2.3";
    static final byte[] REGISTRIES = minecraft("registries.json");
    static final List<String> BROWSER_MODULE = List.of("noise.js", "noise.wasm", "noise-script.js", "reads.json");

    static final byte[] PLACED_BLOCKS = "{\"spikes\":[\"minecraft:icicle\"]}".getBytes(StandardCharsets.UTF_8);

    private static SortedMap<String, byte[]> entries;

    private StudioDataFixture() {
    }

    private static byte[] minecraft(String file) {
        try {
            return Files.readAllBytes(Path.of(System.getProperty("iris.studio.registries")).resolveSibling(file));
        } catch (IOException failure) {
            throw new UncheckedIOException(failure);
        }
    }

    static synchronized SortedMap<String, byte[]> entries() {
        if (entries == null) {
            entries = export();
        }
        return entries;
    }

    static SortedMap<String, byte[]> export() {
        try {
            Path work = Files.createTempDirectory("iris-studio-data-test-");
            try {
                Path module = Files.createDirectory(work.resolve("module"));
                for (String file : BROWSER_MODULE) {
                    Files.writeString(module.resolve(file), file);
                }
                return StudioDataExport.export(work, REGISTRIES, PLACED_BLOCKS, minecraft("block-joins.json"), Path.of(System.getProperty("iris.studio.coreSources")), module, VERSION);
            } finally {
                StudioDataExport.delete(work);
            }
        } catch (IOException failure) {
            throw new UncheckedIOException(failure);
        }
    }

    static JsonElement json(String entry) {
        return JsonParser.parseString(new String(entries().get(entry), StandardCharsets.UTF_8));
    }
}
