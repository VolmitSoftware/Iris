package art.arcane.iris.generation.datapack.random;

/** The two digests that Minecraft seeds from. The browser build has no MessageDigest. */
public final class Digests {
    private static final int[] MD5_TABLE = new int[64];
    private static final int[] MD5_SHIFTS = {7, 12, 17, 22, 5, 9, 14, 20, 4, 11, 16, 23, 6, 10, 15, 21};
    private static final int[] SHA_TABLE = {
            0x428a2f98, 0x71374491, 0xb5c0fbcf, 0xe9b5dba5, 0x3956c25b, 0x59f111f1, 0x923f82a4, 0xab1c5ed5,
            0xd807aa98, 0x12835b01, 0x243185be, 0x550c7dc3, 0x72be5d74, 0x80deb1fe, 0x9bdc06a7, 0xc19bf174,
            0xe49b69c1, 0xefbe4786, 0x0fc19dc6, 0x240ca1cc, 0x2de92c6f, 0x4a7484aa, 0x5cb0a9dc, 0x76f988da,
            0x983e5152, 0xa831c66d, 0xb00327c8, 0xbf597fc7, 0xc6e00bf3, 0xd5a79147, 0x06ca6351, 0x14292967,
            0x27b70a85, 0x2e1b2138, 0x4d2c6dfc, 0x53380d13, 0x650a7354, 0x766a0abb, 0x81c2c92e, 0x92722c85,
            0xa2bfe8a1, 0xa81a664b, 0xc24b8b70, 0xc76c51a3, 0xd192e819, 0xd6990624, 0xf40e3585, 0x106aa070,
            0x19a4c116, 0x1e376c08, 0x2748774c, 0x34b0bcb5, 0x391c0cb3, 0x4ed8aa4a, 0x5b9cca4f, 0x682e6ff3,
            0x748f82ee, 0x78a5636f, 0x84c87814, 0x8cc70208, 0x90befffa, 0xa4506ceb, 0xbef9a3f7, 0xc67178f2};

    static {
        for (int i = 0; i < 64; i++) {
            MD5_TABLE[i] = (int) (long) (StrictMath.abs(StrictMath.sin(i + 1)) * 4294967296.0D);
        }
    }

    private Digests() {
    }

    public static byte[] md5(byte[] message) {
        byte[] padded = pad(message, true);
        int[] state = {0x67452301, 0xefcdab89, 0x98badcfe, 0x10325476};
        int[] words = new int[16];
        for (int block = 0; block < padded.length; block += 64) {
            for (int i = 0; i < 16; i++) {
                words[i] = Integer.reverseBytes(bigEndian(padded, block + i * 4));
            }
            int a = state[0];
            int b = state[1];
            int c = state[2];
            int d = state[3];
            for (int i = 0; i < 64; i++) {
                int round = i >>> 4;
                int mixed;
                int word;
                switch (round) {
                    case 0 -> {
                        mixed = b & c | ~b & d;
                        word = i;
                    }
                    case 1 -> {
                        mixed = d & b | ~d & c;
                        word = 5 * i + 1 & 15;
                    }
                    case 2 -> {
                        mixed = b ^ c ^ d;
                        word = 3 * i + 5 & 15;
                    }
                    default -> {
                        mixed = c ^ (b | ~d);
                        word = 7 * i & 15;
                    }
                }
                int sum = a + mixed + MD5_TABLE[i] + words[word];
                a = d;
                d = c;
                c = b;
                b += Integer.rotateLeft(sum, MD5_SHIFTS[round * 4 + (i & 3)]);
            }
            state[0] += a;
            state[1] += b;
            state[2] += c;
            state[3] += d;
        }
        byte[] digest = new byte[16];
        for (int i = 0; i < 16; i++) {
            digest[i] = (byte) (state[i >> 2] >>> (i & 3) * 8);
        }
        return digest;
    }

    public static byte[] sha256(byte[] message) {
        byte[] padded = pad(message, false);
        int[] state = {0x6a09e667, 0xbb67ae85, 0x3c6ef372, 0xa54ff53a, 0x510e527f, 0x9b05688c, 0x1f83d9ab, 0x5be0cd19};
        int[] words = new int[64];
        int[] s = new int[8];
        for (int block = 0; block < padded.length; block += 64) {
            for (int i = 0; i < 16; i++) {
                words[i] = bigEndian(padded, block + i * 4);
            }
            for (int i = 16; i < 64; i++) {
                int w15 = words[i - 15];
                int w2 = words[i - 2];
                int small0 = Integer.rotateRight(w15, 7) ^ Integer.rotateRight(w15, 18) ^ w15 >>> 3;
                int small1 = Integer.rotateRight(w2, 17) ^ Integer.rotateRight(w2, 19) ^ w2 >>> 10;
                words[i] = words[i - 16] + small0 + words[i - 7] + small1;
            }
            System.arraycopy(state, 0, s, 0, 8);
            for (int i = 0; i < 64; i++) {
                int big1 = Integer.rotateRight(s[4], 6) ^ Integer.rotateRight(s[4], 11) ^ Integer.rotateRight(s[4], 25);
                int first = s[7] + big1 + (s[4] & s[5] ^ ~s[4] & s[6]) + SHA_TABLE[i] + words[i];
                int big0 = Integer.rotateRight(s[0], 2) ^ Integer.rotateRight(s[0], 13) ^ Integer.rotateRight(s[0], 22);
                int second = big0 + (s[0] & s[1] ^ s[0] & s[2] ^ s[1] & s[2]);
                System.arraycopy(s, 0, s, 1, 7);
                s[4] += first;
                s[0] = first + second;
            }
            for (int i = 0; i < 8; i++) {
                state[i] += s[i];
            }
        }
        byte[] digest = new byte[32];
        for (int i = 0; i < 32; i++) {
            digest[i] = (byte) (state[i >> 2] >>> 24 - (i & 3) * 8);
        }
        return digest;
    }

    private static byte[] pad(byte[] message, boolean lowFirst) {
        byte[] padded = new byte[(message.length + 72) / 64 * 64];
        System.arraycopy(message, 0, padded, 0, message.length);
        padded[message.length] = (byte) 0x80;
        long bits = message.length * 8L;
        for (int i = 0; i < 8; i++) {
            padded[padded.length - 8 + i] = (byte) (bits >>> (lowFirst ? i : 7 - i) * 8);
        }
        return padded;
    }

    private static int bigEndian(byte[] bytes, int offset) {
        return bytes[offset] << 24 | (bytes[offset + 1] & 0xFF) << 16 | (bytes[offset + 2] & 0xFF) << 8 | bytes[offset + 3] & 0xFF;
    }
}
