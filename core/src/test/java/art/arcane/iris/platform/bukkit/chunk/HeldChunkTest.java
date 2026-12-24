package art.arcane.iris.platform.bukkit.chunk;

import art.arcane.volmlib.nativelib.terrain.NativeChunkRequest;
import org.junit.Test;
import org.mockito.InOrder;

import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

public class HeldChunkTest {
    private final TicketHolder tickets = mock(TicketHolder.class);
    private final NativeChunkRequest first = mock(NativeChunkRequest.class);
    private final NativeChunkRequest second = mock(NativeChunkRequest.class);
    private final HeldChunk held = new HeldChunk(tickets);

    @Test
    public void aChunkIsHeldOnceForAllItsBlocks() {
        when(tickets.request(3, -4)).thenReturn(first);

        held.moveTo(3, -4);
        held.moveTo(3, -4);

        verify(tickets, times(1)).request(3, -4);
        verify(first, never()).close();
    }

    @Test
    public void theNextChunkIsHeldBeforeTheLastOneIsLetGo() {
        when(tickets.request(3, -4)).thenReturn(first);
        when(tickets.request(3, -3)).thenReturn(second);

        held.moveTo(3, -4);
        held.moveTo(3, -3);

        InOrder order = inOrder(tickets, first);
        order.verify(tickets).request(3, -3);
        order.verify(first).close();
        verify(second, never()).close();
    }

    @Test
    public void theLastChunkIsLetGoOnce() {
        held.close();
        when(tickets.request(3, -4)).thenReturn(first);
        held.moveTo(3, -4);

        held.close();
        held.close();

        verify(first, times(1)).close();
    }
}
