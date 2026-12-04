package art.arcane.iris.pack.datapack;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileStore;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Iterator;
import java.util.List;
import java.util.stream.Stream;

/**
 * SHA-256 over a managed datapack's tree: each entry in relative-path order as its kind, its path and, for files, its
 * size and bytes. The ownership marker and Finder metadata are left out. Ownership markers persist this hash, so its
 * byte layout must not change.
 */
final class DatapackContentHash {
    private static final byte DIRECTORY_KIND = 1;
    private static final byte FILE_KIND = 2;

    private final MessageDigest digest;
    private final Path rootPath;
    private final FileStore rootStore;
    private final byte[] buffer = new byte[DatapackOwnership.HASH_BUFFER_BYTES];
    private long totalBytes;

    private DatapackContentHash(MessageDigest digest, Path rootPath, FileStore rootStore) {
        this.digest = digest;
        this.rootPath = rootPath;
        this.rootStore = rootStore;
    }

    static String of(File root) throws IOException {
        MessageDigest digest;
        try {
            digest = MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException e) {
            throw new IOException("SHA-256 algorithm unavailable", e);
        }
        Path rootPath = root.toPath().toAbsolutePath().normalize();
        DatapackContentHash hash = new DatapackContentHash(digest, rootPath, Files.getFileStore(rootPath));
        List<Path> entries = hash.managedEntries();
        for (Path entry : entries) {
            hash.add(entry);
        }
        return DatapackSupport.hex(digest.digest());
    }

    private List<Path> managedEntries() throws IOException {
        Path rootMarker = rootPath.resolve(DatapackOwnership.OWNERSHIP_MARKER);
        List<Path> entries = new ArrayList<>();
        try (Stream<Path> paths = Files.walk(rootPath)) {
            Iterator<Path> iterator = paths.iterator();
            int pathCount = 0;
            while (iterator.hasNext()) {
                Path path = iterator.next();
                if (path.equals(rootPath) || path.equals(rootMarker)) {
                    continue;
                }
                if (DatapackOwnership.isFinderMetadata(path)) {
                    requireRegularFinderMetadata(path);
                    continue;
                }
                pathCount++;
                if (pathCount > DatapackOwnership.MAX_MANAGED_PATHS) {
                    throw new IOException("Datapack contains more than " + DatapackOwnership.MAX_MANAGED_PATHS + " paths");
                }
                requireSupportedEntry(path);
                entries.add(path);
            }
        }
        entries.sort(Comparator.comparing(path -> rootPath.relativize(path).toString()));
        return entries;
    }

    private static void requireRegularFinderMetadata(Path path) throws IOException {
        if (Files.isSymbolicLink(path)
                || !Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS)) {
            throw new IOException("Suspicious Finder metadata in datapack: " + path);
        }
    }

    private static void requireSupportedEntry(Path path) throws IOException {
        if (Files.isSymbolicLink(path)) {
            throw new IOException("Datapack contains a symbolic link: " + path);
        }
        if (!Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS)
                && !Files.isDirectory(path, LinkOption.NOFOLLOW_LINKS)) {
            throw new IOException("Datapack contains an unsupported filesystem entry: " + path);
        }
    }

    private void add(Path entry) throws IOException {
        String relative = rootPath.relativize(entry).toString().replace(File.separatorChar, '/');
        byte[] relativeBytes = relative.getBytes(StandardCharsets.UTF_8);
        BasicFileAttributes attributes = Files.readAttributes(
                entry,
                BasicFileAttributes.class,
                LinkOption.NOFOLLOW_LINKS
        );
        if (attributes.isSymbolicLink()
                || attributes.isOther()
                || !attributes.isDirectory() && !attributes.isRegularFile()) {
            throw new IOException("Datapack entry changed while hashing: " + relative);
        }
        if (!DatapackScratchRecovery.sameScratchVolume(rootPath, rootStore, entry, Files.getFileStore(entry))) {
            throw new IOException("Datapack entry crosses a filesystem boundary: " + entry);
        }
        boolean directory = attributes.isDirectory();
        digest.update(directory ? DIRECTORY_KIND : FILE_KIND);
        DatapackSupport.updateDigestInt(digest, relativeBytes.length);
        digest.update(relativeBytes);
        if (!directory) {
            addFileContent(entry, relative, attributes.size());
        }
    }

    /** Hashes the file's declared size and bytes, failing if it grows, shrinks or the total budget is exceeded. */
    private void addFileContent(Path entry, String relative, long expectedBytes) throws IOException {
        if (expectedBytes > DatapackArchive.MAX_ENTRY_BYTES) {
            throw new IOException("Datapack file exceeds " + DatapackArchive.MAX_ENTRY_BYTES + " bytes: " + relative);
        }
        totalBytes += expectedBytes;
        if (totalBytes > DatapackArchive.MAX_EXPANDED_BYTES) {
            throw new IOException("Datapack contents exceed " + DatapackArchive.MAX_EXPANDED_BYTES + " bytes");
        }
        DatapackSupport.updateDigestLong(digest, expectedBytes);
        long entryBytes = 0;
        try (InputStream input = Files.newInputStream(
                entry,
                StandardOpenOption.READ,
                LinkOption.NOFOLLOW_LINKS
        )) {
            int length;
            while ((length = input.read(buffer)) > 0) {
                entryBytes += length;
                if (entryBytes > expectedBytes) {
                    throw new IOException("Datapack file changed while hashing: " + relative);
                }
                digest.update(buffer, 0, length);
            }
        }
        if (entryBytes != expectedBytes) {
            throw new IOException("Datapack file changed while hashing: " + relative);
        }
    }
}
