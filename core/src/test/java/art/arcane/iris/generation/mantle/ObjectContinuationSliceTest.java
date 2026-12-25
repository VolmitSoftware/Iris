package art.arcane.iris.generation.mantle;

import art.arcane.iris.world.storage.matter.IrisMatterSupport;
import art.arcane.volmlib.util.matter.IrisMatter;
import art.arcane.volmlib.util.matter.Matter;
import art.arcane.volmlib.util.matter.MatterHeader;
import art.arcane.volmlib.util.matter.MatterSlice;
import org.junit.Test;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;

public class ObjectContinuationSliceTest {
    @Test
    public void unknownSliceFails() throws Exception {
        IrisMatterSupport.ensureRegistered();
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        DataOutputStream output = new DataOutputStream(bytes);
        output.writeUTF("art.arcane.iris.test.NeverRegistered");
        output.writeInt(7);
        byte[] payload = payload(List.of(bytes.toByteArray(), sliceBytes(Integer.class, 42)));

        IOException failure = assertThrows(IOException.class, () -> fragment(payload).decode());
        assertEquals("Unknown object continuation slice type: art.arcane.iris.test.NeverRegistered", failure.getMessage());
    }

    @Test
    public void duplicateSliceFails() throws Exception {
        IrisMatterSupport.ensureRegistered();
        byte[] number = sliceBytes(Integer.class, 42);
        byte[] payload = payload(List.of(number, number));

        IOException failure = assertThrows(IOException.class, () -> fragment(payload).decode());
        assertEquals("Duplicate object continuation slice type: " + IrisMatter.getSliceId(Integer.class), failure.getMessage());
    }

    private static <T> byte[] sliceBytes(Class<T> type, T value) throws IOException {
        Matter matter = new IrisMatter(16, 16, 16);
        MatterSlice<T> slice = matter.slice(type);
        slice.set(1, 2, 3, value);
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        slice.write(new DataOutputStream(bytes));
        return bytes.toByteArray();
    }

    private static byte[] payload(List<byte[]> slices) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        DataOutputStream output = new DataOutputStream(bytes);
        output.writeInt(16);
        output.writeInt(16);
        output.writeInt(16);
        output.writeByte(slices.size());
        new MatterHeader().write(output);
        for (byte[] slice : slices) {
            output.writeInt(slice.length);
            output.write(slice);
        }
        return bytes.toByteArray();
    }

    private static ObjectContinuationBundle.Fragment fragment(byte[] payload) {
        return new ObjectContinuationBundle.Fragment(
                new ObjectContinuationBundle.PlacementKey(ObjectContinuationBundle.Kind.STATIC, 0, 0, 0),
                new ObjectContinuationBundle.Bounds(0, 0, 16, 0),
                List.of(new ObjectContinuationBundle.ChunkPosition(0, 0), new ObjectContinuationBundle.ChunkPosition(1, 0)),
                payload);
    }
}
