package art.arcane.iris.modded;

import art.arcane.volmlib.nativelib.minecraft26_2.modded.NativePayloadProtocol;
import io.netty.buffer.Unpooled;
import io.netty.handler.codec.DecoderException;
import net.minecraft.network.FriendlyByteBuf;
import org.junit.Test;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;

public class NativePayloadProtocolTest {
    @Test
    public void frameRoundTripKeepsItsChannelAndBytes() {
        NativePayloadProtocol protocol = new NativePayloadProtocol("terrain:frame", 32);
        byte[] frame = new byte[]{1, 4, 9, 16};
        FriendlyByteBuf buffer = new FriendlyByteBuf(Unpooled.buffer());
        try {
            protocol.write(frame, buffer);
            assertArrayEquals(frame, protocol.read(buffer));
            assertEquals("terrain:frame", protocol.type().toString());
        } finally {
            buffer.release();
        }
    }

    @Test
    public void decoderEnforcesTheConfiguredFrameLimit() {
        NativePayloadProtocol protocol = new NativePayloadProtocol("terrain:frame", 3);
        FriendlyByteBuf buffer = new FriendlyByteBuf(Unpooled.buffer());
        try {
            buffer.writeByteArray(new byte[]{1, 2, 3, 4});
            assertThrows(DecoderException.class, () -> protocol.read(buffer));
        } finally {
            buffer.release();
        }
    }
}
