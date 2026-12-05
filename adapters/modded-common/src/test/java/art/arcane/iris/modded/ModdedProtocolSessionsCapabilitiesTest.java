package art.arcane.iris.modded;

import art.arcane.iris.spi.protocol.IrisProtocol;
import org.junit.Test;


import static org.junit.Assert.assertEquals;

public class ModdedProtocolSessionsCapabilitiesTest {
    @Test
    public void advertisesEveryServerFeatureThatSendsProtocolFrames() {
        assertEquals(IrisProtocol.CAPABILITY_PREGEN
                | IrisProtocol.CAPABILITY_VISION
                | IrisProtocol.CAPABILITY_CURSOR
                | IrisProtocol.CAPABILITY_STUDIO, ModdedProtocolSessions.SERVER_CAPABILITIES);
    }
}
