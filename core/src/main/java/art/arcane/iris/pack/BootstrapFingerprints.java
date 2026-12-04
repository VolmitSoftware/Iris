package art.arcane.iris.pack;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.List;
import java.util.stream.Stream;

/** SHA-256 fingerprints of the files bootstrap provisioning tracks in its marker. */
final class BootstrapFingerprints {
    private BootstrapFingerprints() {
    }

    static String packRootsFingerprint(List<File> packRoots) throws IOException {
        MessageDigest digest = digest();
        List<Path> roots = packRoots.stream()
                .map(File::toPath)
                .map(path -> path.toAbsolutePath().normalize())
                .distinct()
                .sorted(Comparator.comparing(Path::toString))
                .toList();
        for (Path root : roots) {
            digest.update(root.toString().getBytes(StandardCharsets.UTF_8));
            digest.update(directoryFingerprint(root).getBytes(StandardCharsets.UTF_8));
        }
        return HexFormat.of().formatHex(digest.digest());
    }

    static String directoryFingerprint(Path root) throws IOException {
        if (!Files.isDirectory(root)) {
            return "";
        }
        Path scanRoot = root.toRealPath();
        MessageDigest digest = digest();
        try (Stream<Path> stream = Files.walk(scanRoot)) {
            List<Path> files = stream.filter(Files::isRegularFile)
                    .sorted(Comparator.comparing(path -> scanRoot.relativize(path).toString()))
                    .toList();
            byte[] buffer = new byte[8192];
            for (Path file : files) {
                String relative = scanRoot.relativize(file).toString().replace('\\', '/');
                digest.update(relative.getBytes(StandardCharsets.UTF_8));
                try (InputStream input = Files.newInputStream(file)) {
                    int read;
                    while ((read = input.read(buffer)) >= 0) {
                        digest.update(buffer, 0, read);
                    }
                }
            }
        }
        return HexFormat.of().formatHex(digest.digest());
    }

    static String sha256(Path file) throws IOException {
        MessageDigest digest = digest();
        byte[] buffer = new byte[8192];
        try (InputStream input = Files.newInputStream(file)) {
            int read;
            while ((read = input.read(buffer)) >= 0) {
                digest.update(buffer, 0, read);
            }
        }
        return HexFormat.of().formatHex(digest.digest());
    }

    private static MessageDigest digest() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is unavailable", exception);
        }
    }
}
