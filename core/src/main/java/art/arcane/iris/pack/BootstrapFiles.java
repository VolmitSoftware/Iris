package art.arcane.iris.pack;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Comparator;
import java.util.List;
import java.util.Properties;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.stream.Stream;

/** File moves, copies and deletes for bootstrap provisioning; replacements keep a backup so they can be undone. */
final class BootstrapFiles {
    private BootstrapFiles() {
    }

    /** Moves the staged folder over the target and returns where the old target went, or null when there was none. */
    static Path replaceWithBackup(Path staged, Path target) throws IOException {
        Path backup = target.resolveSibling("." + target.getFileName() + "-backup-" + UUID.randomUUID());
        if (Files.exists(target)) {
            move(target, backup, false);
        } else {
            backup = null;
        }
        try {
            move(staged, target, false);
            return backup;
        } catch (IOException failure) {
            if (backup != null && Files.exists(backup)) {
                move(backup, target, false);
            }
            throw failure;
        }
    }

    /** Puts the backup back over a target that was replaced; nothing happens when it was not replaced. */
    static void restore(Path target, Path backup, boolean replaced) throws IOException {
        if (!replaced) {
            return;
        }
        delete(target);
        if (backup != null && Files.exists(backup)) {
            move(backup, target, false);
        }
    }

    static void copyDirectory(Path source, Path target) throws IOException {
        try (Stream<Path> stream = Files.walk(source)) {
            for (Path entry : stream.toList()) {
                Path relative = source.relativize(entry);
                Path output = target.resolve(relative);
                if (Files.isDirectory(entry)) {
                    Files.createDirectories(output);
                } else if (Files.isRegularFile(entry)) {
                    Files.createDirectories(output.getParent());
                    Files.copy(entry, output, StandardCopyOption.COPY_ATTRIBUTES);
                }
            }
        }
    }

    static void move(Path source, Path target, boolean replace) throws IOException {
        if (source == null) {
            return;
        }
        Files.createDirectories(target.getParent());
        try {
            if (replace) {
                Files.move(source, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } else {
                Files.move(source, target, StandardCopyOption.ATOMIC_MOVE);
            }
        } catch (AtomicMoveNotSupportedException exception) {
            if (replace) {
                Files.move(source, target, StandardCopyOption.REPLACE_EXISTING);
            } else {
                Files.move(source, target);
            }
        }
    }

    static void delete(Path path) throws IOException {
        if (path == null || !Files.exists(path)) {
            return;
        }
        try (Stream<Path> stream = Files.walk(path)) {
            List<Path> entries = stream.sorted(Comparator.reverseOrder()).toList();
            for (Path entry : entries) {
                Files.deleteIfExists(entry);
            }
        }
    }

    static void deleteQuietly(Path path, Consumer<String> feedback) {
        try {
            delete(path);
        } catch (IOException exception) {
            feedback.accept("Unable to clean temporary Iris bootstrap path " + path + ": " + exception.getMessage());
        }
    }

    static Properties loadProperties(Path path) throws IOException {
        Properties properties = new Properties();
        try (InputStream input = Files.newInputStream(path)) {
            properties.load(input);
        }
        return properties;
    }

    static void storePropertiesAtomic(Path path, Properties properties) throws IOException {
        Files.createDirectories(path.getParent());
        Path temporary = Files.createTempFile(path.getParent(), path.getFileName().toString(), ".tmp");
        try {
            try (OutputStream output = Files.newOutputStream(temporary)) {
                properties.store(output, null);
            }
            move(temporary, path, true);
        } finally {
            Files.deleteIfExists(temporary);
        }
    }
}
