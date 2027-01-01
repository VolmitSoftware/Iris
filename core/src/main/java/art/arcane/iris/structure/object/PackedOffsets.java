package art.arcane.iris.structure.object;

/** Offsets of many cells, each axis counted from its lowest value and kept in the narrowest type that fits all three. */
final class PackedOffsets {
    static final PackedOffsets NONE = new PackedOffsets(0, 0, 0, 0, new byte[0], null, null);
    private static final int BYTE_SPAN = 0xFF;

    private final int count;
    private final int lowestX;
    private final int lowestY;
    private final int lowestZ;
    // Exactly one of these is set. It holds x, y and z of one cell after another.
    private final byte[] bytes;
    private final char[] chars;
    private final int[] ints;

    private PackedOffsets(int count, int lowestX, int lowestY, int lowestZ, byte[] bytes, char[] chars, int[] ints) {
        this.count = count;
        this.lowestX = lowestX;
        this.lowestY = lowestY;
        this.lowestZ = lowestZ;
        this.bytes = bytes;
        this.chars = chars;
        this.ints = ints;
    }

    static PackedOffsets of(int[] x, int[] y, int[] z) {
        return x.length == 0 ? NONE : pack(x.length, Axis.of(x, 0, 1), Axis.of(y, 0, 1), Axis.of(z, 0, 1));
    }

    /** @param xyz x, y and z of every cell, one after another */
    static PackedOffsets ofTriples(int[] xyz) {
        return xyz.length == 0 ? NONE : pack(xyz.length / 3, Axis.of(xyz, 0, 3), Axis.of(xyz, 1, 3), Axis.of(xyz, 2, 3));
    }

    private static PackedOffsets pack(int count, Axis x, Axis y, Axis z) {
        long span = Math.max(x.span(), Math.max(y.span(), z.span()));
        byte[] bytes = span <= BYTE_SPAN ? new byte[count * 3] : null;
        char[] chars = bytes == null && span <= Character.MAX_VALUE ? new char[count * 3] : null;
        int[] ints = bytes == null && chars == null ? new int[count * 3] : null;
        for (int cell = 0, at = 0; cell < count; cell++, at += 3) {
            if (bytes != null) {
                bytes[at] = (byte) x.aboveLowest(cell);
                bytes[at + 1] = (byte) y.aboveLowest(cell);
                bytes[at + 2] = (byte) z.aboveLowest(cell);
            } else if (chars != null) {
                chars[at] = (char) x.aboveLowest(cell);
                chars[at + 1] = (char) y.aboveLowest(cell);
                chars[at + 2] = (char) z.aboveLowest(cell);
            } else {
                ints[at] = x.aboveLowest(cell);
                ints[at + 1] = y.aboveLowest(cell);
                ints[at + 2] = z.aboveLowest(cell);
            }
        }
        return new PackedOffsets(count, x.lowest(), y.lowest(), z.lowest(), bytes, chars, ints);
    }

    int count() {
        return count;
    }

    int x(int cell) {
        return lowestX + stored(cell * 3);
    }

    int y(int cell) {
        return lowestY + stored(cell * 3 + 1);
    }

    int z(int cell) {
        return lowestZ + stored(cell * 3 + 2);
    }

    private int stored(int at) {
        if (bytes != null) {
            return bytes[at] & BYTE_SPAN;
        }
        return chars != null ? chars[at] : ints[at];
    }

    private record Axis(int[] values, int first, int step, int lowest, long span) {
        private static Axis of(int[] values, int first, int step) {
            int lowest = Integer.MAX_VALUE;
            int highest = Integer.MIN_VALUE;
            for (int at = first; at < values.length; at += step) {
                lowest = Math.min(lowest, values[at]);
                highest = Math.max(highest, values[at]);
            }
            return new Axis(values, first, step, lowest, (long) highest - lowest);
        }

        /** Overflows when the span does, and adding the lowest value back undoes that. */
        private int aboveLowest(int cell) {
            return values[first + cell * step] - lowest;
        }
    }
}
