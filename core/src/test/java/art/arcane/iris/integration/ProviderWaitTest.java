package art.arcane.iris.integration;

import org.junit.Test;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.*;

public class ProviderWaitTest {
    @Test
    public void duplicateNotificationsAndCancelledCallersCannotResumeOtherPacks() {
        ProviderWait wait = new ProviderWait();
        AtomicInteger opens = new AtomicInteger();
        assertTrue(wait.defer("one", () -> fail()));
        wait.pending("one").cancel(false);
        wait.pending("one").thenRun(opens::incrementAndGet);
        wait.validated("other");
        assertEquals(0, opens.get());
        wait.validated("one");
        wait.validated("one");
        assertNull(wait.pending("one"));
        assertEquals(1, opens.get());
    }

    @Test
    public void timeoutRequestsFinalValidationWithoutExtendingTheDeadline() throws Exception {
        ProviderWait wait = new ProviderWait(50);
        CountDownLatch expired = new CountDownLatch(1);
        assertTrue(wait.defer("one", expired::countDown));
        assertTrue(expired.await(5, TimeUnit.SECONDS));
        assertFalse(wait.defer("one", () -> fail()));
        assertNull(wait.pending("one"));
        wait.validated("one");
    }

    @Test
    public void disableCancelsOutstandingOpens() {
        ProviderWait wait = new ProviderWait();
        wait.defer("one", () -> fail());
        var pending = wait.pending("one");
        wait.clear();
        assertTrue(pending.isCompletedExceptionally());
        assertNull(wait.pending("one"));
    }
}
