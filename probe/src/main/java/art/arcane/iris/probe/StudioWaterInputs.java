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

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonSyntaxException;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;

/**
 * Identifies what the water of a world follows. Rivers and ponds are planned from the shape of the land, long before
 * its blocks are laid, so an edit of a surface or a tree keeps the plans.
 */
final class StudioWaterInputs {
    /** What Iris places on finished land. Everything else counts, also what is unknown here. */
    private static final Set<String> LAID_FOLDERS = Set.of("entities", "loot", "markers", "objects", "procedural", "spawners");
    static final Set<String> LAID_SETTINGS = Set.of("blockDrops", "color", "decorators", "deposits", "effects", "entitySpawners",
            "layers", "loot", "objects", "ores", "proceduralObjects");
    private static final Set<String> SHAPED_FOLDERS = Set.of("biomes", "regions");

    private StudioWaterInputs() {
    }

    static byte[] digest(Path pack) {
        List<Path> files;
        try (Stream<Path> found = Files.walk(pack)) {
            files = found.filter(Files::isRegularFile).sorted().toList();
        } catch (IOException failure) {
            throw new UncheckedIOException(failure);
        }
        // Landmarks move land to where their objects fit.
        boolean landmarks = files.parallelStream().filter(file -> pack.relativize(file).startsWith("dimensions"))
                .anyMatch(file -> new String(read(file), StandardCharsets.UTF_8).contains("\"landmarks\""));
        MessageDigest digest = sha256();
        files.parallelStream().map(file -> part(pack.relativize(file), file, landmarks)).forEachOrdered(digest::update);
        return digest.digest();
    }

    private static byte[] part(Path name, Path file, boolean landmarks) {
        String folder = name.getName(0).toString();
        if (!landmarks && LAID_FOLDERS.contains(folder)) {
            return new byte[0];
        }
        byte[] content = read(file);
        if (SHAPED_FOLDERS.contains(folder) && name.toString().endsWith(".json")) {
            content = shape(content);
        }
        MessageDigest digest = sha256();
        digest.update(content);
        return digest.digest(name.toString().getBytes(StandardCharsets.UTF_8));
    }

    private static byte[] shape(byte[] content) {
        try {
            JsonElement parsed = JsonParser.parseString(new String(content, StandardCharsets.UTF_8));
            if (parsed instanceof JsonObject resource) {
                LAID_SETTINGS.forEach(resource::remove);
                return resource.toString().getBytes(StandardCharsets.UTF_8);
            }
        } catch (JsonSyntaxException unreadable) {
            // Iris names the mistake itself.
        }
        return content;
    }

    private static byte[] read(Path file) {
        try {
            return Files.readAllBytes(file);
        } catch (IOException failure) {
            throw new UncheckedIOException(failure);
        }
    }

    private static MessageDigest sha256() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException missing) {
            throw new IllegalStateException(missing);
        }
    }
}
