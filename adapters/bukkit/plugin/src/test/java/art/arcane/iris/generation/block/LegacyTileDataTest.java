package art.arcane.iris.generation.block;

import org.junit.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertThrows;

public class LegacyTileDataTest {
    private static final short SIGN_RECORD_ID = 0;
    private static final short UNKNOWN_RECORD_ID = 99;
    private static final int RED_DYE_ORDINAL = 14;

    @Test
    public void legacySignRecordWritesBackTheBytesItWasReadFrom() throws IOException {
        byte[] stored = signRecord();

        LegacyTileData tile = new LegacyTileData(new DataInputStream(new ByteArrayInputStream(stored)));

        assertArrayEquals(stored, binaryOf(tile));
    }

    @Test
    public void unknownLegacyRecordIdIsRejected() throws IOException {
        ByteArrayOutputStream encoded = new ByteArrayOutputStream();
        try (DataOutputStream output = new DataOutputStream(encoded)) {
            output.writeShort(UNKNOWN_RECORD_ID);
        }

        assertThrows(IOException.class,
                () -> new LegacyTileData(new DataInputStream(new ByteArrayInputStream(encoded.toByteArray()))));
    }

    private static byte[] signRecord() throws IOException {
        ByteArrayOutputStream encoded = new ByteArrayOutputStream();
        try (DataOutputStream output = new DataOutputStream(encoded)) {
            output.writeShort(SIGN_RECORD_ID);
            output.writeUTF("first");
            output.writeUTF("second");
            output.writeUTF("");
            output.writeUTF("fourth");
            output.writeByte(RED_DYE_ORDINAL);
        }
        return encoded.toByteArray();
    }

    private static byte[] binaryOf(TileData tile) throws IOException {
        ByteArrayOutputStream encoded = new ByteArrayOutputStream();
        try (DataOutputStream output = new DataOutputStream(encoded)) {
            tile.toBinary(output);
        }
        return encoded.toByteArray();
    }
}
