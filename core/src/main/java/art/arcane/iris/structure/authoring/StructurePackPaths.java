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
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.UUID;

/** Resolves paths inside a structure pack without escaping it or following symbolic links. */
final class StructurePackPaths {
    static final int MAX_STATE_BYTES = 64 * 1024 * 1024;
    private static final String STAGING_RELATIVE_PATH = ".iris/structure-staging";
    private static final String PROCESS_LOCK_RELATIVE_PATH = ".iris/structure-authoring.lock";

    private final Path packRoot;

    StructurePackPaths(Path packRoot) {
        this.packRoot = packRoot;
    }

    static Path canonicalPackRoot(Path root) {
        Path normalized = root.toAbsolutePath().normalize();
        if (!Files.exists(normalized)) {
            return normalized;
        }
        try {
            return normalized.toRealPath();
        } catch (IOException e) {
            throw new IllegalArgumentException("Unable to resolve the structure pack root " + normalized, e);
        }
    }

    static byte[] readBounded(Path path, int maxBytes, String purpose) throws IOException {
        byte[] content;
        try (InputStream input = Files.newInputStream(
                path,
                StandardOpenOption.READ,
                LinkOption.NOFOLLOW_LINKS
        )) {
            content = input.readNBytes(maxBytes + 1);
        }
        if (content.length > maxBytes) {
            throw new IOException(purpose + " exceeds " + maxBytes + " bytes");
        }
        return content;
    }

    /** Reads a manifest or journal, which are bounded by {@link #MAX_STATE_BYTES}. */
    static byte[] readState(Path path, String purpose) throws IOException {
        return readBounded(path, MAX_STATE_BYTES, purpose);
    }

    Path packRoot() {
        return packRoot;
    }

    Path resolveTarget(String relativePath) {
        return resolveWithin(packRoot, relativePath, "Resource path escapes the pack root: ");
    }

    Path resolveTransactionPath(Path root, String relativePath) {
        return resolveWithin(root, relativePath, "Transaction path escapes its root: ");
    }

    Path stagingRoot() {
        return resolveWithin(packRoot, STAGING_RELATIVE_PATH, "Structure staging path escapes the pack root: ");
    }

    Path transactionRoot(UUID transactionId) {
        return stagingRoot().resolve(transactionId.toString()).normalize();
    }

    Path processLock() {
        return resolveWithin(
                packRoot,
                PROCESS_LOCK_RELATIVE_PATH,
                "Structure authoring lock path escapes the pack root: "
        );
    }

    String relativize(Path path) {
        return packRoot.relativize(path.toAbsolutePath().normalize()).toString().replace('\\', '/');
    }

    void rejectSymbolicLinks(Path root, Path target) {
        Path current = root;
        Path relative = root.relativize(target);
        for (Path segment : relative) {
            current = current.resolve(segment);
            if (Files.exists(current, LinkOption.NOFOLLOW_LINKS) && Files.isSymbolicLink(current)) {
                throw new IllegalArgumentException("Structure authoring path contains a symbolic link: " + current);
            }
        }
    }

    private Path resolveWithin(Path root, String relativePath, String errorPrefix) {
        Path target = root.resolve(relativePath).normalize();
        if (!target.startsWith(root) || target.equals(root)) {
            throw new IllegalArgumentException(errorPrefix + relativePath);
        }
        rejectSymbolicLinks(root, target);
        return target;
    }
}
