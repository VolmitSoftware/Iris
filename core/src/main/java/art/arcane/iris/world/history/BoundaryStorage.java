package art.arcane.iris.world.history;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.EOFException;
import java.io.File;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.Locale;
import java.util.Objects;
import java.util.zip.CRC32;

/**
 * The boundaries directory under a dimension root, which both boundary stores publish into. Every directory on the
 * way must be a real directory and never a link, and a file is published by an atomic rename that refuses to
 * replace one already there, so two publishers racing for the same content-addressed name see the loser fail.
 */
final class BoundaryStorage {
    static final int CHECKSUM_BYTES = Integer.BYTES;
    private static final int TRANSFER_BYTES = 65_536;

    private final Path dimensionRoot;
    private final Path directory;
    private final String subject;
    private final String temporaryPrefix;

    /**
     * @param subject         what the stored files are called in failures, such as "Terrain boundary"
     * @param temporaryPrefix the name prefix of the staged file a publication renames into place
     */
    BoundaryStorage(Path dimensionRoot, String subject, String temporaryPrefix) {
        Path root = Objects.requireNonNull(dimensionRoot, "Dimension root").toAbsolutePath().normalize();
        this.dimensionRoot = root;
        this.directory = root.resolve("iris").resolve("generation").resolve("boundaries").normalize();
        this.subject = subject;
        this.temporaryPrefix = temporaryPrefix;
        if (!directory.startsWith(root)) {
            throw new IllegalArgumentException(subject + " path escapes the dimension root");
        }
    }

    Path directory() {
        return directory;
    }

    void ensureDirectory() throws IOException {
        requireSafeDirectory(dimensionRoot);
        Path irisDirectory = ensureChildDirectory(dimensionRoot, "iris");
        Path generationDirectory = ensureChildDirectory(irisDirectory, "generation");
        Path boundaryDirectory = ensureChildDirectory(generationDirectory, "boundaries");
        if (!boundaryDirectory.equals(directory)) {
            throw new IOException(subject + " resolved outside its storage path: " + boundaryDirectory);
        }
    }

    void validateAncestors() throws IOException {
        requireSafeDirectory(dimensionRoot);
        requireSafeDirectory(dimensionRoot.resolve("iris"));
        requireSafeDirectory(dimensionRoot.resolve("iris").resolve("generation"));
        requireSafeDirectory(directory);
    }

    static void requireRegularFile(Path path, String label) throws IOException {
        if (!Files.exists(path, LinkOption.NOFOLLOW_LINKS)) {
            throw new NoSuchFileException(path.toString());
        }
        BasicFileAttributes attributes = Files.readAttributes(
                path,
                BasicFileAttributes.class,
                LinkOption.NOFOLLOW_LINKS
        );
        if (!attributes.isRegularFile() || attributes.isSymbolicLink()) {
            throw new IOException(label + " is not a safe regular file: " + path);
        }
    }

    void publishAtomic(Path target, byte[] encoded, String kind) throws IOException {
        Path temporary = Files.createTempFile(target.getParent(), temporaryPrefix, ".tmp");
        try {
            try (FileChannel channel = FileChannel.open(
                    temporary,
                    StandardOpenOption.WRITE,
                    StandardOpenOption.TRUNCATE_EXISTING
            )) {
                writeFully(channel, ByteBuffer.wrap(encoded));
                channel.force(true);
            }
            try {
                Files.move(temporary, target, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException error) {
                throw new IOException(subject + " " + kind + " publication requires an atomic move", error);
            }
        } finally {
            Files.deleteIfExists(temporary);
        }
    }

    void forceDirectory() throws IOException {
        forceDirectory(directory);
    }

    static byte[] withChecksum(byte[] body) throws IOException {
        CRC32 checksum = new CRC32();
        checksum.update(body);
        ByteArrayOutputStream encoded = new ByteArrayOutputStream(body.length + CHECKSUM_BYTES);
        encoded.write(body);
        try (DataOutputStream output = new DataOutputStream(encoded)) {
            output.writeInt((int) checksum.getValue());
        }
        return encoded.toByteArray();
    }

    static boolean hasValidChecksum(byte[] encoded) {
        int bodyLength = encoded.length - CHECKSUM_BYTES;
        CRC32 checksum = new CRC32();
        checksum.update(encoded, 0, bodyLength);
        return ByteBuffer.wrap(encoded, bodyLength, CHECKSUM_BYTES).getInt() == (int) checksum.getValue();
    }

    /** Streams the file's body through the checksum, so a catalog of any size is verified without holding it. */
    void verifyChecksum(Path file, long fileSize, String kind) throws IOException {
        long bodyBytes = fileSize - CHECKSUM_BYTES;
        CRC32 checksum = new CRC32();
        try (FileChannel channel = FileChannel.open(file, StandardOpenOption.READ)) {
            ByteBuffer buffer = ByteBuffer.allocate(TRANSFER_BYTES);
            long remaining = bodyBytes;
            while (remaining > 0L) {
                buffer.clear();
                buffer.limit((int) Math.min(buffer.capacity(), remaining));
                readFully(channel, buffer);
                buffer.flip();
                checksum.update(buffer);
                remaining -= buffer.limit();
            }
            ByteBuffer stored = ByteBuffer.allocate(CHECKSUM_BYTES);
            readFully(channel, stored);
            stored.flip();
            if (stored.getInt() != (int) checksum.getValue()) {
                throw new IOException("Invalid " + kind + " " + file + ": checksum mismatch");
            }
        }
    }

    private Path ensureChildDirectory(Path parent, String name) throws IOException {
        Path child = parent.resolve(name);
        if (Files.exists(child, LinkOption.NOFOLLOW_LINKS)) {
            requireSafeDirectory(child);
            return child;
        }
        try {
            Files.createDirectory(child);
        } catch (FileAlreadyExistsException race) {
            requireSafeDirectory(child);
            return child;
        }
        forceDirectory(parent);
        return child;
    }

    private void requireSafeDirectory(Path path) throws IOException {
        if (!Files.exists(path, LinkOption.NOFOLLOW_LINKS)) {
            throw new NoSuchFileException(path.toString());
        }
        BasicFileAttributes attributes = Files.readAttributes(
                path,
                BasicFileAttributes.class,
                LinkOption.NOFOLLOW_LINKS
        );
        if (!attributes.isDirectory() || attributes.isSymbolicLink()) {
            throw new IOException(subject + " path is not a safe directory: " + path);
        }
    }

    private void forceDirectory(Path path) throws IOException {
        if (File.separatorChar == '\\') {
            return;
        }
        try (FileChannel channel = FileChannel.open(path, StandardOpenOption.READ)) {
            channel.force(true);
        } catch (UnsupportedOperationException error) {
            throw new IOException(subject + " directory cannot be durability-synced: " + path, error);
        }
    }

    private static void writeFully(FileChannel channel, ByteBuffer buffer) throws IOException {
        while (buffer.hasRemaining()) {
            channel.write(buffer);
        }
    }

    private void readFully(FileChannel channel, ByteBuffer buffer) throws IOException {
        while (buffer.hasRemaining()) {
            if (channel.read(buffer) < 0) {
                throw new EOFException("Unexpected end of " + subject.toLowerCase(Locale.ROOT) + " data");
            }
        }
    }
}
