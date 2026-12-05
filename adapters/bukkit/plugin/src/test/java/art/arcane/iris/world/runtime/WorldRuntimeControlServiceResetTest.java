package art.arcane.iris.world.runtime;

import art.arcane.iris.testsupport.BukkitTestServer;
import art.arcane.iris.world.lifecycle.IrisRuntimeStatics;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import static org.junit.Assert.assertNotSame;

/**
 * The runtime control holds a capability snapshot of reflective handles onto the live server, so a re-enable in the
 * same JVM must not keep answering from the previous boot's snapshot.
 */
public class WorldRuntimeControlServiceResetTest {
    @Before
    public void installServer() {
        BukkitTestServer.install();
    }

    @After
    public void clearStatics() {
        IrisRuntimeStatics.reset();
        WorldRuntimeControlService.reset();
    }

    @Test
    public void resetDropsTheCachedCapabilitySingleton() {
        WorldRuntimeControlService control = WorldRuntimeControlService.get();

        WorldRuntimeControlService.reset();

        assertNotSame(control, WorldRuntimeControlService.get());
    }
}
