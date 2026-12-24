package art.arcane.iris.platform.bukkit.chunk;

import art.arcane.iris.platform.bukkit.BukkitPlatform;
import art.arcane.iris.world.task.J;
import org.bukkit.Chunk;
import org.bukkit.World;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.mockito.MockedStatic;

import java.util.concurrent.CompletableFuture;

import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

public class PluginTicketRequestTest {
    private final World world = mock(World.class);
    private final TicketHolder tickets = mock(TicketHolder.class);
    private final CompletableFuture<Chunk> loading = new CompletableFuture<>();
    private MockedStatic<BukkitPlatform> platform;
    private MockedStatic<J> scheduling;

    @Before
    public void mockServer() {
        platform = mockStatic(BukkitPlatform.class);
        platform.when(() -> BukkitPlatform.chunkAtAsync(world, 4, -4, true)).thenReturn(loading);
        scheduling = mockStatic(J.class);
        scheduling.when(() -> J.runRegion(eq(world), anyInt(), anyInt(), any(Runnable.class))).thenAnswer(call -> {
            call.<Runnable>getArgument(3).run();
            return true;
        });
    }

    @After
    public void releaseServer() {
        scheduling.close();
        platform.close();
    }

    @Test
    public void aChunkIsHeldOnlyFromWhenItIsLoadedUntilTheRequestIsClosed() {
        PluginTicketRequest request = new PluginTicketRequest(world, tickets, 4, -4);
        verifyNoInteractions(tickets);

        Chunk chunk = mock(Chunk.class);
        loading.complete(chunk);
        assertSame(chunk, request.chunk().join());
        verify(tickets).addTicket(4, -4);

        request.close();
        request.close();
        verify(tickets, times(1)).removeTicket(4, -4);
    }

    @Test
    public void aChunkThatLoadsAfterTheRequestIsClosedIsNotHeld() {
        PluginTicketRequest request = new PluginTicketRequest(world, tickets, 4, -4);
        request.close();

        loading.complete(mock(Chunk.class));

        assertTrue(request.chunk().isDone());
        verifyNoInteractions(tickets);
    }
}
