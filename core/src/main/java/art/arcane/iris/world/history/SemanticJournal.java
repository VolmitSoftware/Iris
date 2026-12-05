package art.arcane.iris.world.history;

import art.arcane.iris.world.storage.DeferredDurability;
import art.arcane.iris.world.storage.Durability;

import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.CRC32;
import art.arcane.iris.generation.locator.ChunkGenerationSemantics;

/**
 * The per-region {@code .iswal} append log of claims not yet compacted into a shard. Each entry is a magic, a
 * payload length, a single-record shard and a CRC32 of that shard. A damaged final entry is a torn write and is
 * truncated away on replay; damage followed by later entries is corruption and fails closed.
 */
final class SemanticJournal {
    private static final int ENTRY_MAGIC = 0x4953574C;
    private static final int HEADER_BYTES = Integer.BYTES * 2;
    private static final long MAX_JOURNAL_BYTES = 512L * 1_024L * 1_024L;

    private SemanticJournal() {
    }

    record Replay(List<ChunkGenerationSemantics> claims, int entryCount, long validBytes) {
    }

    private record Entry(SemanticRegionShard shard, long end) {
    }

    /** The append and its rollback both failed, so the journal's contents on disk are unknown. */
    static final class AppendFailure extends IOException {
        private AppendFailure(Path file, IOException cause) {
            super("Generation semantic journal could not confirm a durable append or rollback: " + file, cause);
        }
    }

    static void append(
            Path directory,
            int regionX,
            int regionZ,
            List<ChunkGenerationSemantics> claims,
            boolean unpublished,
            DeferredDurability durability,
            boolean existing
    ) throws IOException {
        Path file = directory.resolve(SemanticShardDirectory.journalFileName(regionX, regionZ));
        boolean created = createsJournal(file, existing);
        FileChannel opened = existing
                ? FileChannel.open(file, StandardOpenOption.WRITE)
                : FileChannel.open(file, StandardOpenOption.CREATE, StandardOpenOption.WRITE);
        boolean uncertain = created;
        boolean restored = false;
        try (FileChannel channel = opened) {
            long size = channel.size();
            if (size > MAX_JOURNAL_BYTES) {
                throw invalid(file, "journal exceeds its size limit");
            }
            uncertain = true;
            try {
                writeEntries(file, channel, size, regionX, regionZ, claims);
                scheduleDurability(durability, directory, file, unpublished, created);
            } catch (IOException failure) {
                restored = rollBack(directory, channel, size, unpublished, created, failure);
                throw failure;
            }
        } catch (IOException failure) {
            if (uncertain && !restored) {
                throw new AppendFailure(file, failure);
            }
            throw failure;
        }
    }

    static Replay replay(Path file, int expectedRegionX, int expectedRegionZ) throws IOException {
        long size = Files.size(file);
        if (size > MAX_JOURNAL_BYTES) {
            throw invalid(file, "journal exceeds its size limit");
        }
        ArrayList<ChunkGenerationSemantics> claims = new ArrayList<>();
        long validBytes = 0L;
        try (RandomAccessFile input = new RandomAccessFile(file.toFile(), "rw")) {
            while (validBytes < size) {
                Entry entry = readEntry(file, input, validBytes, size);
                if (entry == null) {
                    truncateTail(input, validBytes);
                    break;
                }
                SemanticRegionShard decoded = entry.shard();
                if (decoded.regionX() != expectedRegionX
                        || decoded.regionZ() != expectedRegionZ
                        || decoded.recordCount() != 1) {
                    throw invalid(file, "entry belongs to a different region");
                }
                claims.add(decoded.records().getFirst());
                validBytes = entry.end();
            }
        }
        return new Replay(List.copyOf(claims), claims.size(), validBytes);
    }

    /** True when the append will create the journal; an existing path must be a regular file. */
    private static boolean createsJournal(Path file, boolean existing) throws IOException {
        if (existing) {
            return false;
        }
        if (!Files.exists(file, LinkOption.NOFOLLOW_LINKS)) {
            return true;
        }
        if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) {
            throw invalid(file, "path is not a regular file");
        }
        return false;
    }

    private static void scheduleDurability(
            DeferredDurability durability,
            Path directory,
            Path file,
            boolean unpublished,
            boolean created
    ) {
        if (!unpublished) {
            durability.written(file);
        }
        if (created) {
            durability.linked(directory);
        }
    }

    private static void writeEntries(
            Path file,
            FileChannel channel,
            long size,
            int regionX,
            int regionZ,
            List<ChunkGenerationSemantics> claims
    ) throws IOException {
        channel.position(size);
        long written = size;
        for (ChunkGenerationSemantics claim : claims) {
            ByteBuffer entry = encodeEntry(regionX, regionZ, claim);
            if (written > MAX_JOURNAL_BYTES - entry.remaining()) {
                throw invalid(file, "journal exceeds its size limit");
            }
            written += entry.remaining();
            while (entry.hasRemaining()) {
                channel.write(entry);
            }
        }
    }

    /** Truncates back to the size before the append; true when that rollback itself is durable. */
    private static boolean rollBack(
            Path directory,
            FileChannel channel,
            long size,
            boolean unpublished,
            boolean created,
            IOException failure
    ) {
        try {
            channel.truncate(size);
            if (!unpublished) {
                Durability.force(channel);
            }
            if (created) {
                AtomicFilePublisher.SEMANTICS.forceDirectory(directory);
            }
            return true;
        } catch (IOException rollback) {
            failure.addSuppressed(rollback);
            return false;
        }
    }

    private static ByteBuffer encodeEntry(int regionX, int regionZ, ChunkGenerationSemantics claim) throws IOException {
        byte[] payload = new SemanticRegionShard(regionX, regionZ).withRecord(claim).encode();
        byte[] checksummedPayload = ChecksummedFiles.withChecksum(payload);
        ByteBuffer entry = ByteBuffer.allocate(HEADER_BYTES + checksummedPayload.length);
        entry.putInt(ENTRY_MAGIC);
        entry.putInt(payload.length);
        entry.put(checksummedPayload);
        entry.flip();
        return entry;
    }

    /** The entry starting at {@code entryStart}, or null when the rest of the file is a torn final write. */
    private static Entry readEntry(Path file, RandomAccessFile input, long entryStart, long size) throws IOException {
        long remaining = size - entryStart;
        if (remaining < HEADER_BYTES) {
            return null;
        }
        input.seek(entryStart);
        int magic = input.readInt();
        int payloadLength = input.readInt();
        if (magic != ENTRY_MAGIC || payloadLength <= 0 || payloadLength > SemanticShardCodec.MAX_FILE_BYTES) {
            if (hasLaterEntryMagic(input, entryStart + 1L, size)) {
                throw invalid(file, "corrupt interior entry header at byte " + entryStart);
            }
            return null;
        }
        long entryLength = HEADER_BYTES + (long) payloadLength + ChecksummedFiles.CHECKSUM_BYTES;
        if (entryLength > remaining) {
            if (hasLaterEntryMagic(input, entryStart + HEADER_BYTES, size)) {
                throw invalid(file, "corrupt interior entry length at byte " + entryStart);
            }
            return null;
        }
        long entryEnd = entryStart + entryLength;
        SemanticRegionShard decoded = readPayload(file, input, payloadLength, entryStart, entryEnd < size);
        return decoded == null ? null : new Entry(decoded, entryEnd);
    }

    private static SemanticRegionShard readPayload(
            Path file,
            RandomAccessFile input,
            int payloadLength,
            long entryStart,
            boolean interior
    ) throws IOException {
        byte[] payload = new byte[payloadLength];
        input.readFully(payload);
        int expectedChecksum = input.readInt();
        CRC32 checksum = new CRC32();
        checksum.update(payload);
        if ((int) checksum.getValue() != expectedChecksum) {
            if (interior) {
                throw invalid(file, "checksum mismatch in interior entry at byte " + entryStart);
            }
            return null;
        }
        try {
            return SemanticShardCodec.decode(file, payload);
        } catch (IOException error) {
            if (interior) {
                throw invalid(file, "invalid interior entry at byte " + entryStart, error);
            }
            return null;
        }
    }

    private static boolean hasLaterEntryMagic(
            RandomAccessFile input,
            long start,
            long fileSize
    ) throws IOException {
        if (fileSize - start < Integer.BYTES) {
            return false;
        }
        input.seek(start);
        int window = 0;
        int loaded = 0;
        for (long position = start; position < fileSize; position++) {
            window = (window << Byte.SIZE) | input.readUnsignedByte();
            loaded++;
            if (loaded >= Integer.BYTES && window == ENTRY_MAGIC) {
                return true;
            }
        }
        return false;
    }

    private static void truncateTail(RandomAccessFile file, long length) throws IOException {
        file.setLength(length);
        Durability.force(file.getFD());
    }

    private static IOException invalid(Path file, String reason) {
        return new IOException("Invalid generation semantic journal " + file + ": " + reason);
    }

    private static IOException invalid(Path file, String reason, Throwable cause) {
        return new IOException("Invalid generation semantic journal " + file + ": " + reason, cause);
    }
}
