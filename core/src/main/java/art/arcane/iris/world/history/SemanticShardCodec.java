package art.arcane.iris.world.history;

import art.arcane.iris.generation.hydrology.query.HydrologyFeatureType;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import art.arcane.iris.generation.locator.ChunkGenerationSemantics;

/**
 * The {@code .isem} shard format: a fixed header, the region summary, a sorted key palette and the chunk
 * records in index order, followed by a CRC32. Shards are content addressed by the SHA-256 of their bytes.
 */
final class SemanticShardCodec {
    static final int MAX_FILE_BYTES = 64 * 1_024 * 1_024;
    static final int MAX_PALETTE_KEYS = 65_535;
    private static final int MAGIC = 0x4953454D;
    private static final int FORMAT_VERSION = 7;
    private static final int LEGACY_HYDROLOGY_FORMAT_VERSION = 6;
    private static final int FIXED_BODY_BYTES = 28;
    private static final int INITIAL_BODY_BYTES = 8_192;

    private SemanticShardCodec() {
    }

    record Metadata(int regionX, int regionZ, int recordCount) {
    }

    record Summary(int regionX, int regionZ, int recordCount, SemanticRegionSummary semantics) {
    }

    private record Header(
            int regionX,
            int regionZ,
            int recordCount,
            int paletteSize,
            int summaryLength,
            boolean legacyHydrology
    ) {
    }

    static SemanticRegionShard read(Path file, String expectedHash) throws IOException {
        return decode(file, readHashed(file, expectedHash));
    }

    static Metadata readMetadata(Path file, String expectedHash) throws IOException {
        byte[] encoded = readHashed(file, expectedHash);
        ChecksummedFiles.requireChecksum(file, encoded, SemanticShardCodec::invalid);
        try (DataInputStream input = body(encoded)) {
            Header header = readHeader(file, input);
            return new Metadata(header.regionX(), header.regionZ(), header.recordCount());
        } catch (EOFException error) {
            throw invalid(file, "truncated data", error);
        }
    }

    static Summary readSummary(Path file, String expectedHash) throws IOException {
        byte[] encoded = readHashed(file, expectedHash);
        ChecksummedFiles.requireChecksum(file, encoded, SemanticShardCodec::invalid);
        try (DataInputStream input = body(encoded)) {
            Header header = readHeader(file, input);
            SemanticRegionSummary summary = readStoredSummary(file, input, header);
            return new Summary(header.regionX(), header.regionZ(), header.recordCount(), summary);
        } catch (EOFException error) {
            throw invalid(file, "truncated data", error);
        } catch (IllegalArgumentException | NullPointerException error) {
            throw invalid(file, "invalid semantic summary", error);
        }
    }

    static SemanticRegionShard decode(Path source, byte[] encoded) throws IOException {
        if (encoded.length < FIXED_BODY_BYTES + ChecksummedFiles.CHECKSUM_BYTES) {
            throw invalid(source, "truncated data");
        }
        if (encoded.length > MAX_FILE_BYTES) {
            throw invalid(source, "file is too large");
        }
        ChecksummedFiles.requireChecksum(source, encoded, SemanticShardCodec::invalid);
        try (DataInputStream input = body(encoded)) {
            Header header = readHeader(source, input);
            SemanticRegionSummary storedSummary = readStoredSummary(source, input, header);
            SemanticRegionShard region = readRecords(source, input, header);
            if (input.available() != 0) {
                throw invalid(source, "unexpected trailing data");
            }
            if (!region.summary().equals(storedSummary)) {
                throw invalid(source, "summary does not match semantic records");
            }
            return region;
        } catch (EOFException error) {
            throw invalid(source, "truncated data", error);
        } catch (IllegalArgumentException | NullPointerException error) {
            throw invalid(source, "invalid semantic record", error);
        }
    }

    static byte[] encode(SemanticRegionShard region) throws IOException {
        List<String> palette = SemanticRecordWriter.palette(region);
        ByteArrayOutputStream bodyBytes = new ByteArrayOutputStream(INITIAL_BODY_BYTES);
        byte[] summary = region.summary().encode();
        try (DataOutputStream output = new DataOutputStream(bodyBytes)) {
            output.writeInt(MAGIC);
            output.writeShort(FORMAT_VERSION);
            output.writeShort(0);
            output.writeInt(region.regionX());
            output.writeInt(region.regionZ());
            output.writeInt(region.recordCount());
            output.writeInt(palette.size());
            output.writeInt(summary.length);
            output.write(summary);
            for (String key : palette) {
                byte[] keyBytes = key.getBytes(StandardCharsets.UTF_8);
                output.writeShort(keyBytes.length);
                output.write(keyBytes);
                requireWithinSizeLimit(bodyBytes);
            }
            SemanticRecordWriter records = new SemanticRecordWriter(output, palette);
            for (int index = 0; index < RegionChunkGrid.CHUNK_COUNT; index++) {
                ChunkGenerationSemantics semantics = region.recordAt(index);
                if (semantics == null) {
                    continue;
                }
                records.write(index, semantics);
                requireWithinSizeLimit(bodyBytes);
            }
        }
        return ChecksummedFiles.withChecksum(bodyBytes.toByteArray());
    }

    /** Shards are immutable and named by their hash, so an existing file must already hold these exact bytes. */
    static void publish(Path directory, int regionX, int regionZ, byte[] encoded) throws IOException {
        String hash = sha256(encoded);
        Path target = directory.resolve(SemanticShardDirectory.shardFileName(regionX, regionZ, hash));
        if (!Files.exists(target, LinkOption.NOFOLLOW_LINKS)) {
            AtomicFilePublisher.SEMANTICS.publish(target, encoded, "shard");
            return;
        }
        if (!Files.isRegularFile(target, LinkOption.NOFOLLOW_LINKS)) {
            throw new IOException("Generation semantic shard is not a regular file: " + target);
        }
        byte[] existing = readEncoded(target);
        if (!MessageDigest.isEqual(existing, encoded)) {
            throw new IOException("Generation semantic shard content conflicts with its hash: " + target);
        }
    }

    static String sha256(byte[] encoded) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(encoded));
        } catch (NoSuchAlgorithmException error) {
            throw new IllegalStateException("SHA-256 is unavailable", error);
        }
    }

    static HydrologyFeatureType riverFeatureType(Path file, int code) throws IOException {
        try {
            return HydrologyFeatureType.fromCode(code);
        } catch (IllegalStateException unknown) {
            throw invalid(file, unknown.getMessage(), unknown);
        }
    }

    static void requireRegionCoordinate(Path file, int regionCoordinate) throws IOException {
        if (!RegionChunkGrid.isRegionCoordinate(regionCoordinate)) {
            throw invalid(file, "region coordinate is outside the chunk coordinate range");
        }
    }

    static IOException invalid(Path file, String reason) {
        return new IOException("Invalid generation semantic shard " + file + ": " + reason);
    }

    static IOException invalid(Path file, String reason, Throwable cause) {
        return new IOException("Invalid generation semantic shard " + file + ": " + reason, cause);
    }

    private static byte[] readHashed(Path file, String expectedHash) throws IOException {
        byte[] encoded = readEncoded(file);
        if (!sha256(encoded).equals(expectedHash)) {
            throw invalid(file, "content hash mismatch");
        }
        return encoded;
    }

    private static byte[] readEncoded(Path file) throws IOException {
        return ChecksummedFiles.readBounded(file, FIXED_BODY_BYTES + ChecksummedFiles.CHECKSUM_BYTES, MAX_FILE_BYTES,
                SemanticShardCodec::invalid);
    }

    private static DataInputStream body(byte[] encoded) {
        return new DataInputStream(new ByteArrayInputStream(encoded, 0, ChecksummedFiles.bodyLength(encoded)));
    }

    private static Header readHeader(Path file, DataInputStream input) throws IOException {
        int magic = input.readInt();
        if (magic != MAGIC) {
            throw invalid(file, "invalid magic");
        }
        boolean legacyHydrology = legacyHydrology(file, input.readUnsignedShort());
        int flags = input.readUnsignedShort();
        if (flags != 0) {
            throw invalid(file, "unsupported format flags " + flags);
        }
        int regionX = input.readInt();
        int regionZ = input.readInt();
        requireRegionCoordinate(file, regionX);
        requireRegionCoordinate(file, regionZ);
        int recordCount = input.readInt();
        if (recordCount < 0 || recordCount > RegionChunkGrid.CHUNK_COUNT) {
            throw invalid(file, "invalid record count " + recordCount);
        }
        int paletteSize = input.readInt();
        if (paletteSize < 0 || paletteSize > MAX_PALETTE_KEYS) {
            throw invalid(file, "invalid key palette size " + paletteSize);
        }
        int summaryLength = input.readInt();
        if (summaryLength <= 0 || summaryLength > input.available()) {
            throw invalid(file, "invalid summary length " + summaryLength);
        }
        return new Header(regionX, regionZ, recordCount, paletteSize, summaryLength, legacyHydrology);
    }

    private static boolean legacyHydrology(Path file, int version) throws IOException {
        if (version == FORMAT_VERSION) {
            return false;
        }
        if (version == LEGACY_HYDROLOGY_FORMAT_VERSION) {
            return true;
        }
        throw invalid(file, "unsupported format version " + version);
    }

    private static SemanticRegionSummary readStoredSummary(Path file, DataInputStream input, Header header) throws IOException {
        byte[] summaryBytes = new byte[header.summaryLength()];
        input.readFully(summaryBytes);
        return SemanticRegionSummary.decode(file, summaryBytes, header.legacyHydrology());
    }

    private static SemanticRegionShard readRecords(Path source, DataInputStream input, Header header) throws IOException {
        String[] palette = readPalette(source, input, header.paletteSize());
        SemanticRecordReader reader = new SemanticRecordReader(source, input, palette, header.legacyHydrology());
        SemanticRegionShard region = new SemanticRegionShard(header.regionX(), header.regionZ());
        for (int index = 0; index < header.recordCount(); index++) {
            reader.readInto(region);
        }
        reader.requireEveryPaletteKeyUsed();
        return region;
    }

    private static String[] readPalette(Path file, DataInputStream input, int paletteSize) throws IOException {
        String[] palette = new String[paletteSize];
        String previous = null;
        for (int index = 0; index < paletteSize; index++) {
            int byteLength = input.readUnsignedShort();
            if (byteLength <= 0 || byteLength > ChunkGenerationSemantics.MAX_KEY_BYTES) {
                throw invalid(file, "invalid resource key length " + byteLength);
            }
            byte[] keyBytes = new byte[byteLength];
            input.readFully(keyBytes);
            String key = ChunkGenerationSemantics.requireResourceKey(new String(keyBytes, StandardCharsets.UTF_8));
            if (previous != null && previous.compareTo(key) >= 0) {
                throw invalid(file, "resource key palette is not in canonical order");
            }
            palette[index] = key;
            previous = key;
        }
        return palette;
    }

    private static void requireWithinSizeLimit(ByteArrayOutputStream bodyBytes) throws IOException {
        if (bodyBytes.size() > MAX_FILE_BYTES - ChecksummedFiles.CHECKSUM_BYTES) {
            throw new IOException("Generation semantic shard exceeds its size limit");
        }
    }
}
