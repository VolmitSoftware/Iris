package art.arcane.iris.world.history;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;

/**
 * One region's historical chunks as a content-addressed file: a bit per chunk of the region, set for every chunk
 * the boundary covers. A shard is never empty, since a region without chunks has no catalog entry.
 */
final class BoundaryMaskShard {
    static final int MASK_BYTES = RegionChunkGrid.CHUNK_COUNT / Byte.SIZE;
    private static final String FILE_SUFFIX = ".irbm";
    private static final String LABEL = "Generation boundary mask";
    private static final int MAGIC = 0x4952424D;
    private static final int SCHEMA_VERSION = 1;
    private static final int HEADER_BYTES = 8;
    private static final int BODY_BYTES = HEADER_BYTES + MASK_BYTES;

    private BoundaryMaskShard() {
    }

    /** Publishes the mask under its content hash, or verifies the shard already published under it. */
    static String publish(BoundaryStorage storage, byte[] mask) throws IOException {
        byte[] encoded = encode(mask);
        String hash = ContentHash.sha256(encoded);
        Path target = storage.directory().resolve(fileName(hash));
        if (Files.exists(target, LinkOption.NOFOLLOW_LINKS)) {
            load(storage.directory(), hash);
            return hash;
        }
        try {
            storage.publishAtomic(target, encoded, "mask shard");
            storage.forceDirectory();
        } catch (FileAlreadyExistsException race) {
            load(storage.directory(), hash);
        }
        return hash;
    }

    static byte[] load(Path directory, String hash) throws IOException {
        Path file = directory.resolve(fileName(hash));
        BoundaryStorage.requireRegularFile(file, LABEL);
        return read(file, hash);
    }

    static int countBits(byte[] mask) {
        int count = 0;
        for (byte value : mask) {
            count += Integer.bitCount(value & 0xff);
        }
        return count;
    }

    static boolean contains(byte[] mask, int chunkIndex) {
        return (mask[chunkIndex >>> 3] & bit(chunkIndex)) != 0;
    }

    /** Sets the chunk's bit and reports whether it was clear before. */
    static boolean add(byte[] mask, int chunkIndex) {
        if (contains(mask, chunkIndex)) {
            return false;
        }
        mask[chunkIndex >>> 3] = (byte) (mask[chunkIndex >>> 3] | bit(chunkIndex));
        return true;
    }

    private static int bit(int chunkIndex) {
        return 1 << (chunkIndex & 7);
    }

    private static byte[] encode(byte[] mask) throws IOException {
        if (mask.length != MASK_BYTES || countBits(mask) == 0) {
            throw new IOException("Generation boundary mask is empty or malformed");
        }
        ByteArrayOutputStream bodyBytes = new ByteArrayOutputStream(BODY_BYTES);
        try (DataOutputStream output = new DataOutputStream(bodyBytes)) {
            output.writeInt(MAGIC);
            output.writeShort(SCHEMA_VERSION);
            output.writeShort(0);
            output.write(mask);
        }
        return BoundaryStorage.withChecksum(bodyBytes.toByteArray());
    }

    private static byte[] read(Path file, String expectedHash) throws IOException {
        byte[] encoded = Files.readAllBytes(file);
        requireIntact(file, encoded, expectedHash);
        try (DataInputStream input = new DataInputStream(new ByteArrayInputStream(encoded, 0, BODY_BYTES))) {
            requireFormat(file, input);
            byte[] mask = input.readNBytes(MASK_BYTES);
            if (mask.length != MASK_BYTES || countBits(mask) == 0 || input.available() != 0) {
                throw invalid(file, "malformed mask");
            }
            return mask;
        }
    }

    private static void requireIntact(Path file, byte[] encoded, String expectedHash) throws IOException {
        if (encoded.length != BODY_BYTES + BoundaryStorage.CHECKSUM_BYTES) {
            throw invalid(file, "invalid length");
        }
        if (!ContentHash.sha256(encoded).equals(expectedHash)) {
            throw invalid(file, "content hash mismatch");
        }
        if (!BoundaryStorage.hasValidChecksum(encoded)) {
            throw invalid(file, "checksum mismatch");
        }
    }

    private static void requireFormat(Path file, DataInputStream input) throws IOException {
        if (input.readInt() != MAGIC) {
            throw invalid(file, "invalid magic");
        }
        int version = input.readUnsignedShort();
        if (version != SCHEMA_VERSION) {
            throw invalid(file, "unsupported schema version " + version);
        }
        if (input.readUnsignedShort() != 0) {
            throw invalid(file, "unsupported flags");
        }
    }

    private static String fileName(String hash) {
        return "chunk-mask-" + hash + FILE_SUFFIX;
    }

    private static IOException invalid(Path file, String reason) {
        return new IOException("Invalid generation boundary mask " + file + ": " + reason);
    }
}
