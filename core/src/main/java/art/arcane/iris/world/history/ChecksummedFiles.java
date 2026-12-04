package art.arcane.iris.world.history;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.zip.CRC32;

/** Small binary files whose body is followed by a CRC32 of that body, read whole and failing closed. */
final class ChecksummedFiles {
    static final int CHECKSUM_BYTES = Integer.BYTES;

    private ChecksummedFiles() {
    }

    /** Builds the exception a file format reports for a file it rejects. */
    @FunctionalInterface
    interface Invalid {
        IOException describe(Path file, String reason);
    }

    static byte[] withChecksum(byte[] body) throws IOException {
        CRC32 checksum = new CRC32();
        checksum.update(body);
        ByteArrayOutputStream encodedBytes = new ByteArrayOutputStream(body.length + CHECKSUM_BYTES);
        encodedBytes.write(body);
        try (DataOutputStream output = new DataOutputStream(encodedBytes)) {
            output.writeInt((int) checksum.getValue());
        }
        return encodedBytes.toByteArray();
    }

    static int bodyLength(byte[] encoded) {
        return encoded.length - CHECKSUM_BYTES;
    }

    static boolean checksumMatches(byte[] encoded) {
        int bodyLength = bodyLength(encoded);
        int expected = ByteBuffer.wrap(encoded, bodyLength, CHECKSUM_BYTES).getInt();
        CRC32 checksum = new CRC32();
        checksum.update(encoded, 0, bodyLength);
        return (int) checksum.getValue() == expected;
    }

    static void requireChecksum(Path file, byte[] encoded, Invalid invalid) throws IOException {
        if (!checksumMatches(encoded)) {
            throw invalid.describe(file, "checksum mismatch");
        }
    }

    /** Reads the whole file, rejecting it before and after the read when its size is outside the bounds. */
    static byte[] readBounded(Path file, int minimumBytes, int maximumBytes, Invalid invalid) throws IOException {
        long size = Files.size(file);
        if (size < minimumBytes) {
            throw invalid.describe(file, "truncated data");
        }
        if (size > maximumBytes) {
            throw invalid.describe(file, "file is too large");
        }
        byte[] encoded = Files.readAllBytes(file);
        if (encoded.length > maximumBytes) {
            throw invalid.describe(file, "file is too large");
        }
        return encoded;
    }
}
