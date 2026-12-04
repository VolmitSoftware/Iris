/*
 * Iris is a World Generator for Minecraft Bukkit Servers
 * Copyright (c) 2022 Arcane Arts (Volmit Software)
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

package art.arcane.iris.structure.authoring;

import art.arcane.iris.world.storage.Durability;
import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.List;
import java.util.stream.Stream;

interface StructureFileOperations {
    boolean exists(Path path);

    boolean isRegularFile(Path path);

    default boolean isDirectory(Path path) {
        return Files.isDirectory(path, LinkOption.NOFOLLOW_LINKS);
    }

    byte[] readAllBytes(Path path) throws IOException;

    String sha256(Path path) throws IOException;

    void createDirectories(Path path) throws IOException;

    void writeNew(Path path, byte[] content) throws IOException;

    void move(Path source, Path target) throws IOException;

    default void moveNew(Path source, Path target) throws IOException {
        move(source, target);
    }

    void deleteIfExists(Path path) throws IOException;

    void deleteTree(Path root) throws IOException;

    default List<Path> list(Path root) throws IOException {
        try (Stream<Path> stream = Files.list(root)) {
            return stream.sorted().toList();
        }
    }

    default List<Path> list(Path root, int maxEntries) throws IOException {
        List<Path> entries = list(root);
        return entries.size() <= maxEntries ? entries : entries.subList(0, maxEntries + 1);
    }

    default void forceFile(Path path) throws IOException {
        if (!Durability.enabled()) {
            return;
        }

        try (FileChannel channel = FileChannel.open(path, StandardOpenOption.WRITE)) {
            Durability.force(channel);
        }
    }

    default void forceDirectory(Path path) throws IOException {
        if (!Durability.enabled()) {
            return;
        }

        if (!Files.getFileStore(path).supportsFileAttributeView("posix")) {
            return;
        }
        try (FileChannel channel = FileChannel.open(path, StandardOpenOption.READ)) {
            Durability.force(channel);
        }
    }
}
