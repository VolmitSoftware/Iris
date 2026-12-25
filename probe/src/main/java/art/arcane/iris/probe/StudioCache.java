/*
 * Iris is a World Generator for Minecraft Servers
 * Copyright (c) 2026 Arcane Arts (Volmit Software)
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */
package art.arcane.iris.probe;

import java.io.BufferedInputStream;
import java.io.ByteArrayInputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.channels.OverlappingFileLockException;
import java.nio.file.DirectoryNotEmptyException;
import java.nio.file.DirectoryStream;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.FileTime;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.zip.Deflater;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;

/**
 * Finished tiles and water plans of worlds that Studio opened before, and an empty entry for each pack that passed its
 * check. Every entry can be computed again, so a damaged file counts as missing. The name of an entry is a digest of all
 * that shaped it.
 */
final class StudioCache {
    private static final Duration MAX_AGE = Duration.ofDays(14);
    private static final long MAX_BYTES = 2L << 30;
    private static final long FREE_SHARE = 20;
    private static final String LOCK = "lock";
    private static final String WATER = "water";
    private static final String STAGED = ".tmp";
    private static final Pattern ENTRY = Pattern.compile("[0-9a-f]{64}");
    private static final Pattern CONTENT = Pattern.compile(LOCK + "|" + WATER + "|-?\\d+\\.-?\\d+\\.\\d+|tile\\d+\\" + STAGED);

    private final Path root;

    StudioCache(Path root) {
        this.root = root;
    }

    /** The folder of an entry, marked as used just now. */
    Path open(String key) throws IOException {
        Path entry = Files.createDirectories(root.resolve(key));
        Files.setLastModifiedTime(entry, FileTime.from(Instant.now()));
        return entry;
    }

    boolean has(String key) {
        return Files.isDirectory(root.resolve(key));
    }

    /** Where the water plans of an entry are. */
    static Path water(Path entry) throws IOException {
        return Files.createDirectories(entry.resolve(WATER));
    }

    /** Holds an entry for one world, or returns null while another one has it. */
    static FileChannel claim(Path entry) throws IOException {
        FileChannel channel = FileChannel.open(entry.resolve(LOCK), StandardOpenOption.CREATE, StandardOpenOption.WRITE);
        FileLock lock = null;
        try {
            lock = channel.tryLock();
        } catch (OverlappingFileLockException held) {
            return null;
        } finally {
            if (lock == null) {
                channel.close();
            }
        }
        return lock == null ? null : channel;
    }

    /** Returns null when the tile is missing or damaged. Its pools go to {@code pools}. */
    static byte[] readTile(Path entry, int cx, int cz, int size, StudioPools pools) {
        Path file = tile(entry, cx, cz, size);
        if (!Files.isRegularFile(file)) {
            return null;
        }
        byte[] content;
        // Reading to the end also compares the checksum.
        try (InputStream packed = new BufferedInputStream(Files.newInputStream(file)); InputStream in = new GZIPInputStream(packed)) {
            content = in.readAllBytes();
        } catch (IOException damaged) {
            return null;
        }
        try (DataInputStream in = new DataInputStream(new ByteArrayInputStream(content))) {
            byte[] region = in.readNBytes(in.readInt());
            pools.read(in, cx, cz, size);
            return region;
        } catch (IOException | RuntimeException damaged) {
            return null;
        }
    }

    static void writeTile(Path entry, int cx, int cz, int size, byte[] region, StudioPools pools) throws IOException {
        Files.createDirectories(entry);
        Path staged = Files.createTempFile(entry, "tile", STAGED);
        try {
            try (DataOutputStream out = new DataOutputStream(new FastGzip(Files.newOutputStream(staged)))) {
                out.writeInt(region.length);
                out.write(region);
                pools.write(out, cx, cz, size);
            }
            Files.move(staged, tile(entry, cx, cz, size), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(staged);
        }
    }

    private static Path tile(Path entry, int cx, int cz, int size) {
        return entry.resolve(cx + "." + cz + "." + size);
    }

    /** Removes what nobody opened for a while, then the oldest entries until the rest fits. */
    void prune(Set<Path> used) throws IOException {
        prune(used, Instant.now(), Math.min(MAX_BYTES, Files.getFileStore(root).getUsableSpace() / FREE_SHARE));
    }

    void prune(Set<Path> used, Instant now, long limit) throws IOException {
        List<Entry> entries = new ArrayList<>();
        try (DirectoryStream<Path> folders = Files.newDirectoryStream(root, StudioCache::isEntry)) {
            for (Path folder : folders) {
                entries.add(Entry.of(folder));
            }
        }
        entries.sort(Comparator.comparing(Entry::used).reversed());
        FileTime oldest = FileTime.from(now.minus(MAX_AGE));
        long total = 0;
        for (Entry entry : entries) {
            total += entry.bytes();
            if (!used.contains(entry.folder()) && (total > limit || entry.used().compareTo(oldest) < 0) && remove(entry.folder())) {
                total -= entry.bytes();
            }
        }
    }

    private static boolean isEntry(Path folder) {
        return ENTRY.matcher(folder.getFileName().toString()).matches() && Files.isDirectory(folder, LinkOption.NOFOLLOW_LINKS);
    }

    private static boolean remove(Path entry) throws IOException {
        if (Files.exists(entry.resolve(LOCK))) {
            try (FileChannel held = claim(entry)) {
                if (held == null) {
                    return false;
                }
            }
        }
        try (DirectoryStream<Path> kept = Files.newDirectoryStream(entry, file -> CONTENT.matcher(file.getFileName().toString()).matches())) {
            for (Path file : kept) {
                ProbeWorkspaceCleanup.deleteRecursively(file);
            }
        }
        try {
            Files.deleteIfExists(entry);
        } catch (DirectoryNotEmptyException foreign) {
            // The files of someone else stay.
        }
        return true;
    }

    private record Entry(Path folder, FileTime used, long bytes) {
        private static Entry of(Path folder) throws IOException {
            long[] bytes = new long[1];
            Files.walkFileTree(folder, new SimpleFileVisitor<>() {
                @Override
                public FileVisitResult visitFile(Path file, BasicFileAttributes attributes) {
                    bytes[0] += attributes.size();
                    return FileVisitResult.CONTINUE;
                }

                @Override
                public FileVisitResult visitFileFailed(Path file, IOException vanished) {
                    return FileVisitResult.CONTINUE;
                }
            });
            return new Entry(folder, Files.getLastModifiedTime(folder), bytes[0]);
        }
    }

    private static final class FastGzip extends GZIPOutputStream {
        private FastGzip(OutputStream out) throws IOException {
            super(out, 1 << 16);
            def.setLevel(Deflater.BEST_SPEED);
        }
    }
}
