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

import java.io.BufferedOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Map;
import java.util.SortedMap;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

final class StudioArchive {
    private StudioArchive() {
    }

    static JsonObject manifest(SortedMap<String, byte[]> entries, String irisVersion) {
        JsonObject hashes = new JsonObject();
        for (Map.Entry<String, byte[]> entry : entries.entrySet()) {
            hashes.addProperty(entry.getKey(), sha256(entry.getValue()));
        }
        JsonObject manifest = new JsonObject();
        manifest.addProperty("irisVersion", irisVersion);
        manifest.addProperty("minecraftVersion", BuildConstants.MINECRAFT_VERSION);
        manifest.addProperty("dataVersion", DataVersion.forMinecraftVersion(BuildConstants.MINECRAFT_VERSION).getWorldDataVersion());
        manifest.addProperty("irisCommit", BuildConstants.COMMIT);
        manifest.add("entries", hashes);
        return manifest;
    }

    static void write(Path output, SortedMap<String, byte[]> entries) throws IOException {
        try (OutputStream file = new BufferedOutputStream(Files.newOutputStream(output));
             ZipOutputStream archive = new ZipOutputStream(file)) {
            for (Map.Entry<String, byte[]> entry : entries.entrySet()) {
                ZipEntry header = new ZipEntry(entry.getKey());
                header.setTime(0L);
                archive.putNextEntry(header);
                archive.write(entry.getValue());
                archive.closeEntry();
            }
        }
    }

    private static String sha256(byte[] content) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(content));
        } catch (NoSuchAlgorithmException failure) {
            throw new IllegalStateException(failure);
        }
    }
}
