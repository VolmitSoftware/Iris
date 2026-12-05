package art.arcane.iris.world.history;

import art.arcane.volmlib.util.nbt.tag.Tag;

import java.io.ByteArrayInputStream;
import java.io.DataInputStream;
import java.io.EOFException;
import java.io.IOException;

final class SavedTerrainStatusNbt {
    private static final int TAG_END = 0;
    private static final int TAG_BYTE = 1;
    private static final int TAG_SHORT = 2;
    private static final int TAG_INT = 3;
    private static final int TAG_LONG = 4;
    private static final int TAG_FLOAT = 5;
    private static final int TAG_DOUBLE = 6;
    private static final int TAG_BYTE_ARRAY = 7;
    private static final int TAG_STRING = 8;
    private static final int TAG_LIST = 9;
    private static final int TAG_COMPOUND = 10;
    private static final int TAG_INT_ARRAY = 11;
    private static final int TAG_LONG_ARRAY = 12;
    private static final int FIELD_DEPTH = Tag.DEFAULT_MAX_DEPTH - 1;

    private final byte[] bytes;
    private final int limit;
    private int position;

    private SavedTerrainStatusNbt(byte[] bytes, int length) {
        this.bytes = bytes;
        this.limit = length;
    }

    static String read(byte[] bytes, int offset, int length, int chunkX, int chunkZ) throws IOException {
        if (offset < 0 || length < 0 || offset > bytes.length - length) {
            throw new IOException("Invalid saved chunk NBT payload bounds");
        }
        SavedTerrainStatusNbt input = new SavedTerrainStatusNbt(bytes, offset + length);
        input.position = offset;
        if (input.readUnsignedByte() != TAG_COMPOUND) {
            throw new IOException("Saved chunk root is not a compound");
        }
        input.readUtf();
        Integer savedX = null;
        Integer savedZ = null;
        String status = null;
        for (int type = input.readUnsignedByte(); type != TAG_END; type = input.readUnsignedByte()) {
            int start = input.position + 2;
            int size = input.readUtf();
            if (input.matches(start, size, "xPos")) {
                savedX = input.coordinate(type);
            } else if (input.matches(start, size, "zPos")) {
                savedZ = input.coordinate(type);
            } else if (input.matches(start, size, "Status")) {
                status = input.status(type);
            } else {
                input.skip(type, FIELD_DEPTH);
            }
        }
        requireCoordinates(savedX, savedZ, chunkX, chunkZ);
        if (status == null || status.isBlank()) {
            throw new IOException("Saved chunk field Status is not a nonempty string");
        }
        return status;
    }

    private static void requireCoordinates(Integer savedX, Integer savedZ, int chunkX, int chunkZ) throws IOException {
        if (savedX == null || savedZ == null || savedX != chunkX || savedZ != chunkZ) {
            throw new IOException("Saved chunk coordinates do not match its region allocation");
        }
    }

    private boolean matches(int start, int size, String name) {
        if (size < name.length() || size > name.length() * 3) {
            return false;
        }
        if (size == name.length()) {
            for (int index = 0; index < name.length(); index++) {
                if (bytes[start + index] != name.charAt(index)) {
                    return false;
                }
            }
            return true;
        }
        int end = start + size;
        for (int index = 0; index < name.length(); index++) {
            if (start == end) {
                return false;
            }
            int value = bytes[start++] & 255;
            if ((value & 224) == 192) {
                value = (value & 31) << 6 | bytes[start++] & 63;
            } else if ((value & 240) == 224) {
                value = (value & 15) << 12 | (bytes[start++] & 63) << 6 | bytes[start++] & 63;
            }
            if (value != name.charAt(index)) {
                return false;
            }
        }
        return start == end;
    }

    /** A numeric field's value as an int, or null after skipping a field of any other type. */
    private Integer coordinate(int type) throws IOException {
        if (isNumeric(type)) {
            return number(type);
        }
        skip(type, FIELD_DEPTH);
        return null;
    }

    /** A string field's value, or null after skipping a field of any other type. */
    private String status(int type) throws IOException {
        if (type != TAG_STRING) {
            skip(type, FIELD_DEPTH);
            return null;
        }
        int valueStart = position;
        int valueLength = readUtf();
        return new DataInputStream(new ByteArrayInputStream(bytes, valueStart, valueLength + 2)).readUTF();
    }

    private int number(int type) throws IOException {
        return switch (type) {
            case TAG_BYTE -> (byte) readUnsignedByte();
            case TAG_SHORT -> (short) readUnsignedShort();
            case TAG_INT -> readInt();
            case TAG_LONG -> (int) readLong();
            case TAG_FLOAT -> (int) Float.intBitsToFloat(readInt());
            case TAG_DOUBLE -> (int) Double.longBitsToDouble(readLong());
            default -> throw new IOException("Not numeric");
        };
    }

    private static boolean isNumeric(int type) {
        return type >= TAG_BYTE && type <= TAG_DOUBLE;
    }

    private static int numericWidth(int type) {
        return switch (type) {
            case TAG_BYTE -> Byte.BYTES;
            case TAG_SHORT -> Short.BYTES;
            case TAG_INT, TAG_FLOAT -> Integer.BYTES;
            case TAG_LONG, TAG_DOUBLE -> Long.BYTES;
            default -> throw new IllegalArgumentException("Not numeric: " + type);
        };
    }

    private void require(long count) throws EOFException {
        if (count < 0 || count > limit - position) {
            throw new EOFException("Truncated saved chunk NBT payload");
        }
    }

    private void advance(long count) throws IOException {
        require(count);
        position += (int) count;
    }

    private int readUnsignedByte() throws IOException {
        require(1);
        return bytes[position++] & 255;
    }

    private int readUnsignedShort() throws IOException {
        require(2);
        int result = (bytes[position] & 255) << 8 | bytes[position + 1] & 255;
        position += 2;
        return result;
    }

    private int readInt() throws IOException {
        require(4);
        int result = (bytes[position] & 255) << 24 | (bytes[position + 1] & 255) << 16
                | (bytes[position + 2] & 255) << 8 | bytes[position + 3] & 255;
        position += 4;
        return result;
    }

    private long readLong() throws IOException {
        return (long) readInt() << 32 | Integer.toUnsignedLong(readInt());
    }

    private int readUtf() throws IOException {
        int length = readUnsignedShort();
        require(length);
        int end = position + length;
        while (position < end) {
            int first = bytes[position++] & 255;
            if (first < 128) {
                continue;
            }
            if ((first & 224) == 192) {
                if (position >= end || (bytes[position++] & 192) != 128) {
                    throw new IOException("Invalid saved chunk modified UTF-8");
                }
            } else if ((first & 240) == 224) {
                if (end - position < 2 || (bytes[position++] & 192) != 128 || (bytes[position++] & 192) != 128) {
                    throw new IOException("Invalid saved chunk modified UTF-8");
                }
            } else {
                throw new IOException("Invalid modified UTF-8");
            }
        }
        return length;
    }

    private void skip(int type, int depth) throws IOException {
        if (depth < 0) {
            throw new IOException("Saved chunk NBT nesting limit exceeded");
        }
        if (isNumeric(type)) {
            advance(numericWidth(type));
            return;
        }
        switch (type) {
            case TAG_END -> {
            }
            case TAG_BYTE_ARRAY -> skipArray(Byte.BYTES);
            case TAG_INT_ARRAY -> skipArray(Integer.BYTES);
            case TAG_LONG_ARRAY -> skipArray(Long.BYTES);
            case TAG_STRING -> readUtf();
            case TAG_LIST -> skipList(depth);
            case TAG_COMPOUND -> skipCompound(depth);
            default -> throw new IOException("Invalid NBT tag type");
        }
    }

    private void skipArray(int elementBytes) throws IOException {
        int length = readInt();
        if (length < 0) {
            throw new IOException("Negative saved chunk NBT array length");
        }
        advance((long) length * elementBytes);
    }

    private void skipList(int depth) throws IOException {
        int child = readUnsignedByte();
        int length = readInt();
        if (length > 0 && child > TAG_LONG_ARRAY) {
            throw new IOException("Invalid saved chunk NBT list type");
        }
        if (length > 0 && depth == 0) {
            throw new IOException("Saved chunk NBT nesting limit exceeded");
        }
        if (isNumeric(child)) {
            advance((long) Math.max(0, length) * numericWidth(child));
            return;
        }
        if (child == TAG_END) {
            return;
        }
        for (int index = 0; index < length; index++) {
            skip(child, depth - 1);
        }
    }

    private void skipCompound(int depth) throws IOException {
        for (int child = readUnsignedByte(); child != TAG_END; child = readUnsignedByte()) {
            readUtf();
            skip(child, depth - 1);
        }
    }
}
