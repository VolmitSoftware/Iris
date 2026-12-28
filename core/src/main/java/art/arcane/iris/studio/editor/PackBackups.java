package art.arcane.iris.studio.editor;

import art.arcane.iris.pack.AtomicDirectoryPublisher;
import art.arcane.iris.spi.IrisLogging;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/** The packs as they were before each change, in packs/.backups. */
final class PackBackups {
    static final int KEEP = 10;
    private static final String ID = "[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}";

    private PackBackups() {
    }

    static Path folder(Path packs) {
        return packs.resolve(".backups");
    }

    /** Where the pack goes before its next change. */
    static Path next(EditorSnapshot pack) throws IOException {
        Path folder = folder(pack.root().getParent());
        if (Files.isSymbolicLink(folder)) {
            throw new IOException("The backup folder is a link: " + folder);
        }
        Files.createDirectories(folder);
        return folder.resolve(pack.key() + "-" + UUID.randomUUID());
    }

    /** Deletes all but the newest backups of the pack. {@code latest} is the one of the change that just succeeded. */
    static void prune(EditorSnapshot pack, Path latest) {
        Pattern name = Pattern.compile(Pattern.quote(pack.key()) + "-" + ID);
        try {
            // A pack that was moved here has the time of its last change.
            Files.setLastModifiedTime(latest, FileTime.fromMillis(System.currentTimeMillis()));
            Map<Path, FileTime> kept = new HashMap<>();
            try (Stream<Path> backups = Files.list(latest.getParent())) {
                for (Path backup : (Iterable<Path>) backups::iterator) {
                    if (!backup.equals(latest) && name.matcher(backup.getFileName().toString()).matches() && Files.isDirectory(backup, LinkOption.NOFOLLOW_LINKS)) {
                        kept.put(backup, Files.getLastModifiedTime(backup, LinkOption.NOFOLLOW_LINKS));
                    }
                }
            }
            List<Path> old = kept.entrySet().stream().sorted(Map.Entry.comparingByValue(Comparator.reverseOrder())).skip(KEEP - 1).map(Map.Entry::getKey).toList();
            for (Path backup : old) {
                AtomicDirectoryPublisher.deleteTree(backup);
            }
        } catch (IOException | RuntimeException failure) {
            IrisLogging.reportError("Iris Studio could not delete old backups of pack '" + pack.key() + "'.", failure);
        }
    }
}
