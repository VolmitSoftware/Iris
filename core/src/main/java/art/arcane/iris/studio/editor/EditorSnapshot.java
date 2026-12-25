package art.arcane.iris.studio.editor;

import art.arcane.iris.pack.PackDirectoryResolver;
import com.google.gson.JsonObject;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** Only authoring resources cross the link. No world directory, workspace metadata or plugin settings. */
record EditorSnapshot(Path root, String key) {
    private static final Set<String> JSON = Set.of("biomes", "caves", "expressions", "procedural", "loot",
            "dimensions", "entities", "blocks", "structures", "generators",
            "image-maps", "spawners", "regions", "markers", "doors", "snippet");

    static EditorSnapshot select(Path workspace, String key) throws IOException {
        if (!key.matches("[a-z0-9_-]{1,64}")) throw new IOException("Choose a pack key.");
        Path base = workspace.toRealPath();
        Path root = base.resolve(key);
        if (!Files.isDirectory(root, LinkOption.NOFOLLOW_LINKS) ||
                !Files.isDirectory(root.resolve("dimensions"), LinkOption.NOFOLLOW_LINKS) ||
                !Files.isRegularFile(root.resolve("dimensions/" + key + ".json"), LinkOption.NOFOLLOW_LINKS)) {
            throw new IOException("Choose an installed authoring pack with a matching dimension key.");
        }
        return new EditorSnapshot(root, key);
    }

    boolean include(Path path) {
        if (PackDirectoryResolver.containsHiddenPathSegment(root, path)) return false;
        Path relative = root.relativize(path);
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

    private List<Path> files() throws IOException {
        if (!Files.isDirectory(root, LinkOption.NOFOLLOW_LINKS)) throw new IOException("Pack moved");
        PackDirectoryResolver.requireSafePackTree(root.toFile());
        try (var paths = Files.walk(root)) {
            return paths.filter(this::include).filter(p -> Files.isRegularFile(p, LinkOption.NOFOLLOW_LINKS)).sorted().toList();
        }
    }

    JsonObject read() throws IOException {
        List<Path> paths = files();
        if (!paths.contains(root.resolve("dimensions/" + key + ".json"))) throw new IOException("Dimension moved");
        var revisions = new java.util.ArrayList<java.nio.file.attribute.BasicFileAttributes>();
        byte[] archive;
        try (var zip = new LinkArchive()) {
            for (Path path : paths) {
                var stamp = attributes(path);
                revisions.add(stamp);
                try (var in = Files.newInputStream(path, LinkOption.NOFOLLOW_LINKS)) {
                    zip.put(key + "/" + root.relativize(path).toString().replace(java.io.File.separatorChar, '/'), in, stamp.size());
                }
            }
            archive = zip.finish();
        }
        if (!paths.equals(files())) throw new IOException("Pack changed");
        for (int i = 0; i < paths.size(); i++) {
            var before = revisions.get(i);
            var after = attributes(paths.get(i));
            if (!before.lastModifiedTime().equals(after.lastModifiedTime()) || before.size() != after.size()
                    || !java.util.Objects.equals(before.fileKey(), after.fileKey())) throw new IOException("Pack changed");
        }
        var result = new JsonObject();
        result.addProperty("pack", key);
        result.addProperty("revision", digest(archive));
        result.addProperty("archive", Base64.getEncoder().encodeToString(archive));
        return result;
    }

    private static java.nio.file.attribute.BasicFileAttributes attributes(Path file) throws IOException {
        return Files.readAttributes(file, java.nio.file.attribute.BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
    }

    static String digest(byte[] data) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(data));
        } catch (NoSuchAlgorithmException impossible) {
            throw new AssertionError(impossible);
        }
    }
}
