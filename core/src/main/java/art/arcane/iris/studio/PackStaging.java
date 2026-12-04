/*
 * Iris is a World Generator for Minecraft Bukkit Servers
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

package art.arcane.iris.studio;

import art.arcane.iris.pack.PackDirectoryResolver;

import java.io.File;
import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.Objects;

/**
 * Copies a pack into a private stage and moves finished stages into place, refusing symbolic links, entries that
 * escape the stage and targets that already exist.
 */
final class PackStaging {
    private static final String EDITOR_WORKSPACE_SUFFIX = ".code-workspace";

    private PackStaging() {
    }

    static Path resolveSafeSource(File sourceFolder) throws IOException {
        Path source = sourceFolder.toPath().toAbsolutePath().normalize().toRealPath();
        if (!Files.isDirectory(source, LinkOption.NOFOLLOW_LINKS) || Files.isSymbolicLink(source)) {
            throw new IOException("Source pack is missing or unsafe: " + sourceFolder);
        }
        return source;
    }

    static void copyPackTree(Path source, Path target) throws IOException {
        Path normalizedSource = requireDirectorySource(source);
        Path normalizedTarget = resolveStage(target);
        if (normalizedTarget.startsWith(normalizedSource)
                || normalizedSource.startsWith(normalizedTarget)) {
            throw new IOException("Pack source and installation stage overlap: "
                    + normalizedSource + " and " + normalizedTarget);
        }
        Files.walkFileTree(normalizedSource, new PackTreeCopier(normalizedSource, normalizedTarget));
    }

    static void publishWithoutReplacing(Path stage, Path target) throws IOException {
        if (Files.exists(target, LinkOption.NOFOLLOW_LINKS) || Files.isSymbolicLink(target)) {
            throw new FileAlreadyExistsException(target.toString());
        }
        try {
            Files.move(stage, target, StandardCopyOption.ATOMIC_MOVE);
        } catch (AtomicMoveNotSupportedException e) {
            Files.move(stage, target);
        }
    }

    private static Path requireDirectorySource(Path source) throws IOException {
        Path normalizedSource = source.toRealPath();
        if (!Files.isDirectory(normalizedSource, LinkOption.NOFOLLOW_LINKS)) {
            throw new IOException("Pack source is not a directory: " + normalizedSource);
        }
        return normalizedSource;
    }

    private static Path resolveStage(Path target) throws IOException {
        Path requestedTarget = target.toAbsolutePath().normalize();
        if (Files.isSymbolicLink(requestedTarget)) {
            throw new IOException("Pack installation stage is a symbolic link: " + requestedTarget);
        }
        if (!Files.exists(requestedTarget, LinkOption.NOFOLLOW_LINKS)) {
            Path parent = Objects.requireNonNull(
                    requestedTarget.getParent(),
                    "Pack installation stage parent");
            return parent.toRealPath().resolve(requestedTarget.getFileName()).normalize();
        }
        if (!Files.isDirectory(requestedTarget, LinkOption.NOFOLLOW_LINKS)) {
            throw new IOException("Pack installation stage is not a directory: " + requestedTarget);
        }
        return requestedTarget.toRealPath();
    }

    private static final class PackTreeCopier extends SimpleFileVisitor<Path> {
        private final Path source;
        private final Path target;

        private PackTreeCopier(Path source, Path target) {
            this.source = source;
            this.target = target;
        }

        @Override
        public FileVisitResult preVisitDirectory(Path directory, BasicFileAttributes attributes) throws IOException {
            if (attributes.isSymbolicLink()) {
                throw new IOException("Pack contains a symbolic link: " + directory);
            }
            if (!directory.equals(source) && isHiddenTopLevelEntry(directory)) {
                return FileVisitResult.SKIP_SUBTREE;
            }
            Files.createDirectories(destinationOf(directory));
            return FileVisitResult.CONTINUE;
        }

        @Override
        public FileVisitResult visitFile(Path file, BasicFileAttributes attributes) throws IOException {
            if (attributes.isSymbolicLink()) {
                throw new IOException("Pack contains a symbolic link: " + file);
            }
            if (!attributes.isRegularFile()) {
                throw new IOException("Pack contains an unsupported entry: " + file);
            }
            if (isHiddenTopLevelEntry(file) || file.getFileName().toString().endsWith(EDITOR_WORKSPACE_SUFFIX)) {
                return FileVisitResult.CONTINUE;
            }
            Path destination = destinationOf(file);
            Files.createDirectories(Objects.requireNonNull(destination.getParent(), "Pack entry parent"));
            Files.copy(file, destination, StandardCopyOption.COPY_ATTRIBUTES);
            return FileVisitResult.CONTINUE;
        }

        @Override
        public FileVisitResult visitFileFailed(Path file, IOException failure) throws IOException {
            throw new IOException("Unable to copy pack entry: " + file, failure);
        }

        private boolean isHiddenTopLevelEntry(Path entry) {
            return source.relativize(entry).getNameCount() == 1
                    && PackDirectoryResolver.isHiddenName(entry.getFileName().toString());
        }

        private Path destinationOf(Path entry) throws IOException {
            Path destination = target.resolve(source.relativize(entry)).normalize();
            if (!destination.startsWith(target)) {
                throw new IOException("Pack entry escapes its installation stage: " + entry);
            }
            return destination;
        }
    }
}
