package art.arcane.iris.generation.runtime;

import art.arcane.volmlib.util.collection.KList;
import art.arcane.volmlib.util.io.ReactiveFolder;

import java.io.File;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.TimeUnit;

/** Studio watches the authoring tree, even when the live engine reads an immutable snapshot. */
public final class StudioPackWatcher extends ReactiveFolder {
    public static final long POLL_MILLIS = 100L;
    private static final List<String> EXTENSIONS = List.of(".iob", ".json", ".png");
    /** The settings of text editors in a pack folder. Iris Studio updates them together with the pack. */
    private static final List<String> EDITOR_FOLDERS = List.of(
            File.separator + ".iris" + File.separator,
            File.separator + ".zed" + File.separator,
            File.separator + ".vscode" + File.separator);
    private final Runnable reload;
    private final Path root;
    private List<Path> files;
    private int cursor;
    private FileTime since = FileTime.from(Instant.now());
    private FileTime scanStart;
    private long changedAt;
    private boolean stopped;

    public StudioPackWatcher(File folder, Runnable reload) {
        super(folder, (created, changed, deleted) -> reload.run(), new KList<>(EXTENSIONS),
                new KList<>(EDITOR_FOLDERS), new KList<>());
        this.root = folder.toPath();
        this.reload = reload;
    }

    @Override
    public synchronized boolean check() {
        if (stopped) return false;
        FileTime before = FileTime.from(Instant.now());
        if (super.check()) {
            since = before;
            files = null;
            changedAt = 0;
            return true;
        }
        // macOS's polling WatchService can miss in-place writes that restore mtime.
        // Sample inode change times in slices. These are hints only. The immutable
        // snapshot and the authoring files still have to agree by content.
        if (!System.getProperty("os.name", "").startsWith("Mac")) return false;
        if (changedAt != 0 && System.nanoTime() - changedAt >= TimeUnit.MILLISECONDS.toNanos(STABILITY_WINDOW_MILLIS)) {
            changedAt = 0;
            since = before;
            cursor = 0;
            reload.run();
            return true;
        }
        sampleChanges(before);
        return false;
    }

    private void sampleChanges(FileTime now) {
        if (files == null) {
            try (var paths = Files.find(root.toRealPath(), Integer.MAX_VALUE,
                    (path, attrs) -> attrs.isRegularFile()
                            && EDITOR_FOLDERS.stream().noneMatch(path.toString()::contains)
                            && EXTENSIONS.stream().anyMatch(path.getFileName().toString()::endsWith))) {
                files = paths.toList();
            } catch (IOException | UncheckedIOException unavailable) {
                return;
            }
            cursor = 0;
        }
        if (cursor == 0) scanStart = now;
        int end = Math.min(files.size(), cursor + 256);
        for (; cursor < end; cursor++) {
            try {
                var changed = (FileTime) Files.getAttribute(files.get(cursor), "unix:ctime", LinkOption.NOFOLLOW_LINKS);
                if (changed.compareTo(since) > 0) changedAt = System.nanoTime();
            } catch (IOException ignored) {
                // ReactiveFolder handles removals and editor replacements.
            } catch (UnsupportedOperationException | IllegalArgumentException unsupported) {
                files = List.of();
                break;
            }
        }
        if (cursor >= files.size()) {
            cursor = 0;
            since = scanStart;
        }
    }

    @Override
    public synchronized void clear() {
        stopped = true;
        files = null;
        super.clear();
    }
}
