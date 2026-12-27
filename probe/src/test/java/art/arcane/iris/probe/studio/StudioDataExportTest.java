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

import art.arcane.iris.BuildConstants;
import art.arcane.iris.pack.datapack.DataVersion;
import com.google.gson.JsonObject;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.SortedMap;
import java.util.TreeSet;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertTrue;

public final class StudioDataExportTest {
    @Rule
    public final TemporaryFolder temporary = new TemporaryFolder();

    @Test
    public void exportingTwiceGivesTheSameBytes() throws IOException {
        SortedMap<String, byte[]> first = StudioDataFixture.entries();
        SortedMap<String, byte[]> second = StudioDataFixture.export();
        assertNotSame(first, second);
        for (Map.Entry<String, byte[]> entry : first.entrySet()) {
            assertArrayEquals(entry.getKey(), entry.getValue(), second.get(entry.getKey()));
        }
        Path firstFile = temporary.newFile("first.zip").toPath();
        Path secondFile = temporary.newFile("second.zip").toPath();
        StudioArchive.write(firstFile, first);
        StudioArchive.write(secondFile, second);
        assertArrayEquals(Files.readAllBytes(firstFile), Files.readAllBytes(secondFile));
    }

    @Test
    public void theLanguageOfTheMachineChangesNothing() {
        Locale machine = Locale.getDefault();
        SortedMap<String, byte[]> turkish;
        Locale.setDefault(Locale.of("tr", "TR"));
        try {
            turkish = StudioDataFixture.export();
            assertEquals("the caller keeps its language", Locale.of("tr", "TR"), Locale.getDefault());
        } finally {
            Locale.setDefault(machine);
        }
        for (Map.Entry<String, byte[]> entry : StudioDataFixture.entries().entrySet()) {
            assertArrayEquals(entry.getKey(), entry.getValue(), turkish.get(entry.getKey()));
        }
    }

    @Test
    public void theArchiveHasSortedEntriesWithoutTimestamps() throws IOException {
        Path file = temporary.newFile("iris.zip").toPath();
        StudioArchive.write(file, StudioDataFixture.entries());
        try (ZipFile archive = new ZipFile(file.toFile())) {
            List<String> names = new ArrayList<>();
            for (ZipEntry entry : Collections.list(archive.entries())) {
                names.add(entry.getName());
                assertEquals(entry.getName(), 0L, entry.getTime());
            }
            assertEquals(new ArrayList<>(new TreeSet<>(names)), names);
            assertTrue(names.containsAll(Set.of("manifest.json", "schemas.json", "options.json", "defaults.json", "limits.json",
                    "registries.json", "placed-blocks.json", "shapes.json", "tints.json", "engine.dart", "noise/SIMPLEX", "golden/engine.json", "golden/noise.json", "golden/expressions.json",
                    "golden/hands.json", "golden/joined.json", "golden/shapes.json", "golden/strands.json", "golden/validation.json",
                    "tiles.json", "golden/tiles.json", "golden/doors.json")));
        }
    }

    @Test
    public void theManifestNamesTheBuildAndEveryOtherEntry() throws NoSuchAlgorithmException {
        JsonObject manifest = StudioDataFixture.json("manifest.json").getAsJsonObject();
        assertEquals(Set.of("irisVersion", "minecraftVersion", "dataVersion", "irisCommit", "entries"), manifest.keySet());
        assertEquals(StudioDataFixture.VERSION, manifest.get("irisVersion").getAsString());
        assertEquals(BuildConstants.MINECRAFT_VERSION, manifest.get("minecraftVersion").getAsString());
        assertEquals(DataVersion.forMinecraftVersion(BuildConstants.MINECRAFT_VERSION).getWorldDataVersion(), manifest.get("dataVersion").getAsInt());
        assertEquals(BuildConstants.COMMIT, manifest.get("irisCommit").getAsString());
        JsonObject hashes = manifest.getAsJsonObject("entries");
        Set<String> others = new TreeSet<>(StudioDataFixture.entries().keySet());
        others.remove("manifest.json");
        assertEquals(new ArrayList<>(others), new ArrayList<>(hashes.keySet()));
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        for (String name : others) {
            assertEquals(name, HexFormat.of().formatHex(digest.digest(StudioDataFixture.entries().get(name))), hashes.get(name).getAsString());
        }
    }

    @Test
    public void theMinecraftFilesArePassedThrough() {
        assertEquals(new String(StudioDataFixture.REGISTRIES, StandardCharsets.UTF_8),
                new String(StudioDataFixture.entries().get("registries.json"), StandardCharsets.UTF_8));
        assertEquals(new String(StudioDataFixture.PLACED_BLOCKS, StandardCharsets.UTF_8),
                new String(StudioDataFixture.entries().get("placed-blocks.json"), StandardCharsets.UTF_8));
    }

    @Test
    public void theBrowserModuleIsPassedThrough() {
        for (String file : StudioDataFixture.BROWSER_MODULE) {
            assertEquals(file, new String(StudioDataFixture.entries().get("browser/" + file), StandardCharsets.UTF_8));
        }
    }
}
