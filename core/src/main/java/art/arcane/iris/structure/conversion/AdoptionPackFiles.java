package art.arcane.iris.structure.conversion;

import art.arcane.iris.structure.authoring.StructureHash;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.Iterator;
import java.util.List;
import java.util.TreeSet;
import java.util.stream.Stream;

/** Size-bounded reads of pack resources through paths that cannot leave the pack or follow a symbolic link. */
final class AdoptionPackFiles {
    private final Path root;
    private final IrisStructureAdoptionLimits limits;

    AdoptionPackFiles(Path root, IrisStructureAdoptionLimits limits) {
        this.root = root;
        this.limits = limits;
    }

    static Path canonicalRoot(Path root) {
        Path normalized = root.toAbsolutePath().normalize();
        if (!Files.exists(normalized)) {
            return normalized;
        }
        try {
            return normalized.toRealPath();
        } catch (IOException exception) {
            throw new IllegalArgumentException("Cannot resolve adoption pack root " + normalized, exception);
        }
    }

    Path root() {
        return root;
    }

    Path resolveSafe(String relativePath) {
        Path target = root.resolve(relativePath).normalize();
        if (!target.startsWith(root)) {
            throw new IllegalArgumentException("Resource path escapes the pack root: " + relativePath);
        }
        Path current = root;
        for (Path segment : root.relativize(target)) {
            current = current.resolve(segment);
            if (!Files.exists(current, LinkOption.NOFOLLOW_LINKS)) {
                continue;
            }
            if (Files.isSymbolicLink(current)) {
                throw new IllegalArgumentException("Resource path contains a symbolic link: " + current);
            }
            if (!current.equals(target) && !Files.isDirectory(current, LinkOption.NOFOLLOW_LINKS)) {
                throw new IllegalArgumentException("Resource path contains a non-directory parent: " + current);
            }
        }
        return target;
    }

    boolean exists(String relativePath) {
        return Files.exists(resolveSafe(relativePath), LinkOption.NOFOLLOW_LINKS);
    }

    HashedResource hash(String relativePath) throws IOException {
        return hash(relativePath, maximumBytesFor(relativePath));
    }

    HashedResource hash(String relativePath, int maximumBytes) throws IOException {
        byte[] content = read(relativePath, maximumBytes);
        return new HashedResource(content.length, StructureHash.sha256(content));
    }

    byte[] read(String relativePath) throws IOException {
        return read(relativePath, maximumBytesFor(relativePath));
    }

    byte[] read(String relativePath, int maximumBytes) throws IOException {
        Path resource = resolveRegularFile(relativePath);
        try (InputStream input = Files.newInputStream(
                resource,
                StandardOpenOption.READ,
                LinkOption.NOFOLLOW_LINKS)) {
            byte[] content = input.readNBytes(maximumBytes + 1);
            if (content.length > maximumBytes) {
                throw new IOException("Resource exceeds " + maximumBytes + " bytes");
            }
            return content;
        }
    }

    JsonObject readJsonObject(String relativePath) throws IOException {
        try {
            return JsonParser.parseString(
                    new String(read(relativePath, limits.maxJsonBytes()), StandardCharsets.UTF_8)).getAsJsonObject();
        } catch (RuntimeException exception) {
            throw new IOException("Cannot parse JSON resource " + relativePath, exception);
        }
    }

    /** Every file under the directory, sorted; empty when the directory does not exist. */
    List<String> snapshotDirectory(String relativePath) throws IOException {
        Path directory = resolveSafe(relativePath);
        // Symbolic links and special files are listed too: hashing each entry rejects them through resolveRegularFile.
        if (!Files.isDirectory(directory, LinkOption.NOFOLLOW_LINKS)) {
            return List.of();
        }
        TreeSet<String> entries = new TreeSet<>();
        try (Stream<Path> paths = Files.walk(directory)) {
            Iterator<Path> iterator = paths.iterator();
            while (iterator.hasNext()) {
                Path path = iterator.next();
                if (Files.isDirectory(path, LinkOption.NOFOLLOW_LINKS)) {
                    continue;
                }
                entries.add(relative(path));
                if (entries.size() > limits.maxResources()) {
                    throw new IOException("Snapshot directory exceeds " + limits.maxResources() + " resources");
                }
            }
        }
        return List.copyOf(entries);
    }

    private int maximumBytesFor(String relativePath) {
        return relativePath.endsWith(AdoptionResourceLayout.OBJECT_EXTENSION)
                ? limits.maxBinaryBytes()
                : limits.maxJsonBytes();
    }

    private Path resolveRegularFile(String relativePath) throws IOException {
        Path resource = resolveSafe(relativePath);
        if (!Files.isRegularFile(resource, LinkOption.NOFOLLOW_LINKS)) {
            throw new IOException("Resource is missing or not a regular file: " + relativePath);
        }
        return resource;
    }

    private String relative(Path path) {
        return root.relativize(path.toAbsolutePath().normalize()).toString().replace('\\', '/');
    }

    record HashedResource(long size, String contentHash) {
    }
}
