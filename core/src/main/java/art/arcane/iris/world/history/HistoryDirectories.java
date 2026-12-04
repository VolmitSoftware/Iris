package art.arcane.iris.world.history;

import art.arcane.iris.world.storage.Durability;

import java.io.File;
import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.BasicFileAttributes;

/**
 * Safety checks and durability for the directories generation history owns: every state directory must be a real
 * directory rather than a link, published epochs are synced up to the generation root, and the legacy mantle moves
 * into its activation atomically.
 */
final class HistoryDirectories {
    private HistoryDirectories() {
    }

    static void requireSafeStatePaths(GenerationHistoryPaths paths) throws IOException {
        requireSafeDirectoryIfPresent(paths.dimensionRoot());
        requireSafeDirectoryIfPresent(paths.irisRoot());
        requireSafeDirectoryIfPresent(paths.generationRoot());
        requireSafeDirectoryIfPresent(paths.epochsRoot());
        requireSafeDirectoryIfPresent(paths.activationsRoot());
        requireSafeDirectoryIfPresent(paths.ownershipRoot());
    }

    static void requireSafeDirectoryIfPresent(Path directory) throws IOException {
        if (!existsOrIsLink(directory)) {
            return;
        }
        if (!isRealDirectory(directory)) {
            throw new IOException("Generation history path is not a safe directory: " + directory);
        }
    }

    static boolean existsOrIsLink(Path path) {
        return Files.exists(path, LinkOption.NOFOLLOW_LINKS) || Files.isSymbolicLink(path);
    }

    static void requireSafeLegacyPack(Path legacyPack) throws IOException {
        if (!Files.exists(legacyPack, LinkOption.NOFOLLOW_LINKS)) {
            throw new NoSuchFileException(legacyPack.toString());
        }
        if (!isRealDirectory(legacyPack)) {
            throw new IOException("Legacy Iris pack is not a safe directory: " + legacyPack);
        }
    }

    static void forceEpochPublication(GenerationHistoryPaths paths, String epochId) throws IOException {
        Path epochRoot = paths.epochRoot(epochId);
        if (!Files.isDirectory(epochRoot, LinkOption.NOFOLLOW_LINKS)
                || Files.isSymbolicLink(epochRoot)) {
            throw new IOException("Generation epoch is not a safe directory: " + epochRoot);
        }
        if (isWindows()) {
            return;
        }
        if (Durability.enabled()) {
            GenerationPackRepository.forceDirectoryTree(epochRoot, HistoryDirectories::forceDirectory);
        }
        forceDirectory(paths.epochsRoot());
        forceDirectory(paths.generationRoot());
    }

    static void forceDirectory(Path directory) throws IOException {
        if (!Durability.enabled() || isWindows()) {
            return;
        }
        try (FileChannel channel = FileChannel.open(directory, StandardOpenOption.READ)) {
            Durability.force(channel);
        } catch (UnsupportedOperationException exception) {
            throw new IOException("Generation history directory cannot be durability-synced: "
                    + directory, exception);
        }
    }

    /** Moves a legacy mantle root into the activation's mantle root, refusing when both exist. */
    static void migrateLegacyMantle(GenerationHistoryPaths paths, long activationId) throws IOException {
        Path source = paths.legacyMantleRoot();
        Path target = paths.activationMantleRoot(activationId);
        boolean sourceExists = existsOrIsLink(source);
        boolean targetExists = existsOrIsLink(target);
        if (!sourceExists && !targetExists) {
            return;
        }

        requireSafeMantleRootIfPresent(source, "Legacy");
        requireSafeMantleRootIfPresent(target, "Activation");
        if (sourceExists && targetExists) {
            String conflict = Files.isSameFile(source, target) ? "alias" : "conflict";
            throw new IOException("Legacy and activation Iris mantle roots " + conflict + ": "
                    + source + " and " + target + ".");
        }
        if (targetExists) {
            forceMantleMigration(paths, target.getParent());
            return;
        }

        Path activationRoot = target.getParent();
        Files.createDirectories(activationRoot);
        requireSafeDirectoryIfPresent(paths.activationsRoot());
        requireSafeDirectoryIfPresent(activationRoot);
        try {
            Files.move(source, target, StandardCopyOption.ATOMIC_MOVE);
        } catch (AtomicMoveNotSupportedException exception) {
            throw new IOException("Legacy Iris mantle cannot be migrated atomically from "
                    + source + " to " + target + ".", exception);
        }
        forceMantleMigration(paths, activationRoot);
    }

    private static void requireSafeMantleRootIfPresent(Path root, String label) throws IOException {
        if (!existsOrIsLink(root)) {
            return;
        }
        if (!isRealDirectory(root)) {
            throw new IOException(label + " Iris mantle root is not a safe directory: " + root);
        }
    }

    private static void forceMantleMigration(GenerationHistoryPaths paths, Path activationRoot) throws IOException {
        forceDirectory(activationRoot);
        forceDirectory(paths.activationsRoot());
        forceDirectory(paths.generationRoot());
        forceDirectory(paths.dimensionRoot());
    }

    private static boolean isRealDirectory(Path path) throws IOException {
        BasicFileAttributes attributes = Files.readAttributes(path, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
        return attributes.isDirectory() && !attributes.isSymbolicLink();
    }

    private static boolean isWindows() {
        return File.separatorChar == '\\';
    }
}
