package art.arcane.iris.world.history;

import art.arcane.iris.world.storage.Durability;

import java.io.File;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;

/**
 * Replaces a whole file by writing a forced temporary sibling and renaming it over the target atomically, then
 * forcing the directory so the rename itself survives a crash.
 */
enum AtomicFilePublisher {
    /** Semantic index files: forced only while the durability mode is not relaxed. */
    SEMANTICS("Generation semantics require atomic %s publication", "Generation semantic directory cannot be durability-synced", false),
    /** Ownership files: always forced, whatever the durability mode. */
    OWNERSHIP("Generation ownership requires atomic %s publication", "Generation ownership directory cannot be durability-synced", true);

    private final String atomicMoveFailure;
    private final String directorySyncFailure;
    private final boolean alwaysForced;

    AtomicFilePublisher(String atomicMoveFailure, String directorySyncFailure, boolean alwaysForced) {
        this.atomicMoveFailure = atomicMoveFailure;
        this.directorySyncFailure = directorySyncFailure;
        this.alwaysForced = alwaysForced;
    }

    void publish(Path target, byte[] encoded, String kind) throws IOException {
        Path directory = target.getParent();
        Path temporary = Files.createTempFile(directory, "." + target.getFileName() + "-", ".tmp");
        try {
            writeForced(temporary, encoded);
            try {
                Files.move(
                        temporary,
                        target,
                        StandardCopyOption.ATOMIC_MOVE,
                        StandardCopyOption.REPLACE_EXISTING
                );
            } catch (AtomicMoveNotSupportedException error) {
                throw new IOException(atomicMoveFailure.formatted(kind), error);
            }
            forceDirectory(directory);
        } finally {
            Files.deleteIfExists(temporary);
        }
    }

    void forceDirectory(Path directory) throws IOException {
        if (!alwaysForced && !Durability.enabled()) {
            return;
        }
        if (File.separatorChar == '\\') {
            return;
        }
        try (FileChannel channel = FileChannel.open(directory, StandardOpenOption.READ)) {
            force(channel);
        } catch (UnsupportedOperationException error) {
            throw new IOException(directorySyncFailure, error);
        }
    }

    private void writeForced(Path file, byte[] encoded) throws IOException {
        try (FileChannel channel = FileChannel.open(
                file,
                StandardOpenOption.WRITE,
                StandardOpenOption.TRUNCATE_EXISTING
        )) {
            ByteBuffer buffer = ByteBuffer.wrap(encoded);
            while (buffer.hasRemaining()) {
                channel.write(buffer);
            }
            force(channel);
        }
    }

    private void force(FileChannel channel) throws IOException {
        if (alwaysForced) {
            channel.force(true);
            return;
        }
        Durability.force(channel);
    }
}
