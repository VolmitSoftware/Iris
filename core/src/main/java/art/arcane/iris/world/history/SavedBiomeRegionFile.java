package art.arcane.iris.world.history;

import art.arcane.iris.world.storage.DeferredDurability;
import art.arcane.iris.world.storage.Durability;

import java.io.BufferedInputStream;
import java.io.DataInputStream;
import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.ByteBuffer;
import java.nio.channels.Channels;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.List;
import java.util.function.Consumer;
import java.util.zip.CRC32;

/**
 * One saved biome region file and its in-memory index. The file is a checksummed header followed by appended records,
 * each framed as its body length, the body and the body's CRC32. The index maps each of the region's chunk slots to
 * the offset of its record.
 */
final class SavedBiomeRegionFile {
    static final int REGION_SHIFT = 5;
    static final int REGION_CHUNKS = 1024;
    static final int RECORD_FRAME_BYTES = 2 * Integer.BYTES;

    private static final int REGION_MASK = 31;
    private static final int MAGIC = 0x4942494F;
    private static final int FORMAT_VERSION = 1;
    private static final int HEADER_BYTES = 20;
    private static final int CHECKSUM_BYTES = Integer.BYTES;
    private static final int RECORD_COORDINATE_BYTES = 2 * Integer.BYTES;
    private static final int MINIMUM_RECORD_BYTES = 12;
    private static final long MAXIMUM_REGION_BYTES = 1024L * 1024L * 1024L;
    private static final int INDEX_READ_BUFFER_BYTES = 65536;
    private static final int RECORD_SCAN_BUFFER_BYTES = 8192;

    private final Path path;
    private final int regionX;
    private final int regionZ;
    private final long[] offsets = new long[REGION_CHUNKS];
    private final int[] lengths = new int[REGION_CHUNKS];
    private boolean fileReady;

    private SavedBiomeRegionFile(Path path, int regionX, int regionZ) {
        this.path = path;
        this.regionX = regionX;
        this.regionZ = regionZ;
    }

    static SavedBiomeRegionFile open(Path directory, int regionX, int regionZ) throws IOException {
        SavedBiomeRegionFile region = new SavedBiomeRegionFile(
                directory.resolve("r." + regionX + "." + regionZ + ".ibio"), regionX, regionZ);
        if (Files.exists(region.path, LinkOption.NOFOLLOW_LINKS)) {
            region.loadIndex();
        }
        return region;
    }

    static int slot(int chunkX, int chunkZ) {
        return (chunkZ & REGION_MASK) * (REGION_MASK + 1) + (chunkX & REGION_MASK);
    }

    static byte[] frame(byte[] body) {
        return ByteBuffer.allocate(body.length + RECORD_FRAME_BYTES)
                .putInt(body.length).put(body).putInt(checksum(body)).array();
    }

    static void forceDirectory(Path path) throws IOException {
        if (File.separatorChar == '\\' || !Durability.enabled()) {
            return;
        }
        try (FileChannel channel = FileChannel.open(path, StandardOpenOption.READ)) {
            Durability.force(channel);
        } catch (UnsupportedOperationException failure) {
            throw new IOException("Saved biome directory cannot be durability-synced: " + path, failure);
        }
    }

    int regionX() {
        return regionX;
    }

    int regionZ() {
        return regionZ;
    }

    boolean isReady() {
        return fileReady;
    }

    boolean contains(int slot) {
        return offsets[slot] != 0L;
    }

    SavedBiomeChunk read(int slot) throws IOException {
        SavedBiomeChunk result = SavedBiomeCodec.decode(readBody(slot));
        if (result.chunkX() >> REGION_SHIFT != regionX || result.chunkZ() >> REGION_SHIFT != regionZ
                || slot(result.chunkX(), result.chunkZ()) != slot) {
            throw new IOException("Saved biome record coordinates do not match its index: " + path);
        }
        return result;
    }

    void index(int slot, long offset, int bodyLength) {
        offsets[slot] = offset;
        lengths[slot] = bodyLength;
    }

    /** Creates the file with its header when it does not exist yet, publishing it atomically. */
    void createIfMissing(Path directory) throws IOException {
        Files.createDirectories(directory);
        if (Files.exists(path, LinkOption.NOFOLLOW_LINKS)) {
            if (!Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS)) {
                throw new IOException("Saved biome region is not a regular file: " + path);
            }
            fileReady = true;
            return;
        }
        ByteBuffer header = ByteBuffer.allocate(HEADER_BYTES);
        header.putInt(MAGIC).putInt(FORMAT_VERSION).putInt(regionX).putInt(regionZ);
        header.putInt(checksum(header.array(), HEADER_BYTES - CHECKSUM_BYTES));
        Path temporary = Files.createTempFile(directory, ".biomes-", ".tmp");
        try {
            try (FileChannel output = FileChannel.open(temporary, StandardOpenOption.WRITE)) {
                header.flip();
                while (header.hasRemaining()) {
                    output.write(header);
                }
                Durability.force(output);
            }
            Files.move(temporary, path, StandardCopyOption.ATOMIC_MOVE);
            forceDirectory(directory);
            fileReady = true;
        } finally {
            Files.deleteIfExists(temporary);
        }
    }

    /**
     * Appends framed records and returns the offset of the first. A failed write is rolled back to the previous
     * length; when that rollback, or closing after a complete append, fails, the file state is uncertain and
     * {@code uncertainAppend} receives the failure before it is thrown.
     */
    long append(
            List<byte[]> records,
            boolean published,
            DeferredDurability durability,
            Consumer<IOException> uncertainAppend
    ) throws IOException {
        long offset = 0L;
        boolean appendCompleted = false;
        try (RandomAccessFile output = new RandomAccessFile(path.toFile(), "rw")) {
            offset = output.length();
            ByteBuffer[] buffers = new ByteBuffer[records.size()];
            long length = 0L;
            for (int index = 0; index < buffers.length; index++) {
                buffers[index] = ByteBuffer.wrap(records.get(index));
                length += records.get(index).length;
            }
            if (offset + length > MAXIMUM_REGION_BYTES) {
                throw new IOException("Saved biome region exceeds its storage limit: " + path);
            }
            writeOrRollBack(output, offset, buffers, published, uncertainAppend);
            if (published) {
                durability.written(path);
            }
            appendCompleted = true;
        } catch (IOException failure) {
            if (appendCompleted) {
                uncertainAppend.accept(failure);
            }
            throw failure;
        }
        return offset;
    }

    /** Copies the header and every indexed record not marked discarded into a new file that replaces this one. */
    void rewriteWithout(boolean[] discarded, Path directory) throws IOException {
        Path temporary = Files.createTempFile(directory, ".biomes-", ".tmp");
        try {
            try (FileChannel input = FileChannel.open(path, StandardOpenOption.READ);
                 FileChannel output = FileChannel.open(temporary, StandardOpenOption.WRITE)) {
                transfer(input, output, 0L, HEADER_BYTES);
                for (int slot = 0; slot < REGION_CHUNKS; slot++) {
                    if (offsets[slot] != 0L && !discarded[slot]) {
                        transfer(input, output, offsets[slot], lengths[slot] + (long) RECORD_FRAME_BYTES);
                    }
                }
                Durability.force(output);
            }
            Files.move(temporary, path, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(temporary);
        }
    }

    private static void writeOrRollBack(
            RandomAccessFile output,
            long offset,
            ByteBuffer[] buffers,
            boolean published,
            Consumer<IOException> uncertainAppend
    ) throws IOException {
        try {
            output.seek(offset);
            FileChannel channel = output.getChannel();
            int firstBuffer = 0;
            while (firstBuffer < buffers.length) {
                channel.write(buffers, firstBuffer, buffers.length - firstBuffer);
                while (firstBuffer < buffers.length && !buffers[firstBuffer].hasRemaining()) {
                    firstBuffer++;
                }
            }
        } catch (IOException failure) {
            try {
                output.setLength(offset);
                if (published) {
                    Durability.force(output.getChannel());
                }
            } catch (IOException rollback) {
                failure.addSuppressed(rollback);
                uncertainAppend.accept(failure);
            }
            throw failure;
        }
    }

    private byte[] readBody(int slot) throws IOException {
        byte[] encoded = new byte[lengths[slot]];
        try (RandomAccessFile input = new RandomAccessFile(path.toFile(), "r")) {
            input.seek(offsets[slot]);
            if (input.readInt() != encoded.length) {
                throw new IOException("Saved biome record length changed: " + path);
            }
            input.readFully(encoded);
            if (input.readInt() != checksum(encoded)) {
                throw new IOException("Saved biome record checksum mismatch: " + path);
            }
        }
        return encoded;
    }

    private void loadIndex() throws IOException {
        if (!Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS)) {
            throw new IOException("Saved biome region is not a regular file: " + path);
        }
        try (RandomAccessFile file = new RandomAccessFile(path.toFile(), "rw");
             DataInputStream input = new DataInputStream(new BufferedInputStream(
                     Channels.newInputStream(file.getChannel()), INDEX_READ_BUFFER_BYTES))) {
            long fileLength = file.length();
            if (fileLength < HEADER_BYTES || fileLength > MAXIMUM_REGION_BYTES) {
                throw new IOException("Invalid saved biome region size: " + path);
            }
            requireValidHeader(input);
            indexRecords(file, input, fileLength);
        }
    }

    private void requireValidHeader(DataInputStream input) throws IOException {
        byte[] header = new byte[HEADER_BYTES];
        input.readFully(header);
        ByteBuffer fields = ByteBuffer.wrap(header);
        if (fields.getInt() != MAGIC || fields.getInt() != FORMAT_VERSION
                || fields.getInt() != regionX || fields.getInt() != regionZ
                || fields.getInt() != checksum(header, HEADER_BYTES - CHECKSUM_BYTES)) {
            throw new IOException("Invalid saved biome region header: " + path);
        }
    }

    /** Indexes every complete record; a torn record at the tail is truncated away. */
    private void indexRecords(RandomAccessFile file, DataInputStream input, long fileLength) throws IOException {
        byte[] buffer = new byte[RECORD_SCAN_BUFFER_BYTES];
        CRC32 crc = new CRC32();
        int records = 0;
        long offset = HEADER_BYTES;
        while (offset < fileLength) {
            if (fileLength - offset < Integer.BYTES) {
                truncateTail(file, offset);
                return;
            }
            int length = input.readInt();
            if (length < MINIMUM_RECORD_BYTES || length > SavedBiomeCodec.MAXIMUM_RECORD_BYTES) {
                throw new IOException("Invalid saved biome record size: " + path);
            }
            if (fileLength - offset - Integer.BYTES < length + (long) CHECKSUM_BYTES) {
                truncateTail(file, offset);
                return;
            }
            int slot = readRecordSlot(input, length, buffer, crc);
            if (++records > REGION_CHUNKS || offsets[slot] != 0L) {
                throw new IOException("Duplicate saved biome chunk record: " + path);
            }
            index(slot, offset, length);
            offset += length + (long) RECORD_FRAME_BYTES;
        }
    }

    private int readRecordSlot(DataInputStream input, int length, byte[] buffer, CRC32 crc) throws IOException {
        crc.reset();
        input.readFully(buffer, 0, RECORD_COORDINATE_BYTES);
        crc.update(buffer, 0, RECORD_COORDINATE_BYTES);
        ByteBuffer coordinates = ByteBuffer.wrap(buffer, 0, RECORD_COORDINATE_BYTES);
        int chunkX = coordinates.getInt();
        int chunkZ = coordinates.getInt();
        for (int remaining = length - RECORD_COORDINATE_BYTES; remaining > 0;) {
            int count = Math.min(remaining, buffer.length);
            input.readFully(buffer, 0, count);
            crc.update(buffer, 0, count);
            remaining -= count;
        }
        if (input.readInt() != (int) crc.getValue()
                || chunkX >> REGION_SHIFT != regionX || chunkZ >> REGION_SHIFT != regionZ) {
            throw new IOException("Invalid saved biome record checksum or coordinates: " + path);
        }
        return slot(chunkX, chunkZ);
    }

    private static void transfer(FileChannel input, FileChannel output, long offset, long length) throws IOException {
        long position = offset;
        long remaining = length;
        while (remaining > 0L) {
            long count = input.transferTo(position, remaining, output);
            if (count <= 0L) {
                throw new IOException("Saved biome region ended during rewrite");
            }
            position += count;
            remaining -= count;
        }
    }

    private static void truncateTail(RandomAccessFile file, long length) throws IOException {
        file.setLength(length);
        Durability.force(file.getChannel());
    }

    private static int checksum(byte[] bytes) {
        return checksum(bytes, bytes.length);
    }

    private static int checksum(byte[] bytes, int length) {
        CRC32 checksum = new CRC32();
        checksum.update(bytes, 0, length);
        return (int) checksum.getValue();
    }
}
