package art.arcane.iris.platform.bukkit.chunk;

import art.arcane.iris.platform.bukkit.BukkitPlatform;
import art.arcane.iris.platform.bukkit.nms.INMS;
import art.arcane.iris.platform.bukkit.nms.INMSBinding;
import art.arcane.volmlib.nativelib.terrain.NativeChunkRequest;
import art.arcane.volmlib.nativelib.terrain.NativeSavedChunkRequest;
import org.bukkit.Chunk;
import org.bukkit.World;
import org.bukkit.plugin.Plugin;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.mockito.MockedStatic;

import java.util.concurrent.CompletableFuture;

import static org.junit.Assert.assertSame;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

public class TicketHolderTest {
    private final World world = mock(World.class);
    private final INMSBinding binding = mock(INMSBinding.class);
    private final TicketHolder tickets = new TicketHolder(world);
    private MockedStatic<INMS> nms;
    private MockedStatic<BukkitPlatform> platform;

    @Before
    public void mockServer() {
        nms = mockStatic(INMS.class);
        nms.when(INMS::get).thenReturn(binding);
        platform = mockStatic(BukkitPlatform.class);
        platform.when(() -> BukkitPlatform.chunkAtAsync(world, 3, -4, true))
                .thenReturn(CompletableFuture.completedFuture(mock(Chunk.class)));
    }

    @After
    public void releaseServer() {
        platform.close();
        nms.close();
    }

    @Test
    public void aServerThatHoldsRequestedChunksNeedsNoPluginTicket() {
        NativeChunkRequest request = nativeRequest();

        assertSame(request.chunk(), tickets.request(3, -4).chunk());

        verify(world, never()).addPluginChunkTicket(anyInt(), anyInt(), any());
    }

    @Test
    public void releasingEverythingEndsTheRequestsThatAreStillOpen() {
        NativeChunkRequest open = nativeRequest();
        tickets.request(3, -4);
        NativeChunkRequest closed = nativeRequest();
        tickets.request(3, -4).close();
        verify(open, never()).close();
        verify(closed).close();

        tickets.releaseAll();

        verify(open).close();
        verify(closed).close();
    }

    private NativeChunkRequest nativeRequest() {
        NativeChunkRequest request = mock(NativeChunkRequest.class);
        when(request.chunk()).thenReturn(new CompletableFuture<>());
        when(binding.holdsRequestedChunks()).thenReturn(true);
        when(binding.requestChunk(world, 3, -4)).thenReturn(request);
        return request;
    }

    @Test
    public void savedChunksAreLetGoWithEverythingElse() {
        NativeSavedChunkRequest open = mock(NativeSavedChunkRequest.class);
        when(binding.requestSavedChunk(world, 3, -4)).thenReturn(open);
        CompletableFuture<Chunk> chunk = new CompletableFuture<>();
        when(open.chunk()).thenReturn(chunk);
        CompletableFuture<Void> light = new CompletableFuture<>();
        doReturn(light).when(open).light();

        NativeSavedChunkRequest request = tickets.requestSaved(3, -4);
        assertSame(chunk, request.chunk());
        assertSame(light, request.light());
        tickets.releaseAll();
        verify(open).close();
        tickets.requestSaved(3, -4).close();
        tickets.releaseAll();

        verify(open, times(2)).close();
        verify(world, never()).addPluginChunkTicket(anyInt(), anyInt(), any());
    }

    @Test
    public void anyOtherServerGetsAPluginTicket() {
        Plugin plugin = mock(Plugin.class);
        platform.when(BukkitPlatform::plugin).thenReturn(plugin);

        tickets.request(3, -4);

        verify(world).addPluginChunkTicket(3, -4, plugin);
    }
}
