package art.arcane.iris.platform.bukkit.nms;

import org.junit.After;
import org.junit.Test;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.mock;

public class INMSInstallationTest {
    @After
    public void forgetInstallation() {
        INMS.uninstall();
    }

    @Test
    public void askingBeforeInstallationFailsWithTheInstallationHint() {
        INMS.uninstall();

        IllegalStateException binding = assertThrows(IllegalStateException.class, INMS::get);
        IllegalStateException bound = assertThrows(IllegalStateException.class, INMS::isBound);
        IllegalStateException failure = assertThrows(IllegalStateException.class, INMS::bindFailure);

        for (IllegalStateException refusal : new IllegalStateException[]{binding, bound, failure}) {
            assertTrue(refusal.getMessage(), refusal.getMessage().contains("before the Bukkit plugin installed it"));
        }
    }

    @Test
    public void installedBindingIsHandedOut() {
        INMSBinding binding = mock(INMSBinding.class);

        INMS.install(() -> binding);

        assertTrue(INMS.isBound());
        assertNull(INMS.bindFailure());
        assertSame(binding, INMS.get());
    }

    @Test
    public void failedSelectionLeavesIrisUnboundWithTheCause() {
        UnsupportedOperationException cause = new UnsupportedOperationException("No native provider for Minecraft 1.0");

        INMS.install(() -> {
            throw cause;
        });

        assertFalse(INMS.isBound());
        assertSame(cause, INMS.bindFailure());
        IllegalStateException refusal = assertThrows(IllegalStateException.class, INMS::get);
        assertSame(cause, refusal.getCause());
        assertTrue(refusal.getMessage(), refusal.getMessage().contains("No native provider for Minecraft 1.0"));
    }
}
