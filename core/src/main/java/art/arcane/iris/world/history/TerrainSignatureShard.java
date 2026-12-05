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
import java.util.ArrayList;
import java.util.List;

/**
 * One terrain cell's signatures as a content-addressed file: a header, then each signature after its column's
 * position inside the cell, in x-then-z order.
 */
final class TerrainSignatureShard {
    private static final String FILE_SUFFIX = ".irtm";
    private static final String LABEL = "Terrain boundary shard";
    private static final int MAGIC = 0x4952544D;
    private static final int SCHEMA_VERSION = 3;
    private static final int FIXED_BODY_BYTES = 12;
    private static final int MAX_FILE_BYTES = 64 * 1_024 * 1_024;

    private TerrainSignatureShard() {
    }

    /** Publishes the cell under its content hash, or verifies the shard already published under it. */
    static String publish(BoundaryStorage storage, List<TerrainBoundarySignature> signatures, int cellX, int cellZ)
            throws IOException {
        byte[] encoded = encode(signatures, cellX, cellZ);
        String hash = ContentHash.sha256(encoded);
        Path target = storage.directory().resolve(fileName(hash));
        if (Files.exists(target, LinkOption.NOFOLLOW_LINKS)) {
            load(storage.directory(), hash, cellX, cellZ);
            return hash;
        }
        try {
            storage.publishAtomic(target, encoded, "terrain signature shard");
        } catch (FileAlreadyExistsException race) {
            load(storage.directory(), hash, cellX, cellZ);
        }
        return hash;
    }

    static List<TerrainBoundarySignature> load(Path directory, String hash, int cellX, int cellZ) throws IOException {
        Path file = directory.resolve(fileName(hash));
        BoundaryStorage.requireRegularFile(file, LABEL);
        return read(file, hash, cellX, cellZ);
    }

    private static byte[] encode(List<TerrainBoundarySignature> signatures, int cellX, int cellZ) throws IOException {
        if (signatures.isEmpty() || signatures.size() > TerrainCellGrid.MAX_CELL_ENTRIES) {
            throw new IOException("Terrain boundary cell is empty or exceeds its entry limit");
        }
        ByteArrayOutputStream bodyBytes = new ByteArrayOutputStream();
        try (DataOutputStream output = new DataOutputStream(bodyBytes)) {
            output.writeInt(MAGIC);
            output.writeShort(SCHEMA_VERSION);
            output.writeShort(0);
            output.writeInt(signatures.size());
            for (TerrainBoundarySignature signature : signatures) {
                writeEntry(output, signature, cellX, cellZ);
                if (bodyBytes.size() > MAX_FILE_BYTES - BoundaryStorage.CHECKSUM_BYTES) {
                    throw new IOException("Terrain boundary shard exceeds its size limit");
                }
            }
        }
        return BoundaryStorage.withChecksum(bodyBytes.toByteArray());
    }

    private static void writeEntry(DataOutputStream output, TerrainBoundarySignature signature, int cellX, int cellZ)
            throws IOException {
        int localX = Math.subtractExact(signature.blockX(), Math.multiplyExact(cellX, TerrainCellGrid.CELL_SIZE));
        int localZ = Math.subtractExact(signature.blockZ(), Math.multiplyExact(cellZ, TerrainCellGrid.CELL_SIZE));
        if (localX < 0 || localX >= TerrainCellGrid.CELL_SIZE || localZ < 0 || localZ >= TerrainCellGrid.CELL_SIZE) {
            throw new IOException("Terrain signature does not belong to its cell");
        }
        output.writeByte(localX);
        output.writeByte(localZ);
        TerrainSignatureCodec.write(output, signature);
    }

    private static List<TerrainBoundarySignature> read(Path file, String expectedHash, int cellX, int cellZ)
            throws IOException {
        byte[] encoded = readIntact(file, expectedHash);
        int bodyLength = encoded.length - BoundaryStorage.CHECKSUM_BYTES;
        try (DataInputStream input = new DataInputStream(new ByteArrayInputStream(encoded, 0, bodyLength))) {
            int count = readHeader(file, input);
            List<TerrainBoundarySignature> signatures = readEntries(file, input, count, cellX, cellZ);
            if (input.available() != 0) {
                throw TerrainSignatureCodec.invalid(file, "unexpected trailing terrain signature shard data");
            }
            return signatures;
        } catch (IllegalArgumentException | ArithmeticException error) {
            throw TerrainSignatureCodec.invalid(file, "invalid terrain signature content", error);
        }
    }

    private static byte[] readIntact(Path file, String expectedHash) throws IOException {
        long size = Files.size(file);
        if (size < FIXED_BODY_BYTES + BoundaryStorage.CHECKSUM_BYTES || size > MAX_FILE_BYTES) {
            throw TerrainSignatureCodec.invalid(file, "terrain signature shard has an invalid length");
        }
        byte[] encoded = Files.readAllBytes(file);
        if (!ContentHash.sha256(encoded).equals(expectedHash)) {
            throw TerrainSignatureCodec.invalid(file, "terrain signature shard content hash mismatch");
        }
        if (!BoundaryStorage.hasValidChecksum(encoded)) {
            throw TerrainSignatureCodec.invalid(file, "terrain signature shard checksum mismatch");
        }
        return encoded;
    }

    private static int readHeader(Path file, DataInputStream input) throws IOException {
        if (input.readInt() != MAGIC) {
            throw TerrainSignatureCodec.invalid(file, "terrain signature shard has invalid magic");
        }
        int version = input.readUnsignedShort();
        if (version != SCHEMA_VERSION) {
            throw TerrainSignatureCodec.invalid(file, "terrain signature shard has unsupported schema version " + version);
        }
        if (input.readUnsignedShort() != 0) {
            throw TerrainSignatureCodec.invalid(file, "terrain signature shard has unsupported flags");
        }
        int count = input.readInt();
        if (count <= 0 || count > TerrainCellGrid.MAX_CELL_ENTRIES) {
            throw TerrainSignatureCodec.invalid(file, "terrain signature shard has invalid entry count " + count);
        }
        return count;
    }

    private static List<TerrainBoundarySignature> readEntries(
            Path file,
            DataInputStream input,
            int count,
            int cellX,
            int cellZ
    ) throws IOException {
        ArrayList<TerrainBoundarySignature> signatures = new ArrayList<>(count);
        int previousLocalX = -1;
        int previousLocalZ = -1;
        for (int index = 0; index < count; index++) {
            int localX = input.readUnsignedByte();
            int localZ = input.readUnsignedByte();
            if (localX >= TerrainCellGrid.CELL_SIZE || localZ >= TerrainCellGrid.CELL_SIZE
                    || index > 0 && compareLocal(previousLocalX, previousLocalZ, localX, localZ) >= 0) {
                throw TerrainSignatureCodec.invalid(file, "terrain signature shard coordinates are not canonical");
            }
            int blockX = Math.addExact(Math.multiplyExact(cellX, TerrainCellGrid.CELL_SIZE), localX);
            int blockZ = Math.addExact(Math.multiplyExact(cellZ, TerrainCellGrid.CELL_SIZE), localZ);
            signatures.add(TerrainSignatureCodec.read(file, input, blockX, blockZ));
            previousLocalX = localX;
            previousLocalZ = localZ;
        }
        return List.copyOf(signatures);
    }

    private static int compareLocal(int firstX, int firstZ, int secondX, int secondZ) {
        int xComparison = Integer.compare(firstX, secondX);
        return xComparison != 0 ? xComparison : Integer.compare(firstZ, secondZ);
    }

    private static String fileName(String hash) {
        return "terrain-cell-" + hash + FILE_SUFFIX;
    }
}
