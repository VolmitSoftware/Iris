package art.arcane.iris.world.history;

import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;

import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.DigestOutputStream;
import java.security.MessageDigest;
import java.util.HexFormat;

/**
 * A terrain boundary's catalog file: one entry per cell with signatures, giving the cell's signature count and the
 * shard that holds them, in canonical cell order. Its identity hashes the activation, the signature count and
 * every entry.
 */
final class TerrainSignatureCatalog {
    static final int MAX_CELL_COUNT = 8_388_608;
    private static final int ENTRY_BYTES = 44;
    private static final BoundaryCatalogFormat FORMAT = new BoundaryCatalogFormat(
            0x49525453, 4, ENTRY_BYTES, MAX_CELL_COUNT, "terrain boundary", "signature", "cell");
    private static final byte[] IDENTITY_DOMAIN = {
            0x49, 0x72, 0x69, 0x73, 0x54, 0x65, 0x72, 0x72,
            0x61, 0x69, 0x6E, 0x53, 0x69, 0x67, 0x04
    };

    private TerrainSignatureCatalog() {
    }

    static Loaded read(BoundaryStorage storage, Path snapshot, long activationId) throws IOException {
        long fileSize = Files.size(snapshot);
        FORMAT.requirePlausibleSize(snapshot, fileSize);
        storage.verifyChecksum(snapshot, fileSize, "terrain boundary catalog");
        try (InputStream fileInput = Files.newInputStream(snapshot);
             BoundedCatalogInput boundedInput = new BoundedCatalogInput(
                     fileInput, fileSize - BoundaryStorage.CHECKSUM_BYTES, "terrain boundary");
             DataInputStream input = new DataInputStream(boundedInput)) {
            BoundaryCatalogFormat.Header header = FORMAT.readHeader(input, snapshot, activationId, fileSize);
            Contents contents = new Contents(activationId, header.count(), new long[header.entryCount()],
                    new Long2ObjectOpenHashMap<>(header.entryCount()));
            int countedSignatures = readCells(input, snapshot, contents);
            FORMAT.requireFullyRead(boundedInput, snapshot);
            if (countedSignatures != header.count()) {
                throw FORMAT.invalid(snapshot, "signature count does not match the referenced shards");
            }
            byte[] computedIdentity = contents.identity();
            if (!MessageDigest.isEqual(header.identity(), computedIdentity)) {
                throw FORMAT.invalid(snapshot, "terrain signature identity mismatch");
            }
            return new Loaded(ContentHash.toHex(computedIdentity), contents);
        } catch (ArithmeticException error) {
            throw FORMAT.invalid(snapshot, "signature count overflows the supported range", error);
        } catch (EOFException error) {
            throw FORMAT.invalid(snapshot, "truncated data", error);
        }
    }

    /** Reads every cell entry into the contents and returns the signature total the entries declare. */
    private static int readCells(DataInputStream input, Path snapshot, Contents contents) throws IOException {
        long[] cellKeys = contents.cellKeys();
        int countedSignatures = 0;
        for (int index = 0; index < cellKeys.length; index++) {
            int cellX = input.readInt();
            int cellZ = input.readInt();
            int count = input.readInt();
            if (count <= 0 || count > TerrainCellGrid.MAX_CELL_ENTRIES) {
                throw FORMAT.invalid(snapshot, "invalid terrain signature cell count " + count);
            }
            long cellKey = TerrainCellGrid.pack(cellX, cellZ);
            if (index > 0 && TerrainCellGrid.compareCoordinates(cellKeys[index - 1], cellKey) >= 0) {
                throw FORMAT.invalid(snapshot, "cell entries are not in canonical order");
            }
            String hash = ContentHash.toHex(FORMAT.readHash(input, snapshot, "truncated shard hash"));
            countedSignatures = Math.addExact(countedSignatures, count);
            cellKeys[index] = cellKey;
            contents.cells().put(cellKey, new CellReference(hash, count));
        }
        return countedSignatures;
    }

    /** A cell's shard and how many signatures it holds. */
    record CellReference(String hash, int count) {
    }

    /** What a catalog lists: per cell, in canonical order, its shard reference. */
    record Contents(long activationId, int signatureCount, long[] cellKeys, Long2ObjectOpenHashMap<CellReference> cells) {
        PublishedBoundaryCatalog publication() throws IOException {
            byte[] identity = identity();
            return new PublishedBoundaryCatalog(ContentHash.toHex(identity), encode(identity));
        }

        byte[] identity() throws IOException {
            MessageDigest digest = ContentHash.sha256();
            digest.update(IDENTITY_DOMAIN);
            try (DigestOutputStream digestOutput = new DigestOutputStream(OutputStream.nullOutputStream(), digest);
                 DataOutputStream output = new DataOutputStream(digestOutput)) {
                output.writeLong(activationId);
                output.writeInt(signatureCount);
                output.writeInt(cellKeys.length);
                writeEntries(output);
            }
            return digest.digest();
        }

        private byte[] encode(byte[] identity) throws IOException {
            ByteArrayOutputStream bodyBytes = new ByteArrayOutputStream(FORMAT.bodyBytes(cellKeys.length));
            try (DataOutputStream output = new DataOutputStream(bodyBytes)) {
                FORMAT.writeHeader(output, activationId, signatureCount, identity, cellKeys.length);
                writeEntries(output);
            }
            return BoundaryStorage.withChecksum(bodyBytes.toByteArray());
        }

        private void writeEntries(DataOutputStream output) throws IOException {
            for (long cellKey : cellKeys) {
                CellReference cell = cells.get(cellKey);
                output.writeInt(TerrainCellGrid.cellX(cellKey));
                output.writeInt(TerrainCellGrid.cellZ(cellKey));
                output.writeInt(cell.count());
                output.write(HexFormat.of().parseHex(cell.hash()));
            }
        }
    }

    record Loaded(String identity, Contents contents) {
    }
}
