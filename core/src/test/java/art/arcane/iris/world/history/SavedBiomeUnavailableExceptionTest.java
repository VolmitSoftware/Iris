package art.arcane.iris.world.history;

import org.junit.Test;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class SavedBiomeUnavailableExceptionTest {
    @Test
    public void pendingReadSkipsStackCaptureButKeepsSuppressedFailures() {
        SavedBiomeUnavailableException pending = SavedBiomeUnavailableException.pendingRead("loading");
        IllegalStateException cleanup = new IllegalStateException("cleanup");

        pending.addSuppressed(cleanup);

        assertTrue(pending.isLoading());
        assertEquals(0, pending.getStackTrace().length);
        assertArrayEquals(new Throwable[]{cleanup}, pending.getSuppressed());
    }

    @Test
    public void definiteFailureKeepsItsStack() {
        SavedBiomeUnavailableException missing = new SavedBiomeUnavailableException("missing", false);

        assertTrue(missing.getStackTrace().length > 0);
    }
}
