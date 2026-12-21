package art.arcane.iris.studio.editor;

import art.arcane.iris.pack.PackDirectoryResolver;
import com.google.gson.JsonObject;

import java.io.ByteArrayOutputStream;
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
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/** Only authoring resources cross the link. No world directory, workspace metadata or plugin settings. */
record EditorSnapshot(Path root, String key) {
    private static final Set<String> JSON = Set.of("biomes", "caves", "expressions", "procedural", "loot",
            "mods", "dimensions", "jigsaw-pools", "entities", "blocks", "structures", "generators",
            "jigsaw-pieces", "image-maps", "spawners", "regions", "markers", "snippet");
    private static final long MAX_SOURCE = 256L << 20;
    private static final int MAX_ARCHIVE = 48 << 20;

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

    private boolean include(Path path) {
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
        var bytes = new ByteArrayOutputStream();
        long left = MAX_SOURCE;
        var revisions = new java.util.ArrayList<java.nio.file.attribute.BasicFileAttributes>();
        try (var zip = new ZipOutputStream(bytes)) {
            for (Path path : paths) {
                var stamp = attributes(path);
                revisions.add(stamp);
                if (stamp.size() > left) throw new IOException("Pack is too large");
                left -= stamp.size();
                var entry = new ZipEntry(key + "/" + root.relativize(path).toString().replace(java.io.File.separatorChar, '/'));
                entry.setTime(0);
                zip.putNextEntry(entry);
                try (var in = Files.newInputStream(path, LinkOption.NOFOLLOW_LINKS)) {
                    long remaining = stamp.size();
                    byte[] buffer = new byte[16384];
                    for (int n; (n = in.read(buffer)) >= 0;) {
                        if ((remaining -= n) < 0) throw new IOException("Pack changed");
                        zip.write(buffer, 0, n);
                        if (bytes.size() > MAX_ARCHIVE) throw new IOException("Archive too large");
                    }
                    if (remaining != 0) throw new IOException("Pack changed");
                }
                zip.closeEntry();
            }
        }
        if (bytes.size() > MAX_ARCHIVE || !paths.equals(files())) throw new IOException("Pack changed or too large");
        for (int i = 0; i < paths.size(); i++) {
            var before = revisions.get(i);
            var after = attributes(paths.get(i));
            if (!before.lastModifiedTime().equals(after.lastModifiedTime()) || before.size() != after.size()
                    || !java.util.Objects.equals(before.fileKey(), after.fileKey())) throw new IOException("Pack changed");
        }
        byte[] archive = bytes.toByteArray();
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
