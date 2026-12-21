package art.arcane.iris.platform.generation;

import art.arcane.iris.generation.locator.Locator;
import art.arcane.volmlib.util.math.Position2;
import org.junit.Test;

import java.util.List;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;

import static org.junit.Assert.*;
import static org.mockito.Mockito.*;

public class LocateRequestTest {
    private final Position2 origin = new Position2(0, 0);

    @Test
    public void missesAndRejectedLandingsLeaveOtherMatchesAvailable() throws Exception {
        var request = new LocateRequest();
        var rooms = locator(CompletableFuture.completedFuture(null));
        var second = locator(CompletableFuture.completedFuture(origin));
        var third = locator(CompletableFuture.completedFuture(new Position2(1, 1)));
        request.start(null, origin, List.of(rooms, second, third), 120000);
        assertSame(second, request.next().locator());
        assertSame(third, request.next().locator());
        assertNull(request.next());
    }

    @Test
    public void replacementCancelsEveryBranchAndSuppressesPendingResults() throws Exception {
        var request = new LocateRequest();
        var first = new CompletableFuture<Position2>();
        var second = new CompletableFuture<Position2>();
        request.start(null, origin, List.of(locator(first), locator(second)), 120000);
        request.cancel();
        assertTrue(first.isCancelled());
        assertTrue(second.isCancelled());
        assertThrows(CancellationException.class, request::next);
    }

    @SuppressWarnings("unchecked")
    private Locator<Object> locator(CompletableFuture<Position2> future) throws Exception {
        Locator<Object> locator = mock(Locator.class);
        when(locator.find(isNull(), eq(origin), anyLong(), any())).thenReturn(future);
        return locator;
    }
}
