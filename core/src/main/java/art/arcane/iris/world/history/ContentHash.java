package art.arcane.iris.world.history;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

/** The SHA-256 content hashes boundary files are named and identified by. */
final class ContentHash {
    static final int BYTES = 32;

    private ContentHash() {
    }

    static MessageDigest sha256() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException error) {
            throw new IllegalStateException("SHA-256 is unavailable", error);
        }
    }

    static String sha256(byte[] encoded) {
        return toHex(sha256().digest(encoded));
    }

    static String toHex(byte[] encoded) {
        return HexFormat.of().formatHex(encoded);
    }
}
