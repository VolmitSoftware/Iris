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
import java.nio.file.FileVisitOption;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.FileTime;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

/**
 * The private copy of the pack that a world reads. The next world takes the copy over and replaces only what changed.
 */
final class StudioSources {
    private Path copy;
    private Tree sources;
    private Tree copies;

    /** Makes {@code target} an exact copy of {@code input}, with links followed. An earlier copy moves there. */
    void copy(Path input, Path target) throws IOException {
        Path earlier = copy;
        copy = null;
        Tree wanted = Tree.read(input, EnumSet.of(FileVisitOption.FOLLOW_LINKS));
        Tree present = new Tree();
        if (earlier == null) {
            Files.createDirectory(target);
        } else {
            Files.move(earlier, target, StandardCopyOption.ATOMIC_MOVE);
            present = Tree.read(target, EnumSet.noneOf(FileVisitOption.class));
            // Iris writes caches into its pack folder, and they belong to the earlier world.
            for (String name : present.files.keySet()) {
                if (!wanted.files.containsKey(name)) {
                    Files.delete(target.resolve(name));
                }
            }
            for (String name : present.folders.descendingSet()) {
                if (!wanted.folders.contains(name)) {
                    Files.delete(target.resolve(name));
                }
            }
        }
        for (String name : wanted.folders) {
            Files.createDirectories(target.resolve(name));
        }
        Tree before = present;
        List<String> changed = wanted.files.entrySet().stream()
                .filter(file -> earlier == null
                        || !file.getValue().equals(sources.files.get(file.getKey()))
                        || !before.files.containsKey(file.getKey())
                        || !before.files.get(file.getKey()).equals(copies.files.get(file.getKey())))
                .map(Map.Entry::getKey).toList();
        try {
            changed.parallelStream().forEach(name -> replace(input.resolve(name), target.resolve(name)));
        } catch (UncheckedIOException failure) {
            throw failure.getCause();
        }
        sources = wanted;
        copies = Tree.read(target, EnumSet.noneOf(FileVisitOption.class));
        copy = target;
    }

    private static void replace(Path source, Path target) {
        try {
            Files.copy(source, target, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException failure) {
            throw new UncheckedIOException(failure);
        }
    }

    private record Stamp(long size, FileTime modified, Object file) {
    }

    private static final class Tree {
        private final Map<String, Stamp> files = new TreeMap<>();
        private final TreeSet<String> folders = new TreeSet<>();

        private static Tree read(Path root, Set<FileVisitOption> links) throws IOException {
            Tree tree = new Tree();
            Files.walkFileTree(root, links, Integer.MAX_VALUE, new SimpleFileVisitor<>() {
                @Override
                public FileVisitResult preVisitDirectory(Path folder, BasicFileAttributes attributes) {
                    if (!folder.equals(root)) {
                        tree.folders.add(root.relativize(folder).toString());
                    }
                    return FileVisitResult.CONTINUE;
                }

                @Override
                public FileVisitResult visitFile(Path file, BasicFileAttributes attributes) {
                    tree.files.put(root.relativize(file).toString(),
                            new Stamp(attributes.size(), attributes.lastModifiedTime(), attributes.fileKey()));
                    return FileVisitResult.CONTINUE;
                }
            });
            return tree;
        }
    }
}
