package art.arcane.iris.world.history;

import art.arcane.iris.spi.IrisLogging;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;

import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The {@code iris/generation/semantics} directory of one dimension: its file names, the safety checks on the path
 * leading to it, and listing the shard, pointer and journal files it holds.
 */
final class SemanticShardDirectory {
    static final String CATALOG_FILE_NAME = "index.isix";
    private static final String SHARD_SUFFIX = ".isem";
    private static final String POINTER_SUFFIX = ".isix";
    private static final String JOURNAL_SUFFIX = ".iswal";
    private static final String POINTER_GLOB = "r.*" + POINTER_SUFFIX;
    private static final Pattern SHARD_FILE_PATTERN = Pattern.compile(
            "r\\.(-?[0-9]+)\\.(-?[0-9]+)\\.([0-9a-f]{64})\\.isem"
    );
    private static final Pattern POINTER_FILE_PATTERN = Pattern.compile("r\\.(-?[0-9]+)\\.(-?[0-9]+)\\.isix");
    private static final Pattern JOURNAL_FILE_PATTERN = Pattern.compile("r\\.(-?[0-9]+)\\.(-?[0-9]+)\\.iswal");
    private static final int HASH_GROUP = 3;
    private static final String SHARD_LABEL = "Generation semantic shard";
    private static final String POINTER_LABEL = "Generation semantic shard pointer";

    private final Path dimensionRoot;
    private final Path directory;

    SemanticShardDirectory(Path dimensionRoot) {
        this.dimensionRoot = dimensionRoot.toAbsolutePath().normalize();
        directory = this.dimensionRoot.resolve("iris").resolve("generation").resolve("semantics");
    }

    @FunctionalInterface
    private interface CanonicalName {
        String of(int regionX, int regionZ, Matcher matcher);
    }

    static String shardFileName(int regionX, int regionZ, String hash) {
        return "r." + regionX + "." + regionZ + "." + hash + SHARD_SUFFIX;
    }

    static String pointerFileName(int regionX, int regionZ) {
        return "r." + regionX + "." + regionZ + POINTER_SUFFIX;
    }

    static String journalFileName(int regionX, int regionZ) {
        return "r." + regionX + "." + regionZ + JOURNAL_SUFFIX;
    }

    Path path() {
        return directory;
    }

    Path shard(int regionX, int regionZ, String hash) {
        return directory.resolve(shardFileName(regionX, regionZ, hash));
    }

    Path pointer(int regionX, int regionZ) {
        return directory.resolve(pointerFileName(regionX, regionZ));
    }

    Path journal(int regionX, int regionZ) {
        return directory.resolve(journalFileName(regionX, regionZ));
    }

    Path catalog() {
        return directory.resolve(CATALOG_FILE_NAME);
    }

    /** False when nothing has been stored yet; throws when an existing part of the storage path is unsafe. */
    boolean existsSafely() throws IOException {
        validateDimensionRoot();
        validateStorageAncestors();
        if (!Files.exists(directory, LinkOption.NOFOLLOW_LINKS)) {
            return false;
        }
        if (!Files.isDirectory(directory, LinkOption.NOFOLLOW_LINKS)) {
            throw unsafeDirectory(directory);
        }
        return true;
    }

    void ensureCreated() throws IOException {
        validateDimensionRoot();
        Path irisDirectory = ensureChildDirectory(dimensionRoot, "iris");
        Path generationDirectory = ensureChildDirectory(irisDirectory, "generation");
        Path semanticsDirectory = ensureChildDirectory(generationDirectory, "semantics");
        if (!semanticsDirectory.equals(directory)) {
            throw new IOException("Generation semantic index resolved outside its storage path: " + semanticsDirectory);
        }
    }

    List<Path> shardFiles() throws IOException {
        List<Path> shardFiles = sortedFiles("*" + SHARD_SUFFIX);
        for (Path file : shardFiles) {
            requireRegularFile(file, SHARD_LABEL);
            requireCanonicalName(file, SHARD_FILE_PATTERN, SHARD_LABEL,
                    (regionX, regionZ, matcher) -> shardFileName(regionX, regionZ, matcher.group(HASH_GROUP)));
        }
        return shardFiles;
    }

    List<Path> pointerFiles() throws IOException {
        List<Path> pointerFiles = sortedFiles(POINTER_GLOB);
        for (Path file : pointerFiles) {
            requireRegularFile(file, POINTER_LABEL);
            requireCanonicalName(file, POINTER_FILE_PATTERN, POINTER_LABEL,
                    (regionX, regionZ, matcher) -> pointerFileName(regionX, regionZ));
        }
        return pointerFiles;
    }

    Long2ObjectOpenHashMap<Path> journals() throws IOException {
        Long2ObjectOpenHashMap<Path> journals = new Long2ObjectOpenHashMap<>();
        try (DirectoryStream<Path> stream = Files.newDirectoryStream(directory, "*" + JOURNAL_SUFFIX)) {
            for (Path file : stream) {
                long regionKey = journalRegion(file);
                if (journals.putIfAbsent(regionKey, file) != null) {
                    throw new IOException("Duplicate generation semantic journal region: " + file);
                }
            }
        }
        return journals;
    }

    void deleteUnreferencedShard(int regionX, int regionZ, String previousHash, String currentHash) {
        if (previousHash == null || previousHash.equals(currentHash)) {
            return;
        }
        Path unreferenced = shard(regionX, regionZ, previousHash);
        try {
            Files.deleteIfExists(unreferenced);
        } catch (IOException failure) {
            if (IrisLogging.warnOnce("generation-semantics-shard-delete",
                    "Could not delete the superseded generation semantics shard %s; stale shards accumulate on disk.",
                    unreferenced)) {
                IrisLogging.reportError("Could not delete the superseded generation semantics shard "
                        + unreferenced + ".", failure);
            }
        }
    }

    private List<Path> sortedFiles(String glob) throws IOException {
        List<Path> files = new ArrayList<>();
        try (DirectoryStream<Path> stream = Files.newDirectoryStream(directory, glob)) {
            for (Path file : stream) {
                files.add(file);
            }
        }
        files.sort(Comparator.comparing(path -> path.getFileName().toString()));
        return files;
    }

    private static long journalRegion(Path file) throws IOException {
        if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) {
            throw new IOException("Generation semantic journal is not a regular file: " + file);
        }
        Matcher matcher = JOURNAL_FILE_PATTERN.matcher(file.getFileName().toString());
        if (!matcher.matches()) {
            throw new IOException("Generation semantic journal has a noncanonical file name: " + file);
        }
        int regionX;
        int regionZ;
        try {
            regionX = Integer.parseInt(matcher.group(1));
            regionZ = Integer.parseInt(matcher.group(2));
        } catch (NumberFormatException error) {
            throw new IOException("Generation semantic journal has invalid coordinates: " + file, error);
        }
        SemanticShardCodec.requireRegionCoordinate(file, regionX);
        SemanticShardCodec.requireRegionCoordinate(file, regionZ);
        return RegionChunkGrid.packRegion(regionX, regionZ);
    }

    private static void requireRegularFile(Path file, String label) throws IOException {
        if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) {
            throw new IOException(label + " is not a regular file: " + file);
        }
    }

    private static void requireCanonicalName(
            Path file,
            Pattern pattern,
            String label,
            CanonicalName canonicalName
    ) throws IOException {
        String name = file.getFileName().toString();
        Matcher matcher = pattern.matcher(name);
        if (!matcher.matches()) {
            throw new IOException(label + " has a noncanonical file name: " + file);
        }
        try {
            int regionX = Integer.parseInt(matcher.group(1));
            int regionZ = Integer.parseInt(matcher.group(2));
            SemanticShardCodec.requireRegionCoordinate(file, regionX);
            SemanticShardCodec.requireRegionCoordinate(file, regionZ);
            if (!name.equals(canonicalName.of(regionX, regionZ, matcher))) {
                throw new IOException(label + " has a noncanonical file name: " + file);
            }
        } catch (NumberFormatException error) {
            throw new IOException(label + " has a noncanonical file name: " + file, error);
        }
    }

    private void validateDimensionRoot() throws IOException {
        if (!Files.isDirectory(dimensionRoot, LinkOption.NOFOLLOW_LINKS)) {
            throw new IOException("Dimension root is not a safe directory: " + dimensionRoot);
        }
    }

    private void validateStorageAncestors() throws IOException {
        Path irisDirectory = dimensionRoot.resolve("iris");
        if (!validateExistingDirectory(irisDirectory)) {
            return;
        }
        Path generationDirectory = irisDirectory.resolve("generation");
        if (!validateExistingDirectory(generationDirectory)) {
            return;
        }
        validateExistingDirectory(generationDirectory.resolve("semantics"));
    }

    private static boolean validateExistingDirectory(Path path) throws IOException {
        if (!Files.exists(path, LinkOption.NOFOLLOW_LINKS)) {
            return false;
        }
        if (!Files.isDirectory(path, LinkOption.NOFOLLOW_LINKS)) {
            throw unsafeDirectory(path);
        }
        return true;
    }

    private static Path ensureChildDirectory(Path parent, String name) throws IOException {
        Path child = parent.resolve(name);
        if (Files.exists(child, LinkOption.NOFOLLOW_LINKS)) {
            if (!Files.isDirectory(child, LinkOption.NOFOLLOW_LINKS)) {
                throw unsafeDirectory(child);
            }
            return child;
        }
        Files.createDirectory(child);
        if (!Files.isDirectory(child, LinkOption.NOFOLLOW_LINKS)) {
            throw unsafeDirectory(child);
        }
        return child;
    }

    private static IOException unsafeDirectory(Path path) {
        return new IOException("Generation semantic index path is not a safe directory: " + path);
    }
}
