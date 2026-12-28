package art.arcane.iris.studio.editor;

import art.arcane.iris.pack.AtomicDirectoryPublisher;
import art.arcane.iris.spi.IrisLogging;

import java.io.IOException;
import java.nio.file.DirectoryNotEmptyException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayDeque;
import java.util.Deque;

/** Replaces files of a pack one by one, because an open studio world keeps reading its folder. */
final class LivePackUpdate {
    private final Path root;
    private final Path staged;
    private final Path backup;
    private final Deque<Path> touched = new ArrayDeque<>();
    private final Deque<Path> created = new ArrayDeque<>();

    /** {@code staged} is the checked copy of the pack. It has to be on the same disk as {@code root}. */
    LivePackUpdate(Path root, Path staged, Path backup) {
        this.root = root;
        this.staged = staged;
        this.backup = backup;
    }

    void backUp() throws IOException {
        Files.createDirectory(backup);
        EditorApply.copy(root, backup);
    }

    void replace(String name) throws IOException {
        Path target = touch(name);
        Files.move(staged.resolve(root.relativize(target)), target,
                StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
    }

    void delete(String name) throws IOException {
        Files.delete(touch(name));
    }

    private Path touch(String name) throws IOException {
        Path target = target(name);
        open(target.getParent());
        touched.push(target);
        return target;
    }

    private Path target(String name) throws IOException {
        Path target = root.resolve(name).normalize();
        if (target.equals(root) || !target.startsWith(root)) throw new IOException("Unsafe target");
        return target;
    }

    // Creating a folder fails on a link or a file, so no target can lie outside the pack.
    private void open(Path folder) throws IOException {
        if (folder.equals(root)) return;
        open(folder.getParent());
        if (Files.isDirectory(folder, LinkOption.NOFOLLOW_LINKS)) return;
        Files.createDirectory(folder);
        created.push(folder);
    }

    /** Puts one file back that another run touched, or takes it away with the folders made for it. */
    void putBack(String name) throws IOException {
        Path target = target(name);
        if (Files.exists(backup.resolve(root.relativize(target)), LinkOption.NOFOLLOW_LINKS)) {
            open(target.getParent());
        }
        putBack(target);
        for (Path folder = target.getParent(); !folder.equals(root) && !Files.exists(backup.resolve(root.relativize(folder))); folder = folder.getParent()) {
            removeEmpty(folder);
        }
    }

    /** Puts every touched file back. The backup is not needed any more when all of them are. */
    boolean restore() {
        try {
            while (!touched.isEmpty()) {
                putBack(touched.peek());
                touched.pop();
            }
            while (!created.isEmpty()) {
                removeEmpty(created.pop());
            }
        } catch (IOException | RuntimeException failure) {
            IrisLogging.reportError("Iris Studio could not restore pack '" + root.getFileName()
                    + "'. The previous files are in packs/.backups/" + backup.getFileName() + ".", failure);
            return false;
        }
        return true;
    }

    /** Deletes the backup of a change that was put back. */
    void discard() {
        try {
            AtomicDirectoryPublisher.deleteTree(backup);
        } catch (IOException failure) {
            IrisLogging.reportError("Iris Studio could not remove the unused backup " + backup.getFileName() + ".", failure);
        }
    }

    private void putBack(Path target) throws IOException {
        Path name = root.relativize(target);
        Path previous = backup.resolve(name);
        if (!Files.exists(previous, LinkOption.NOFOLLOW_LINKS)) {
            Files.deleteIfExists(target);
            return;
        }
        Path copy = Files.createTempFile(staged, "restore-", ".tmp");
        Files.copy(previous, copy, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.COPY_ATTRIBUTES);
        Files.move(copy, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
    }

    private static void removeEmpty(Path folder) throws IOException {
        try {
            Files.deleteIfExists(folder);
        } catch (DirectoryNotEmptyException occupied) {
            IrisLogging.debug("Kept " + folder + ", which has other files now.");
        }
    }
}
