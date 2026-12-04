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

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

/** Checks that the files, absences and directory listings a caller read are still what it saw. */
final class StructureReadSetVerifier {
    private static final long MAX_VERIFIED_READ_FILE_BYTES = 256L * 1024L * 1024L;

    private final StructureFileOperations files;
    private final StructurePackPaths paths;

    StructureReadSetVerifier(StructureFileOperations files, StructurePackPaths paths) {
        this.files = files;
        this.paths = paths;
    }

    List<StructureWriteResult.Conflict> verify(StructureTransactionReadSet readSet) {
        if (readSet.isEmpty()) {
            return List.of();
        }
        ArrayList<StructureWriteResult.Conflict> conflicts = new ArrayList<>();
        for (Map.Entry<String, String> entry : readSet.fileHashes().entrySet()) {
            verifyFile(entry.getKey(), entry.getValue(), conflicts);
        }
        for (String relativePath : readSet.absentPaths()) {
            verifyAbsent(relativePath, conflicts);
        }
        for (Map.Entry<String, List<String>> entry : readSet.directoryEntries().entrySet()) {
            verifyDirectory(entry.getKey(), entry.getValue(), conflicts);
        }
        return StructureWriteResults.orderedConflicts(conflicts);
    }

    void requireUnchanged(StructureTransactionReadSet readSet) throws IOException {
        List<StructureWriteResult.Conflict> conflicts = verify(readSet);
        if (conflicts.isEmpty()) {
            return;
        }
        StructureWriteResult.Conflict conflict = conflicts.getFirst();
        throw new StructureReadSetChangedException(conflict);
    }

    private void verifyFile(String relativePath, String expectedHash, List<StructureWriteResult.Conflict> conflicts) {
        try {
            Path target = paths.resolveTarget(relativePath);
            if (!files.exists(target)) {
                conflicts.add(StructureWriteResult.Conflict.staleReadSet(
                        relativePath,
                        expectedHash,
                        "",
                        "Read-set file is missing"));
            } else if (!files.isRegularFile(target)) {
                conflicts.add(StructureWriteResult.Conflict.staleReadSet(
                        relativePath,
                        expectedHash,
                        "",
                        "Read-set path is not a regular file"));
            } else {
                String actualHash = sha256ReadSetTarget(target);
                if (!expectedHash.equals(actualHash)) {
                    conflicts.add(StructureWriteResult.Conflict.staleReadSet(
                            relativePath,
                            expectedHash,
                            actualHash,
                            "Read-set file content changed"));
                }
            }
        } catch (IOException | RuntimeException exception) {
            conflicts.add(StructureWriteResult.Conflict.staleReadSet(
                    relativePath,
                    expectedHash,
                    "",
                    "Cannot verify read-set file: " + describe(exception)));
        }
    }

    private void verifyAbsent(String relativePath, List<StructureWriteResult.Conflict> conflicts) {
        try {
            Path target = paths.resolveTarget(relativePath);
            if (files.exists(target)) {
                conflicts.add(StructureWriteResult.Conflict.staleReadSet(
                        relativePath,
                        "",
                        "",
                        "Read-set path was expected to remain absent"));
            }
        } catch (RuntimeException exception) {
            conflicts.add(StructureWriteResult.Conflict.staleReadSet(
                    relativePath,
                    "",
                    "",
                    "Cannot verify absent read-set path: " + describe(exception)));
        }
    }

    private void verifyDirectory(
            String relativePath,
            List<String> expectedEntries,
            List<StructureWriteResult.Conflict> conflicts
    ) {
        try {
            List<String> actualEntries = actualDirectoryEntries(relativePath);
            if (!expectedEntries.equals(actualEntries)) {
                String expectedHash = StructureHash.sha256(
                        String.join("\n", expectedEntries).getBytes(StandardCharsets.UTF_8));
                String actualHash = StructureHash.sha256(
                        String.join("\n", actualEntries).getBytes(StandardCharsets.UTF_8));
                conflicts.add(StructureWriteResult.Conflict.staleReadSet(
                        relativePath,
                        expectedHash,
                        actualHash,
                        "Read-set directory membership changed"));
            }
        } catch (IOException | RuntimeException exception) {
            conflicts.add(StructureWriteResult.Conflict.staleReadSet(
                    relativePath,
                    "",
                    "",
                    "Cannot verify read-set directory: " + describe(exception)));
        }
    }

    private List<String> actualDirectoryEntries(String relativePath) throws IOException {
        Path directory = paths.resolveTarget(relativePath);
        if (!files.exists(directory)) {
            return List.of();
        }
        if (!files.isDirectory(directory)) {
            throw new IOException("Read-set directory is not a directory: " + relativePath);
        }
        ArrayList<String> entries = new ArrayList<>();
        try (Stream<Path> walked = Files.walk(directory)) {
            Iterator<Path> iterator = walked.iterator();
            while (iterator.hasNext()) {
                Path path = iterator.next();
                if (path.equals(directory)) {
                    continue;
                }
                if (Files.isSymbolicLink(path)) {
                    throw new IOException("Read-set directory contains a symbolic link: " + path);
                }
                if (Files.isDirectory(path, LinkOption.NOFOLLOW_LINKS)) {
                    continue;
                }
                if (!Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS)) {
                    throw new IOException("Read-set directory contains a non-file entry: " + path);
                }
                entries.add(paths.relativize(path));
                if (entries.size() > StructureTransactionReadSet.MAX_ENTRIES) {
                    throw new IOException("Read-set directory exceeds "
                            + StructureTransactionReadSet.MAX_ENTRIES + " entries");
                }
            }
        }
        Collections.sort(entries);
        return List.copyOf(entries);
    }

    private static String sha256ReadSetTarget(Path target) throws IOException {
        try (InputStream input = Files.newInputStream(
                target,
                StandardOpenOption.READ,
                LinkOption.NOFOLLOW_LINKS)) {
            return StructureHash.sha256(new BoundedReadSetInputStream(input));
        }
    }

    private static String describe(Throwable throwable) {
        String message = throwable.getMessage();
        return message == null || message.isBlank() ? throwable.getClass().getSimpleName() : message;
    }

    private static final class BoundedReadSetInputStream extends InputStream {
        private final InputStream delegate;
        private long consumed;

        private BoundedReadSetInputStream(InputStream delegate) {
            this.delegate = delegate;
        }

        @Override
        public int read() throws IOException {
            int value = delegate.read();
            if (value >= 0) {
                recordBytes(1L);
            }
            return value;
        }

        @Override
        public int read(byte[] buffer, int offset, int length) throws IOException {
            int read = delegate.read(buffer, offset, length);
            if (read > 0) {
                recordBytes(read);
            }
            return read;
        }

        private void recordBytes(long bytes) throws IOException {
            consumed = Math.addExact(consumed, bytes);
            if (consumed > MAX_VERIFIED_READ_FILE_BYTES) {
                throw new IOException("Verified read-set file exceeds "
                        + MAX_VERIFIED_READ_FILE_BYTES + " bytes");
            }
        }
    }
}
