/*
 * Iris is a World Generator for Minecraft Servers
 * Copyright (c) 2026 Arcane Arts (Volmit Software)
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */

package org.teavm.classlib.java.util;

import org.teavm.classlib.java.io.TSerializable;

/** The ids that named seeds are made of: MD5 sums, which TeaVM 0.17.1 has not. */
public final class TUUID implements TSerializable {
    private static final int[] TURNS = {7, 12, 17, 22, 5, 9, 14, 20, 4, 11, 16, 23, 6, 10, 15, 21};

    private final long most;
    private final long least;

    public TUUID(long most, long least) {
        this.most = most;
        this.least = least;
    }

    public static TUUID nameUUIDFromBytes(byte[] name) {
        int[] sum = md5(name);
        long most = (long) Integer.reverseBytes(sum[0]) << 32 | Integer.reverseBytes(sum[1]) & 0xFFFFFFFFL;
        long least = (long) Integer.reverseBytes(sum[2]) << 32 | Integer.reverseBytes(sum[3]) & 0xFFFFFFFFL;
        return new TUUID(most & 0xFFFFFFFFFFFF0FFFL | 0x3000L, least & 0x3FFFFFFFFFFFFFFFL | 0x8000000000000000L);
    }

    private static int[] md5(byte[] text) {
        int blocks = (text.length + 8 >>> 6) + 1;
        byte[] padded = new byte[blocks << 6];
        System.arraycopy(text, 0, padded, 0, text.length);
        padded[text.length] = (byte) 0x80;
        long bits = (long) text.length << 3;
        for (int index = 0; index < Long.BYTES; index++) {
            padded[padded.length - Long.BYTES + index] = (byte) (bits >>> 8 * index);
        }
        int[] sum = {0x67452301, 0xEFCDAB89, 0x98BADCFE, 0x10325476};
        for (int block = 0; block < blocks; block++) {
            int a = sum[0];
            int b = sum[1];
            int c = sum[2];
            int d = sum[3];
            for (int step = 0; step < 64; step++) {
                int round = step >>> 4;
                int mixed = switch (round) {
                    case 0 -> b & c | ~b & d;
                    case 1 -> d & b | ~d & c;
                    case 2 -> b ^ c ^ d;
                    default -> c ^ (b | ~d);
                };
                int word = switch (round) {
                    case 0 -> step;
                    case 1 -> 5 * step + 1 & 15;
                    case 2 -> 3 * step + 5 & 15;
                    default -> 7 * step & 15;
                };
                int turned = a + mixed + word(padded, block << 6 | word << 2) + (int) (long) (Math.abs(Math.sin(step + 1)) * 0x1.0p32);
                a = d;
                d = c;
                c = b;
                b += Integer.rotateLeft(turned, TURNS[round << 2 | step & 3]);
            }
            sum[0] += a;
            sum[1] += b;
            sum[2] += c;
            sum[3] += d;
        }
        return sum;
    }

    private static int word(byte[] text, int start) {
        return text[start] & 0xFF | (text[start + 1] & 0xFF) << 8 | (text[start + 2] & 0xFF) << 16 | text[start + 3] << 24;
    }

    public long getMostSignificantBits() {
        return most;
    }

    public long getLeastSignificantBits() {
        return least;
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof TUUID uuid && uuid.most == most && uuid.least == least;
    }

    @Override
    public int hashCode() {
        return Long.hashCode(most ^ least);
    }

    @Override
    public String toString() {
        return digits(most >>> 32, 8) + "-" + digits(most >>> 16, 4) + "-" + digits(most, 4) + "-" + digits(least >>> 48, 4) + "-" + digits(least, 12);
    }

    private static String digits(long number, int count) {
        char[] digits = new char[count];
        for (int index = count - 1; index >= 0; index--) {
            digits[index] = Character.forDigit((int) number & 15, 16);
            number >>>= 4;
        }
        return new String(digits);
    }
}
