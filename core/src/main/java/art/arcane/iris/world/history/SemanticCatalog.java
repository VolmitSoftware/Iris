package art.arcane.iris.world.history;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

/** The {@code index.isix} file listing every region that has a published shard, in region order. */
final class SemanticCatalog {
    private static final int MAGIC = 0x49534958;
    private static final int FORMAT_VERSION = 1;
    private static final int FIXED_BODY_BYTES = 12;
    private static final int MAX_FILE_BYTES = 64 * 1_024 * 1_024;
    private static final int ENTRY_BYTES = 2 * Integer.BYTES;
    private static final int MAXIMUM_ENTRIES =
            (MAX_FILE_BYTES - FIXED_BODY_BYTES - ChecksummedFiles.CHECKSUM_BYTES) / ENTRY_BYTES;

    private SemanticCatalog() {
    }

    static Set<Long> read(Path file) throws IOException {
        byte[] encoded = ChecksummedFiles.readBounded(file, FIXED_BODY_BYTES + ChecksummedFiles.CHECKSUM_BYTES,
                MAX_FILE_BYTES, SemanticCatalog::invalid);
        ChecksummedFiles.requireChecksum(file, encoded, SemanticCatalog::invalid);
        int bodyLength = ChecksummedFiles.bodyLength(encoded);
        try (DataInputStream input = new DataInputStream(new ByteArrayInputStream(encoded, 0, bodyLength))) {
            int count = readHeader(file, input);
            Set<Long> entries = readEntries(file, input, count);
            if (input.available() != 0) {
                throw invalid(file, "unexpected trailing data");
            }
            return entries;
        } catch (EOFException error) {
            throw invalid(file, "truncated data", error);
        }
    }

    static void publish(Path directory, Set<Long> regionKeys) throws IOException {
        byte[] encoded = encode(regionKeys);
        Path target = directory.resolve(SemanticShardDirectory.CATALOG_FILE_NAME);
        AtomicFilePublisher.SEMANTICS.publish(target, encoded, "catalog");
    }

    private static byte[] encode(Set<Long> regionKeys) throws IOException {
        List<Long> entries = new ArrayList<>(regionKeys);
        entries.sort(RegionChunkGrid::compareRegionKeys);
        ByteArrayOutputStream bodyBytes = new ByteArrayOutputStream(FIXED_BODY_BYTES + entries.size() * ENTRY_BYTES);
        try (DataOutputStream output = new DataOutputStream(bodyBytes)) {
            output.writeInt(MAGIC);
            output.writeShort(FORMAT_VERSION);
            output.writeShort(0);
            output.writeInt(entries.size());
            for (long entry : entries) {
                output.writeInt(RegionChunkGrid.regionX(entry));
                output.writeInt(RegionChunkGrid.regionZ(entry));
            }
        }
        byte[] body = bodyBytes.toByteArray();
        if (body.length > MAX_FILE_BYTES - ChecksummedFiles.CHECKSUM_BYTES) {
            throw new IOException("Generation semantic catalog exceeds its size limit");
        }
        return ChecksummedFiles.withChecksum(body);
    }

    private static int readHeader(Path file, DataInputStream input) throws IOException {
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
        int count = input.readInt();
        if (count < 0 || count > MAXIMUM_ENTRIES) {
            throw invalid(file, "invalid shard count " + count);
        }
        return count;
    }

    private static Set<Long> readEntries(Path file, DataInputStream input, int count) throws IOException {
        TreeSet<Long> entries = new TreeSet<>(RegionChunkGrid::compareRegionKeys);
        int previousRegionX = 0;
        int previousRegionZ = 0;
        for (int index = 0; index < count; index++) {
            int regionX = input.readInt();
            int regionZ = input.readInt();
            SemanticShardCodec.requireRegionCoordinate(file, regionX);
            SemanticShardCodec.requireRegionCoordinate(file, regionZ);
            if (index > 0 && RegionChunkGrid.compareRegions(previousRegionX, previousRegionZ, regionX, regionZ) >= 0) {
                throw invalid(file, "shard entries are not in canonical order");
            }
            entries.add(RegionChunkGrid.packRegion(regionX, regionZ));
            previousRegionX = regionX;
            previousRegionZ = regionZ;
        }
        return entries;
    }

    private static IOException invalid(Path file, String reason) {
        return new IOException("Invalid generation semantic catalog " + file + ": " + reason);
    }

    private static IOException invalid(Path file, String reason, Throwable cause) {
        return new IOException("Invalid generation semantic catalog " + file + ": " + reason, cause);
    }
}
