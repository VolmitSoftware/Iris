package art.arcane.iris.probe;


import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

/** The probe's generation signature: every block state and biome key of every generated chunk, in order. */
final class ChunkSignature {
    private ChunkSignature() {
    }

    static void updateSignature(MessageDigest digest, ChunkDump.ChunkSnapshot snapshot, int height) {
        MessageDigest blockDigest = sha256();
        MessageDigest biomeDigest = sha256();
        String coordinateLabel = snapshot.chunkX() + "," + snapshot.chunkZ();
        updateDigest(digest, coordinateLabel);
        updateDigest(blockDigest, coordinateLabel);
        updateDigest(biomeDigest, coordinateLabel);
        byte[][] blockKeys = terminatedKeys(snapshot.blockPalette());
        byte[][] biomeKeys = terminatedKeys(snapshot.biomePalette());
        char[] blocks = snapshot.blocks();
        char[] biomes = snapshot.biomes();
        int size = 256 * height;
        for (int index = 0; index < size; index++) {
            byte[] stateKey = blockKeys[blocks[index]];
            byte[] biomeKey = biomeKeys[biomes[index]];
            digest.update(stateKey);
            digest.update(biomeKey);
            blockDigest.update(stateKey);
            biomeDigest.update(biomeKey);
        }
        System.out.println("GENPROBE_CHUNK_HASH chunk=" + coordinateLabel
                + " blocks=" + HexFormat.of().formatHex(blockDigest.digest()).substring(0, 16)
                + " biomes=" + HexFormat.of().formatHex(biomeDigest.digest()).substring(0, 16));
    }

    private static byte[][] terminatedKeys(String[] palette) {
        byte[][] encoded = new byte[palette.length][];
        for (int index = 0; index < palette.length; index++) {
            byte[] key = palette[index].getBytes(StandardCharsets.UTF_8);
            byte[] terminated = new byte[key.length + 1];
            System.arraycopy(key, 0, terminated, 0, key.length);
            encoded[index] = terminated;
        }
        return encoded;
    }

    private static void updateDigest(MessageDigest digest, String value) {
        digest.update(value.getBytes(StandardCharsets.UTF_8));
        digest.update((byte) 0);
    }

    static MessageDigest sha256() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
