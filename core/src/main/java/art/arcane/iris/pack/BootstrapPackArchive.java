package art.arcane.iris.pack;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/** Reads release pack archives within entry count and expanded size limits, refusing paths that escape the pack. */
final class BootstrapPackArchive {
    private static final int MAX_ARCHIVE_ENTRIES = 100_000;
    private static final long MAX_EXPANDED_BYTES = 2L * 1024L * 1024L * 1024L;

    private BootstrapPackArchive() {
    }

    /** Whether the archive is non-empty, within the limits, and holds the dimension the pack requires. */
    static boolean isValid(Path archive, DefaultPackBootstrapProvisioner.PackSpec spec) throws IOException {
        ArchiveBudget budget = new ArchiveBudget(spec);
        boolean dimensionFound = false;
        Set<String> paths = new HashSet<>();
        try (InputStream input = Files.newInputStream(archive); ZipInputStream zip = new ZipInputStream(input)) {
            ZipEntry entry;
            while ((entry = zip.getNextEntry()) != null) {
                budget.countEntry();
                String name = normalizedZipEntry(entry.getName());
                if (!paths.add(name)) {
                    throw new IOException("Iris " + spec.key() + " release archive contains duplicate path " + name);
                }
                String requiredDimension = "dimensions/" + spec.requiredDimension() + ".json";
                if (name.equals(requiredDimension) || name.endsWith("/" + requiredDimension)) {
                    dimensionFound = true;
                }
                if (!entry.isDirectory()) {
                    byte[] buffer = new byte[8192];
                    int read;
                    while ((read = zip.read(buffer)) >= 0) {
                        budget.countExpandedBytes(read);
                    }
                }
                zip.closeEntry();
            }
        }
        return budget.hasEntries() && dimensionFound;
    }

    /** Extracts the archive and returns the pack root inside it: the extraction folder or its single pack child. */
    static Path extract(Path archive, Path extractionRoot, DefaultPackBootstrapProvisioner.PackSpec spec)
            throws IOException {
        if (archive == null) {
            throw new IOException("Cached Iris " + spec.key() + " release archive is unavailable for required pack rebuild");
        }
        ArchiveBudget budget = new ArchiveBudget(spec);
        try (InputStream input = Files.newInputStream(archive); ZipInputStream zip = new ZipInputStream(input)) {
            ZipEntry entry;
            while ((entry = zip.getNextEntry()) != null) {
                budget.countEntry();
                String name = normalizedZipEntry(entry.getName());
                Path output = extractionRoot.resolve(name).normalize();
                if (!output.startsWith(extractionRoot)) {
                    throw new IOException("Unsafe path in Iris " + spec.key() + " release archive: " + entry.getName());
                }
                if (entry.isDirectory()) {
                    Files.createDirectories(output);
                } else {
                    Files.createDirectories(output.getParent());
                    try (OutputStream file = Files.newOutputStream(output)) {
                        byte[] buffer = new byte[8192];
                        int read;
                        while ((read = zip.read(buffer)) >= 0) {
                            budget.countExpandedBytes(read);
                            file.write(buffer, 0, read);
                        }
                    }
                }
                zip.closeEntry();
            }
        }
        return packRootOf(extractionRoot, spec);
    }

    private static Path packRootOf(Path extractionRoot, DefaultPackBootstrapProvisioner.PackSpec spec)
            throws IOException {
        if (BootstrapLayout.isPackRoot(extractionRoot, spec)) {
            return extractionRoot;
        }
        List<Path> candidates = new ArrayList<>();
        try (DirectoryStream<Path> children = Files.newDirectoryStream(extractionRoot)) {
            for (Path child : children) {
                if (Files.isDirectory(child) && BootstrapLayout.isPackRoot(child, spec)) {
                    candidates.add(child);
                }
            }
        }
        if (candidates.size() != 1) {
            throw new IOException("Iris " + spec.key() + " release archive has an invalid root layout");
        }
        return candidates.getFirst();
    }

    /** Copies a download, refusing one larger than the limit. */
    static void copyLimited(
            InputStream input,
            OutputStream output,
            long limit,
            DefaultPackBootstrapProvisioner.PackSpec spec
    ) throws IOException {
        byte[] buffer = new byte[8192];
        long total = 0L;
        int read;
        while ((read = input.read(buffer)) >= 0) {
            total += read;
            if (total > limit) {
                throw new IOException("Iris " + spec.key() + " release archive exceeds the download size limit");
            }
            output.write(buffer, 0, read);
        }
    }

    private static String normalizedZipEntry(String raw) throws IOException {
        if (raw == null || raw.isBlank() || raw.indexOf('\0') >= 0 || raw.startsWith("/") || raw.startsWith("\\")) {
            throw new IOException("Invalid path in Iris bootstrap pack archive");
        }
        String normalized = raw.replace('\\', '/');
        Path path = Path.of(normalized).normalize();
        if (path.isAbsolute() || path.startsWith("..") || normalized.matches("^[A-Za-z]:.*")) {
            throw new IOException("Unsafe path in Iris bootstrap pack archive: " + raw);
        }
        return path.toString().replace('\\', '/');
    }

    /** Counts entries and expanded bytes across one archive read, refusing archives beyond the safety limits. */
    private static final class ArchiveBudget {
        private final DefaultPackBootstrapProvisioner.PackSpec spec;
        private int entries;
        private long expandedBytes;

        private ArchiveBudget(DefaultPackBootstrapProvisioner.PackSpec spec) {
            this.spec = spec;
        }

        private void countEntry() throws IOException {
            entries++;
            if (entries > MAX_ARCHIVE_ENTRIES) {
                throw new IOException("Iris " + spec.key() + " release archive contains too many entries");
            }
        }

        private void countExpandedBytes(int read) throws IOException {
            expandedBytes += read;
            if (expandedBytes > MAX_EXPANDED_BYTES) {
                throw new IOException("Iris " + spec.key() + " release archive expands beyond the safety limit");
            }
        }

        private boolean hasEntries() {
            return entries > 0;
        }
    }
}
