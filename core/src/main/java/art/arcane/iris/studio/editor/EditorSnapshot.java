package art.arcane.iris.studio.editor;

import art.arcane.iris.pack.PackDirectoryResolver;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.NavigableMap;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Stream;

/** Only authoring resources cross the link. No world directory, workspace metadata or plugin settings. */
record EditorSnapshot(Path root, String key) {
    private static final Set<String> JSON = Set.of("biomes", "caves", "expressions", "procedural", "loot",
            "dimensions", "entities", "blocks", "structures", "generators",
            "image-maps", "spawners", "regions", "markers", "doors", "snippet");

    /** The installed authoring pack with that key, which has a dimension of the same name. */
    static Optional<EditorSnapshot> find(Path workspace, String key) throws IOException {
        if (!key.matches("[a-z0-9_-]{1,64}") || !Files.isDirectory(workspace)) {
            return Optional.empty();
        }
        EditorSnapshot pack = new EditorSnapshot(workspace.toRealPath().resolve(key), key);
        boolean installed = Files.isDirectory(pack.root, LinkOption.NOFOLLOW_LINKS)
                && Files.isDirectory(pack.root.resolve("dimensions"), LinkOption.NOFOLLOW_LINKS)
                && Files.isRegularFile(pack.root.resolve(pack.dimension()), LinkOption.NOFOLLOW_LINKS);
        return installed ? Optional.of(pack) : Optional.empty();
    }

    /** Every pack {@link #find} accepts, by name. */
    static List<EditorSnapshot> all(Path workspace) throws IOException {
        List<EditorSnapshot> packs = new ArrayList<>();
        if (!Files.isDirectory(workspace)) {
            return packs;
        }
        List<String> names;
        try (Stream<Path> entries = Files.list(workspace)) {
            names = entries.map(entry -> entry.getFileName().toString()).sorted().toList();
        }
        for (String name : names) {
            find(workspace, name).ifPresent(packs::add);
        }
        return packs;
    }

    String dimension() {
        return "dimensions/" + key + ".json";
    }

    boolean include(Path path) {
        if (PackDirectoryResolver.containsHiddenPathSegment(root, path)) return false;
        return authoringFile(root.relativize(path));
    }

    private static boolean authoringFile(Path relative) {
        if (relative.getNameCount() < 2) return false;
        String file = relative.getFileName().toString().toLowerCase(Locale.ROOT);
        if (file.startsWith("service-account") || file.contains("firebase-adminsdk")) return false;
        String folder = relative.getName(0).toString();
        return switch (folder) {
            case "images" -> file.endsWith(".png");
            case "objects" -> file.endsWith(".iob");
            default -> JSON.contains(folder) && file.endsWith(".json");
        };
    }

    /** Whether a file of the pack is of that kind. {@link #include} takes endings in any case, and so does a disk that ignores it. */
    static boolean ends(String path, String ending) {
        return path.toLowerCase(Locale.ROOT).endsWith(ending);
    }

    /** The files Studio sees by their path, with "/" on every system. Fails on a link or a special file in the pack. */
    NavigableMap<String, BasicFileAttributes> files() throws IOException {
        NavigableMap<String, BasicFileAttributes> files = new TreeMap<>();
        Files.walkFileTree(root, new SimpleFileVisitor<>() {
            @Override
            public FileVisitResult preVisitDirectory(Path directory, BasicFileAttributes attributes) {
                boolean hidden = !directory.equals(root) && PackDirectoryResolver.isHiddenName(directory.getFileName().toString());
                return hidden ? FileVisitResult.SKIP_SUBTREE : FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult visitFile(Path file, BasicFileAttributes attributes) throws IOException {
                if (!attributes.isRegularFile()) {
                    throw new IOException("The pack holds a link or a special file: " + file);
                }
                // The walk already skipped hidden directories and never followed links.
                Path relative = root.relativize(file);
                if (!PackDirectoryResolver.isHiddenName(file.getFileName().toString()) && authoringFile(relative)) {
                    files.put(relative.toString().replace(File.separatorChar, '/'), attributes);
                }
                return FileVisitResult.CONTINUE;
            }
        });
        return files;
    }

    /** The file at a path that {@link LinkArchive#isPath} accepts, when the pack has it and Studio may see it. */
    Optional<Path> file(String path) throws IOException {
        try {
            Path file = root.resolve(path);
            // The real path differs when a folder is a link, and in a wrong case where the disk ignores case.
            return include(file) && Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS) && file.toRealPath().toString().equals(file.toString())
                    ? Optional.of(file) : Optional.empty();
        } catch (InvalidPathException malformed) {
            return Optional.empty();
        }
    }

    static String digest(byte[] data) {
        return HexFormat.of().formatHex(sha256().digest(data));
    }

    static String digest(Path file) throws IOException {
        return digest(file, new byte[16384]);
    }

    static String digest(Path file, byte[] buffer) throws IOException {
        MessageDigest digest = sha256();
        try (InputStream in = Files.newInputStream(file, LinkOption.NOFOLLOW_LINKS)) {
            for (int read; (read = in.read(buffer)) != -1; ) {
                digest.update(buffer, 0, read);
            }
        }
        return HexFormat.of().formatHex(digest.digest());
    }

    static MessageDigest sha256() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException impossible) {
            throw new AssertionError(impossible);
        }
    }
}
