package art.arcane.iris.world.history;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HexFormat;

/** The {@code r.X.Z.isix} file naming the hash of a region's current shard. */
final class SemanticShardPointer {
    private static final int MAGIC = 0x49535054;
    private static final int FORMAT_VERSION = 1;
    private static final int BODY_BYTES = 48;
    private static final int HASH_BYTES = 32;

    private SemanticShardPointer() {
    }

    static String read(Path file, int expectedRegionX, int expectedRegionZ) throws IOException {
        byte[] encoded = Files.readAllBytes(file);
        if (encoded.length != BODY_BYTES + ChecksummedFiles.CHECKSUM_BYTES) {
            throw invalid(file, "invalid length " + encoded.length);
        }
        ChecksummedFiles.requireChecksum(file, encoded, SemanticShardPointer::invalid);
        try (DataInputStream input = new DataInputStream(new ByteArrayInputStream(encoded, 0, BODY_BYTES))) {
            int magic = input.readInt();
            if (magic != MAGIC) {
                throw invalid(file, "invalid magic");
            }
            int version = input.readUnsignedShort();
            if (version != FORMAT_VERSION) {
                throw invalid(file, "unsupported format version " + version);
            }
            int flags = input.readUnsignedShort();
            if (flags != 0) {
                throw invalid(file, "unsupported format flags " + flags);
            }
            int regionX = input.readInt();
            int regionZ = input.readInt();
            if (regionX != expectedRegionX || regionZ != expectedRegionZ) {
                throw invalid(file, "coordinates do not match the pointer file name");
            }
            byte[] hash = new byte[HASH_BYTES];
            input.readFully(hash);
            if (input.available() != 0) {
                throw invalid(file, "unexpected trailing data");
            }
            return HexFormat.of().formatHex(hash);
        }
    }

    static void publish(Path directory, int regionX, int regionZ, String hash) throws IOException {
        byte[] encoded = encode(regionX, regionZ, hash);
        Path target = directory.resolve(SemanticShardDirectory.pointerFileName(regionX, regionZ));
        AtomicFilePublisher.SEMANTICS.publish(target, encoded, "shard pointer");
    }

    private static byte[] encode(int regionX, int regionZ, String hash) throws IOException {
        if (hash == null || !hash.matches("[0-9a-f]{64}")) {
            throw new IOException("Generation semantic shard pointer contains an invalid hash");
        }
        ByteArrayOutputStream bodyBytes = new ByteArrayOutputStream(BODY_BYTES);
        try (DataOutputStream output = new DataOutputStream(bodyBytes)) {
            output.writeInt(MAGIC);
            output.writeShort(FORMAT_VERSION);
            output.writeShort(0);
            output.writeInt(regionX);
            output.writeInt(regionZ);
            output.write(HexFormat.of().parseHex(hash));
        }
        return ChecksummedFiles.withChecksum(bodyBytes.toByteArray());
    }

    private static IOException invalid(Path file, String reason) {
        return new IOException("Invalid generation semantic shard pointer " + file + ": " + reason);
    }
}
