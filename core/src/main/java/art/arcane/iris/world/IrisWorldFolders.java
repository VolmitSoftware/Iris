package art.arcane.iris.world;

import art.arcane.iris.pack.AtomicDirectoryPublisher;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.Objects;
import java.util.stream.Stream;

/** The parts of Iris world storage that follow from folder contents and world keys alone, without a running server. */
public final class IrisWorldFolders {
    private static final String IRIS_NAMESPACE = "iris";
    private static final String SAFE_MANAGED_KEY = "[a-z0-9_-]+";

    private IrisWorldFolders() {
    }

    /** The name the server starts a world under: the level folder name for vanilla slots, `<level>_iris_<key>` for Iris worlds. */
    public static String configuredWorldName(WorldSlotKey key, String levelName) {
        WorldSlotKey worldKey = Objects.requireNonNull(key, "key");
        String mainLevelName = Objects.requireNonNull(levelName, "levelName").trim();
        if (mainLevelName.isEmpty()) {
            throw new IllegalArgumentException("Level name cannot be empty.");
        }
        if (WorldSlotKey.minecraft("overworld").equals(worldKey)) {
            return mainLevelName;
        }
        if (WorldSlotKey.minecraft("the_nether").equals(worldKey)) {
            return mainLevelName + "_nether";
        }
        if (WorldSlotKey.minecraft("the_end").equals(worldKey)) {
            return mainLevelName + "_the_end";
        }
        if (!IRIS_NAMESPACE.equals(worldKey.namespace()) || !worldKey.key().matches(SAFE_MANAGED_KEY)) {
            throw new IllegalArgumentException("Only safe Iris-managed world keys have a Bukkit startup name.");
        }
        return mainLevelName + "_" + worldKey.namespace() + "_" + worldKey.key();
    }

    /**
     * True when the world folder's {@code iris/} entry holds anything of Iris' own, which makes the folder an Iris
     * world whatever its dimension namespace.
     * <p>
     * The desktop file managers recreate a directory to hold their own metadata while a delete is still in
     * flight - on macOS a world folder can come back holding nothing but {@code iris/.DS_Store} - and a folder
     * that holds only that is exactly as worthless as one with no {@code iris/} entry at all. Only files are
     * ever treated as metadata: a directory, a symbolic link, an unreadable entry and anything that is not on
     * the list all count as content.
     */
    public static boolean holdsIrisContent(Path dimensionRoot) {
        Path irisRoot = Objects.requireNonNull(dimensionRoot, "dimensionRoot").resolve(IRIS_NAMESPACE);
        if (Files.isSymbolicLink(irisRoot)) {
            return true;
        }
        if (!Files.exists(irisRoot, LinkOption.NOFOLLOW_LINKS)) {
            return false;
        }
        if (!Files.isDirectory(irisRoot, LinkOption.NOFOLLOW_LINKS)) {
            return true;
        }
        try (Stream<Path> entries = Files.list(irisRoot)) {
            return entries.anyMatch(entry -> !AtomicDirectoryPublisher.isOperatingSystemMetadata(entry));
        } catch (IOException unreadable) {
            return true;
        }
    }
}
