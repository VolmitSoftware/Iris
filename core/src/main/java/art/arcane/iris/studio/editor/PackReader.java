package art.arcane.iris.studio.editor;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.FileTime;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.NavigableMap;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;

/** Reads what packs hold and hashes only the files that changed since. */
final class PackReader {
    static final int MAX_FILES = 65_535;
    static final long MAX_BYTES = 256L << 20;
    // A second write within the resolution of a file time would go unseen, so a hash this young is not kept.
    private static final Duration SETTLED = Duration.ofSeconds(2);
    private static final Duration PAGES = Duration.ofSeconds(10);
    private static final int ATTEMPTS = 3;

    private record Stamp(long bytes, FileTime changed, Object key) {
        private static Stamp of(BasicFileAttributes attributes) {
            return new Stamp(attributes.size(), attributes.lastModifiedTime(), attributes.fileKey());
        }
    }

    private record Hashed(Stamp stamp, PackManifest.Entry entry) {
    }

    private static final class Known {
        private Map<String, Hashed> files = new HashMap<>();
        private PackManifest last;
        private Instant read;
    }

    private final Clock clock;
    private final Map<String, Known> packs = new ConcurrentHashMap<>();

    PackReader(Clock clock) {
        this.clock = clock;
    }

    /** What the pack holds now. A pack is read by one caller at a time. */
    PackManifest read(EditorSnapshot pack, EditorWork.Progress progress) throws IOException {
        Known known = packs.computeIfAbsent(pack.key(), key -> new Known());
        synchronized (known) {
            known.last = manifest(pack, known, clock.instant(), progress);
            known.read = clock.instant();
            return known.last;
        }
    }

    /** What the pack held when its first page was made a moment ago, so that the pages belong together. */
    PackManifest recent(EditorSnapshot pack, EditorWork.Progress progress) throws IOException {
        Known known = packs.get(pack.key());
        if (known != null) {
            synchronized (known) {
                if (known.last != null && clock.instant().isBefore(known.read.plus(PAGES))) {
                    return known.last;
                }
            }
        }
        return read(pack, progress);
    }

    /** What the pack holds, with every file hashed anew. */
    static PackManifest fresh(EditorSnapshot pack) throws IOException {
        return manifest(pack, new Known(), Instant.now(), EditorWork.Progress.NONE);
    }

    void forget() {
        packs.clear();
    }

    private static PackManifest manifest(EditorSnapshot pack, Known known, Instant now, EditorWork.Progress progress) throws IOException {
        for (int attempt = 1; ; attempt++) {
            try {
                return once(pack, known, now, progress);
            } catch (Moved | NoSuchFileException moved) {
                if (attempt == ATTEMPTS) {
                    throw moved;
                }
            }
        }
    }

    private static PackManifest once(EditorSnapshot pack, Known known, Instant now, EditorWork.Progress progress) throws IOException {
        NavigableMap<String, BasicFileAttributes> files = pack.files();
        if (!files.containsKey(pack.dimension())) {
            throw new Moved(pack.dimension());
        }
        if (files.size() > MAX_FILES || files.values().stream().mapToLong(BasicFileAttributes::size).sum() > MAX_BYTES) {
            throw new LinkArchive.TooLarge();
        }
        Map<String, Hashed> kept = new HashMap<>();
        NavigableMap<String, PackManifest.Entry> entries = new TreeMap<>();
        for (Map.Entry<String, BasicFileAttributes> file : files.entrySet()) {
            String path = file.getKey();
            Stamp stamp = Stamp.of(file.getValue());
            Hashed hashed = known.files.get(path);
            if (hashed == null || !hashed.stamp().equals(stamp)) {
                hashed = hash(pack.root().resolve(path), path, stamp);
            }
            Duration age = Duration.between(stamp.changed().toInstant(), now).abs();
            if (age.compareTo(SETTLED) > 0) {
                kept.put(path, hashed);
                known.files.put(path, hashed);
            }
            entries.put(path, hashed.entry());
            progress.at(entries.size(), files.size());
        }
        known.files = kept;
        return PackManifest.of(pack.key(), entries);
    }

    private static Hashed hash(Path file, String path, Stamp stamp) throws IOException {
        String sha256 = EditorSnapshot.digest(file);
        if (!Stamp.of(Files.readAttributes(file, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS)).equals(stamp)) {
            throw new Moved(path);
        }
        return new Hashed(stamp, new PackManifest.Entry(sha256, stamp.bytes()));
    }

    private static final class Moved extends IOException {
        private Moved(String path) {
            super(path + " changed while the pack was read");
        }
    }
}
