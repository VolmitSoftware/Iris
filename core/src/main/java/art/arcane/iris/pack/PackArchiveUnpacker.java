package art.arcane.iris.pack;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.HashSet;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipInputStream;

/**
 * Extracts a downloaded pack archive into a directory, refusing archives that are oversized, overfull, empty,
 * expand past the safety limits, or carry paths that collide or escape the extraction root.
 */
final class PackArchiveUnpacker {
    private static final int COPY_BUFFER_BYTES = 8192;

    private final Path root;
    private final PackDownloader.ArchiveLimits safety;
    private final PackDownloader.DownloadCancellation cancellation;
    private final Set<String> paths = new HashSet<>();
    private final byte[] buffer = new byte[COPY_BUFFER_BYTES];
    private int entryCount;
    private long expandedBytes;

    private PackArchiveUnpacker(Path root, PackDownloader.ArchiveLimits safety,
                                PackDownloader.DownloadCancellation cancellation) {
        this.root = root;
        this.safety = safety;
        this.cancellation = cancellation;
    }

    static void unpack(Path archive, Path destination, PackDownloader.ArchiveLimits limits,
                       PackDownloader.DownloadCancellation cancellation) throws IOException {
        Path source = Objects.requireNonNull(archive, "archive").toAbsolutePath().normalize();
        Path root = Objects.requireNonNull(destination, "destination").toAbsolutePath().normalize();
        PackDownloader.ArchiveLimits safety = Objects.requireNonNull(limits, "limits");
        PackDownloader.checkpoint(cancellation);
        requireSafeArchive(source, safety);
        prepareRoot(root);
        PackArchiveUnpacker unpacker = new PackArchiveUnpacker(root, safety, cancellation);
        unpacker.extractAll(source);
        if (unpacker.entryCount == 0) {
            throw new IOException("Pack archive is empty.");
        }
    }

    private static void requireSafeArchive(Path source, PackDownloader.ArchiveLimits safety) throws IOException {
        if (Files.isSymbolicLink(source) || !Files.isRegularFile(source, LinkOption.NOFOLLOW_LINKS)) {
            throw new IOException("Pack archive is missing or unsafe: " + source);
        }
        if (Files.size(source) > safety.maxArchiveBytes()) {
            throw new IOException("Pack archive exceeds the compressed size limit.");
        }
        try (ZipFile directory = new ZipFile(source.toFile())) {
            if (directory.size() > safety.maxEntries()) {
                throw new IOException("Pack archive contains too many entries.");
            }
        }
    }

    private static void prepareRoot(Path root) throws IOException {
        if (Files.exists(root, LinkOption.NOFOLLOW_LINKS) && !Files.isDirectory(root, LinkOption.NOFOLLOW_LINKS)) {
            throw new IOException("Pack extraction target is not a directory: " + root);
        }
        Files.createDirectories(root);
        if (Files.isSymbolicLink(root)) {
            throw new IOException("Pack extraction target is unsafe: " + root);
        }
    }

    private void extractAll(Path source) throws IOException {
        try (InputStream input = Files.newInputStream(source); ZipInputStream zip = new ZipInputStream(input)) {
            ZipEntry entry;
            while ((entry = zip.getNextEntry()) != null) {
                extract(zip, entry);
                zip.closeEntry();
            }
        }
    }

    private void extract(ZipInputStream zip, ZipEntry entry) throws IOException {
        PackDownloader.checkpoint(cancellation);
        entryCount++;
        if (entryCount > safety.maxEntries()) {
            throw new IOException("Pack archive contains too many entries.");
        }
        String normalizedName = normalizeArchiveEntry(entry.getName());
        String collisionKey = normalizedName.toLowerCase(Locale.ROOT);
        if (!paths.add(collisionKey)) {
            throw new IOException("Pack archive contains a duplicate path: " + normalizedName);
        }
        Path output = root.resolve(normalizedName).normalize();
        if (!output.startsWith(root)) {
            throw new IOException("Pack archive entry escapes extraction: " + entry.getName());
        }
        if (entry.isDirectory()) {
            Files.createDirectories(output);
            return;
        }
        if (entry.getSize() > safety.maxEntryBytes()) {
            throw new IOException("Pack archive entry exceeds the file size limit: " + normalizedName);
        }
        Files.createDirectories(output.getParent());
        copyEntry(zip, output, normalizedName);
    }

    /** Counts the bytes actually inflated, since an entry's declared size can lie. */
    private void copyEntry(ZipInputStream zip, Path output, String normalizedName) throws IOException {
        long entryBytes = 0L;
        try (OutputStream file = Files.newOutputStream(output, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE)) {
            int read;
            while ((read = zip.read(buffer)) != -1) {
                PackDownloader.checkpoint(cancellation);
                if (read == 0) {
                    continue;
                }
                entryBytes += read;
                expandedBytes += read;
                if (entryBytes > safety.maxEntryBytes()) {
                    throw new IOException("Pack archive entry exceeds the file size limit: " + normalizedName);
                }
                if (expandedBytes > safety.maxExpandedBytes()) {
                    throw new IOException("Pack archive expands beyond the safety limit.");
                }
                file.write(buffer, 0, read);
            }
        }
    }

    private static String normalizeArchiveEntry(String rawName) throws IOException {
        if (rawName == null || rawName.isBlank() || rawName.indexOf('\0') >= 0
                || rawName.startsWith("/") || rawName.startsWith("\\")) {
            throw new IOException("Pack archive contains an invalid path.");
        }
        String slashNormalized = rawName.replace('\\', '/');
        if (slashNormalized.matches("^[A-Za-z]:.*")) {
            throw new IOException("Pack archive contains an unsafe path: " + rawName);
        }
        Path normalized = Path.of(slashNormalized).normalize();
        String result = normalized.toString().replace('\\', '/');
        if (normalized.isAbsolute() || normalized.startsWith("..") || result.isBlank() || ".".equals(result)) {
            throw new IOException("Pack archive contains an unsafe path: " + rawName);
        }
        return result;
    }
}
