package art.arcane.iris.world.history;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.file.Path;

/**
 * The header both boundary catalogs share: magic, schema version, zero flags, activation ID, the total count of what
 * the catalog covers, its identity and the number of fixed-size entries that follow. A catalog's file length is
 * therefore fixed by its entry count, which is checked before any entry is read.
 *
 * @param subject   what the catalog is called in failures, such as "terrain boundary"
 * @param countNoun what the header's total counts, such as "signature"
 * @param entryNoun what one entry stands for, such as "cell"
 */
record BoundaryCatalogFormat(
        int magic,
        int schemaVersion,
        int entryBytes,
        int maximumEntries,
        String subject,
        String countNoun,
        String entryNoun
) {
    private static final int FIXED_BODY_BYTES = 56;

    void writeHeader(DataOutputStream output, long activationId, int count, byte[] identity, int entryCount)
            throws IOException {
        output.writeInt(magic);
        output.writeShort(schemaVersion);
        output.writeShort(0);
        output.writeLong(activationId);
        output.writeInt(count);
        output.write(identity);
        output.writeInt(entryCount);
    }

    int bodyBytes(int entryCount) {
        return FIXED_BODY_BYTES + entryCount * entryBytes;
    }

    void requirePlausibleSize(Path catalog, long fileSize) throws IOException {
        if (fileSize < FIXED_BODY_BYTES + BoundaryStorage.CHECKSUM_BYTES) {
            throw invalid(catalog, "truncated data");
        }
        if (fileSize > fileBytes(maximumEntries)) {
            throw invalid(catalog, "catalog exceeds the maximum size");
        }
    }

    Header readHeader(DataInputStream input, Path catalog, long activationId, long fileSize) throws IOException {
        requireFormat(input, catalog);
        if (input.readLong() != activationId) {
            throw invalid(catalog, "activation ID does not match the snapshot path");
        }
        int count = input.readInt();
        if (count < 0) {
            throw invalid(catalog, "invalid " + countNoun + " count " + count);
        }
        byte[] identity = readHash(input, catalog, "truncated snapshot identity");
        int entryCount = input.readInt();
        if (entryCount < 0 || entryCount > maximumEntries) {
            throw invalid(catalog, "invalid " + entryNoun + " count " + entryCount);
        }
        if (fileSize != fileBytes(entryCount)) {
            throw invalid(catalog, "catalog length does not match the " + entryNoun + " count");
        }
        return new Header(count, identity, entryCount);
    }

    byte[] readHash(DataInputStream input, Path catalog, String truncationReason) throws IOException {
        byte[] hash = input.readNBytes(ContentHash.BYTES);
        if (hash.length != ContentHash.BYTES) {
            throw invalid(catalog, truncationReason);
        }
        return hash;
    }

    void requireFullyRead(BoundedCatalogInput input, Path catalog) throws IOException {
        if (input.remaining() != 0L) {
            throw invalid(catalog, "unexpected trailing catalog data");
        }
    }

    IOException invalid(Path catalog, String reason) {
        return new IOException("Invalid " + subject + " snapshot " + catalog + ": " + reason);
    }

    IOException invalid(Path catalog, String reason, Throwable cause) {
        return new IOException("Invalid " + subject + " snapshot " + catalog + ": " + reason, cause);
    }

    private void requireFormat(DataInputStream input, Path catalog) throws IOException {
        if (input.readInt() != magic) {
            throw invalid(catalog, "invalid magic");
        }
        int version = input.readUnsignedShort();
        if (version != schemaVersion) {
            throw invalid(catalog, "unsupported schema version " + version);
        }
        int flags = input.readUnsignedShort();
        if (flags != 0) {
            throw invalid(catalog, "unsupported format flags " + flags);
        }
    }

    private long fileBytes(int entryCount) {
        return FIXED_BODY_BYTES + (long) entryCount * entryBytes + BoundaryStorage.CHECKSUM_BYTES;
    }

    record Header(int count, byte[] identity, int entryCount) {
    }
}
