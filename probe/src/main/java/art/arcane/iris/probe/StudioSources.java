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
import java.io.InterruptedIOException;
import java.io.UncheckedIOException;
import java.nio.file.FileVisitOption;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.FileTime;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.SortedMap;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.stream.Collectors;

/**
 * The private copy of the pack that a world reads. The next world takes the copy over and replaces only what changed.
 * Every file is read once, for the copy and for what {@link StudioPack} knows of it.
 */
final class StudioSources {
    // A file system makes files one after another, so more threads only wait for each other.
    private static final int WRITERS = 4;

    private final Map<String, byte[]> read = new ConcurrentHashMap<>();
    private Path input;
    private StudioPack pack;
    private Map<String, StudioPack.Resource> resources = Map.of();
    private Tree wanted = new Tree();
    private Path copy;
    private Tree sources;
    private Tree copies;

    /** Reads the files of {@code input} that changed since the last time, with links followed. */
    StudioPack read(Path input) throws IOException {
        if (input.equals(this.input)) {
            return pack;
        }
        Tree next = Tree.read(input, EnumSet.of(FileVisitOption.FOLLOW_LINKS));
        Map<String, StudioPack.Resource> known = resources;
        Tree before = wanted;
        try {
            resources = next.files.entrySet().parallelStream().collect(Collectors.toConcurrentMap(Map.Entry::getKey,
                    file -> file.getValue().equals(before.files.get(file.getKey())) ? known.get(file.getKey()) : resource(input, file.getKey())));
        } catch (UncheckedIOException failure) {
            this.input = null;
            wanted = new Tree();
            throw failure.getCause();
        }
        this.input = input;
        wanted = next;
        SortedMap<String, StudioPack.Resource> files = new TreeMap<>();
        resources.forEach((name, resource) -> files.put(slashes(name), resource));
        pack = new StudioPack(files);
        return pack;
    }

    private StudioPack.Resource resource(Path input, String name) {
        try {
            byte[] content = Files.readAllBytes(input.resolve(name));
            read.put(name, content);
            return StudioPack.Resource.read(slashes(name), content);
        } catch (IOException failure) {
            throw new UncheckedIOException(failure);
        }
    }

    /**
     * Makes {@code target} an exact copy of what was read last. An earlier copy moves there, and what Iris wrote into it
     * ends with its world. In a copy that stays where it is, a world goes on reading while its files change.
     *
     * @return the files that changed
     */
    List<String> copy(Path target) throws IOException {
        Path earlier = copy;
        copy = null;
        boolean stays = target.equals(earlier);
        Tree present = new Tree();
        if (earlier == null) {
            Files.createDirectory(target);
        } else {
            if (!stays) {
                Files.move(earlier, target, StandardCopyOption.ATOMIC_MOVE);
            }
            present = Tree.read(target, EnumSet.noneOf(FileVisitOption.class));
            for (String name : present.files.keySet()) {
                if (!wanted.files.containsKey(name) && (!stays || sources.files.containsKey(name))) {
                    Files.delete(target.resolve(name));
                }
            }
            for (String name : present.folders.descendingSet()) {
                if (!wanted.folders.contains(name) && (!stays || sources.folders.contains(name))) {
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
        try (ExecutorService writers = Executors.newFixedThreadPool(WRITERS)) {
            List<Future<?>> written = new ArrayList<>();
            for (String name : changed) {
                written.add(writers.submit(() -> replace(name, target, stays)));
            }
            for (Future<?> file : written) {
                file.get();
            }
        } catch (ExecutionException failure) {
            throw new IOException("Cannot copy the pack", failure.getCause());
        } catch (InterruptedException stopped) {
            throw new InterruptedIOException();
        }
        read.clear();
        sources = wanted;
        copies = Tree.read(target, EnumSet.noneOf(FileVisitOption.class));
        copy = target;
        return changed.stream().map(StudioSources::slashes).toList();
    }

    private static String slashes(String name) {
        return name.replace('\\', '/');
    }

    private void replace(String name, Path target, boolean used) {
        Path file = target.resolve(name);
        try {
            byte[] content = read.get(name);
            if (content == null) {
                content = Files.readAllBytes(input.resolve(name));
            }
            if (used) {
                Path staged = Files.write(Files.createTempFile(target.getParent(), "pack", null), content);
                Files.move(staged, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } else {
                Files.deleteIfExists(file);
                Files.write(file, content);
            }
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
