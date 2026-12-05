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
 * A generation boundary's catalog file: one entry per region with historical chunks, naming the mask shard that
 * holds them, in canonical region order. Its identity hashes the activation, the chunk count and every entry.
 */
final class BoundaryMaskCatalog {
    static final int MAX_REGION_COUNT = 8_388_608;
    private static final int ENTRY_BYTES = 40;
    private static final BoundaryCatalogFormat FORMAT = new BoundaryCatalogFormat(
            0x49524742, 2, ENTRY_BYTES, MAX_REGION_COUNT, "generation boundary", "chunk", "region");
    private static final byte[] IDENTITY_DOMAIN = {
            0x49, 0x72, 0x69, 0x73, 0x42, 0x6F, 0x75, 0x6E,
            0x64, 0x61, 0x72, 0x79, 0x02
    };

    private BoundaryMaskCatalog() {
    }

    static Loaded read(BoundaryStorage storage, Path snapshot, long activationId) throws IOException {
        long fileSize = Files.size(snapshot);
        FORMAT.requirePlausibleSize(snapshot, fileSize);
        storage.verifyChecksum(snapshot, fileSize, "generation boundary snapshot");
        try (InputStream fileInput = Files.newInputStream(snapshot);
             BoundedCatalogInput boundedInput = new BoundedCatalogInput(
                     fileInput, fileSize - BoundaryStorage.CHECKSUM_BYTES, "generation boundary");
             DataInputStream input = new DataInputStream(boundedInput)) {
            BoundaryCatalogFormat.Header header = FORMAT.readHeader(input, snapshot, activationId, fileSize);
            Contents contents = new Contents(activationId, header.count(), new long[header.entryCount()],
                    new Long2ObjectOpenHashMap<>(header.entryCount()));
            int countedChunks = readRegions(input, snapshot, storage.directory(), contents);
            FORMAT.requireFullyRead(boundedInput, snapshot);
            if (countedChunks != header.count()) {
                throw FORMAT.invalid(snapshot, "chunk count does not match the referenced masks");
            }
            byte[] computedIdentity = contents.identity();
            if (!MessageDigest.isEqual(header.identity(), computedIdentity)) {
                throw FORMAT.invalid(snapshot, "boundary identity mismatch");
            }
            return new Loaded(ContentHash.toHex(computedIdentity), contents);
        } catch (ArithmeticException error) {
            throw FORMAT.invalid(snapshot, "chunk count overflows the supported range", error);
        } catch (EOFException error) {
            throw FORMAT.invalid(snapshot, "truncated data", error);
        }
    }

    /** Reads every region entry into the contents, verifying each referenced mask, and returns their chunk total. */
    private static int readRegions(DataInputStream input, Path snapshot, Path directory, Contents contents)
            throws IOException {
        long[] regionKeys = contents.regionKeys();
        int countedChunks = 0;
        for (int index = 0; index < regionKeys.length; index++) {
            int regionX = input.readInt();
            int regionZ = input.readInt();
            long regionKey = RegionChunkGrid.packRegion(regionX, regionZ);
            if (index > 0 && RegionChunkGrid.compareRegionKeys(regionKeys[index - 1], regionKey) >= 0) {
                throw FORMAT.invalid(snapshot, "region entries are not in canonical order");
            }
            String hash = ContentHash.toHex(FORMAT.readHash(input, snapshot, "truncated mask hash"));
            byte[] mask = BoundaryMaskShard.load(directory, hash);
            countedChunks = Math.addExact(countedChunks, BoundaryMaskShard.countBits(mask));
            regionKeys[index] = regionKey;
            contents.shardHashes().put(regionKey, hash);
        }
        return countedChunks;
    }

    /** What a catalog lists: per region, in canonical order, the hash of its mask shard. */
    record Contents(long activationId, int chunkCount, long[] regionKeys, Long2ObjectOpenHashMap<String> shardHashes) {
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
                output.writeInt(chunkCount);
                output.writeInt(regionKeys.length);
                writeEntries(output);
            }
            return digest.digest();
        }

        private byte[] encode(byte[] identity) throws IOException {
            ByteArrayOutputStream bodyBytes = new ByteArrayOutputStream(FORMAT.bodyBytes(regionKeys.length));
            try (DataOutputStream output = new DataOutputStream(bodyBytes)) {
                FORMAT.writeHeader(output, activationId, chunkCount, identity, regionKeys.length);
                writeEntries(output);
            }
            return BoundaryStorage.withChecksum(bodyBytes.toByteArray());
        }

        private void writeEntries(DataOutputStream output) throws IOException {
            for (long regionKey : regionKeys) {
                output.writeInt(RegionChunkGrid.regionX(regionKey));
                output.writeInt(RegionChunkGrid.regionZ(regionKey));
                output.write(HexFormat.of().parseHex(shardHashes.get(regionKey)));
            }
        }
    }

    record Loaded(String identity, Contents contents) {
    }
}
