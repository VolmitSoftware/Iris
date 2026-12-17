package art.arcane.iris.platform.agent;

import art.arcane.iris.spi.IrisLogging;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;

final class AgentJarStaging {
    private static final String STAGING_DIRECTORY = "iris-agent";
    private static final int NAME_HASH_BYTES = 8;

    private AgentJarStaging() {
    }

    static List<File> defaultStagingRoots() {
        List<File> roots = new ArrayList<>(2);
        addRoot(roots, System.getProperty("java.io.tmpdir"));
        addRoot(roots, System.getenv("PUBLIC"));
        return roots;
    }

    static Optional<File> attachableJar(File agentJar, List<File> stagingRoots) throws IOException {
        File source = agentJar.getAbsoluteFile();
        if (isAsciiPath(source.getPath())) {
            return Optional.of(source);
        }

        byte[] content = Files.readAllBytes(source.toPath());
        String name = "agent-" + HexFormat.of().formatHex(sha256(content), 0, NAME_HASH_BYTES) + ".jar";
        for (File root : stagingRoots) {
            File directory = new File(root.getAbsoluteFile(), STAGING_DIRECTORY);
            if (!isAsciiPath(directory.getPath())) {
                continue;
            }

            try {
                return Optional.of(stage(content, directory.toPath(), name));
            } catch (IOException e) {
                IrisLogging.warn("Could not stage the Iris Java agent in " + directory.getPath() + ": " + e);
            }
        }
        return Optional.empty();
    }

    static boolean isAsciiPath(String path) {
        for (int index = 0; index < path.length(); index++) {
            char character = path.charAt(index);
            if (character < 0x20 || character > 0x7E) {
                return false;
            }
        }
        return true;
    }

    private static File stage(byte[] content, Path directory, String name) throws IOException {
        Files.createDirectories(directory);
        Path target = directory.resolve(name);
        if (hasContent(target, content)) {
            return target.toFile();
        }

        Path temporary = Files.createTempFile(directory, "agent-", ".tmp");
        try {
            Files.write(temporary, content);
            Files.move(temporary, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            if (!hasContent(target, content)) {
                throw e;
            }
        } finally {
            Files.deleteIfExists(temporary);
        }
        return target.toFile();
    }

    private static boolean hasContent(Path target, byte[] content) throws IOException {
        return Files.isRegularFile(target)
                && Files.size(target) == content.length
                && Arrays.equals(Files.readAllBytes(target), content);
    }

    private static byte[] sha256(byte[] content) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(content);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is unavailable in this JVM", e);
        }
    }

    private static void addRoot(List<File> roots, String path) {
        if (path != null && !path.isBlank()) {
            roots.add(new File(path));
        }
    }
}
