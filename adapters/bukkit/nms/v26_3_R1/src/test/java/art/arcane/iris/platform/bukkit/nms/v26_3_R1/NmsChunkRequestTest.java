package art.arcane.iris.platform.bukkit.nms.v26_3_R1;

import art.arcane.volmlib.nativelib.terrain.NativeChunkRequest;
import art.arcane.volmlib.nativelib.terrain.NativeSavedChunkRequest;
import art.arcane.volmlib.nativelib.v26_3_R1.terrain.NativeTerrainAccessImpl;
import ca.spottedleaf.concurrentutil.util.Priority;
import ca.spottedleaf.moonrise.patches.chunk_system.scheduling.ChunkHolderManager;
import ca.spottedleaf.moonrise.patches.chunk_system.scheduling.ChunkTaskScheduler;
import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import net.minecraft.server.level.ChunkLevel;
import net.minecraft.server.level.FullChunkStatus;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.TicketType;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import org.bukkit.Chunk;
import org.bukkit.craftbukkit.CraftWorld;
import org.junit.Before;
import org.junit.BeforeClass;
import org.junit.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;

import java.lang.reflect.Field;
import java.util.function.Consumer;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.same;
import static org.mockito.Mockito.CALLS_REAL_METHODS;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

public class NmsChunkRequestTest {
    private final NativeTerrainAccessImpl binding = mock(NativeTerrainAccessImpl.class, CALLS_REAL_METHODS);
    private final CraftWorld world = mock(CraftWorld.class);
    private final ChunkTaskScheduler scheduler = mock(ChunkTaskScheduler.class);
    private final ChunkHolderManager manager = mock(ChunkHolderManager.class);

    @BeforeClass
    public static void bootstrapMinecraftRegistries() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @Before
    public void connect() throws Exception {
        Field managerField = ChunkTaskScheduler.class.getField("chunkHolderManager");
        managerField.setAccessible(true);
        managerField.set(scheduler, manager);
        ServerLevel level = mock(ServerLevel.class);
        when(world.getHandle()).thenReturn(level);
        when(level.moonrise$getChunkTaskScheduler()).thenReturn(scheduler);
    }

    @Test
    public void aRequestHoldsItsChunkFullButNotTickingUntilItIsClosed() {
        assertEquals(FullChunkStatus.FULL, ChunkLevel.fullStatus(ChunkHolderManager.FULL_LOADED_TICKET_LEVEL));

        NativeChunkRequest request = binding.requestChunk(world, 3, -4);
        ArgumentCaptor<TicketType> type = ArgumentCaptor.forClass(TicketType.class);
        ArgumentCaptor<Object> id = ArgumentCaptor.forClass(Object.class);
        verify(manager).addTicketAtLevel(type.capture(), eq(3), eq(-4), eq(ChunkHolderManager.FULL_LOADED_TICKET_LEVEL), id.capture());
        assertEquals(TicketType.NO_TIMEOUT, type.getValue().timeout());
        assertTrue(type.getValue().doesLoad());
        assertFalse(type.getValue().doesSimulate());
        assertFalse(type.getValue().persist());
        verify(manager, never()).removeTicketAtLevel(any(TicketType.class), anyInt(), anyInt(), anyInt(), any());

        request.close();
        request.close();
        verify(manager, times(1)).removeTicketAtLevel(same(type.getValue()), eq(3), eq(-4),
                eq(ChunkHolderManager.FULL_LOADED_TICKET_LEVEL), eq(id.getValue()));
    }

    @Test
    public void twoRequestsForOneChunkHoldItIndependently() {
        binding.requestChunk(world, 3, -4);
        binding.requestChunk(world, 3, -4);

        ArgumentCaptor<Object> ids = ArgumentCaptor.forClass(Object.class);
        verify(manager, times(2)).addTicketAtLevel(any(TicketType.class), eq(3), eq(-4),
                eq(ChunkHolderManager.FULL_LOADED_TICKET_LEVEL), ids.capture());
        assertNotEquals(ids.getAllValues().getFirst(), ids.getAllValues().getLast());
    }

    @Test
    public void theChunkIsAskedForOnItsOwnThreadAfterTheTicketIsProcessed() {
        NativeChunkRequest request = binding.requestChunk(world, 3, -4);
        verify(manager, never()).processTicketUpdates();
        Consumer<ChunkAccess> answer = runLoad();

        LevelChunk loaded = mock(LevelChunk.class);
        when(loaded.getPos()).thenReturn(new ChunkPos(3, -4));
        assertFalse(request.chunk().isDone());
        answer.accept(loaded);

        Chunk chunk = request.chunk().join();
        assertEquals(3, chunk.getX());
        assertEquals(-4, chunk.getZ());
    }

    @Test
    public void aChunkTheServerGivesUpIsAnsweredWithNone() {
        NativeChunkRequest request = binding.requestChunk(world, 3, -4);

        runLoad().accept(null);

        assertNull(request.chunk().join());
    }

    @Test
    public void aFailureWhileAskingFailsTheRequest() {
        when(manager.processTicketUpdates()).thenThrow(new IllegalStateException("wrong thread"));
        NativeChunkRequest request = binding.requestChunk(world, 3, -4);
        ArgumentCaptor<Runnable> load = ArgumentCaptor.forClass(Runnable.class);
        verify(scheduler).scheduleChunkTask(eq(3), eq(-4), load.capture());

        load.getValue().run();

        assertTrue(request.chunk().isCompletedExceptionally());
    }

    @Test
    public void aSavedChunkIsNeverMadeAndHeldFromItsArrivalUntilTheEnd() {
        NativeSavedChunkRequest request = binding.requestSavedChunk(world, 3, -4);
        verifyNoInteractions(manager);
        LevelChunk loaded = mock(LevelChunk.class);
        when(loaded.getPos()).thenReturn(new ChunkPos(3, -4));

        savedLoad().accept(loaded);

        assertEquals(3, request.chunk().join().getX());
        ArgumentCaptor<Object> id = ArgumentCaptor.forClass(Object.class);
        verify(manager).addTicketAtLevel(any(TicketType.class), eq(3), eq(-4), eq(ChunkHolderManager.FULL_LOADED_TICKET_LEVEL), id.capture());
        verify(manager, never()).removeTicketAtLevel(any(TicketType.class), anyInt(), anyInt(), anyInt(), any());

        request.close();
        request.close();
        verify(manager, times(1)).removeTicketAtLevel(any(TicketType.class), eq(3), eq(-4),
                eq(ChunkHolderManager.FULL_LOADED_TICKET_LEVEL), eq(id.getValue()));
    }

    @Test
    public void aSavedChunkThatIsMissingOrComesTooLateIsNotHeld() {
        NativeSavedChunkRequest missing = binding.requestSavedChunk(world, 3, -4);
        savedLoad().accept(null);
        assertNull(missing.chunk().join());
        missing.close();

        NativeSavedChunkRequest late = binding.requestSavedChunk(world, 3, -4);
        late.close();
        LevelChunk loaded = mock(LevelChunk.class);
        when(loaded.getPos()).thenReturn(new ChunkPos(3, -4));
        savedLoad().accept(loaded);

        verifyNoInteractions(manager);
    }

    /** Gives the answer to the last question for a chunk that must not be generated. */
    @SuppressWarnings("unchecked")
    private Consumer<ChunkAccess> savedLoad() {
        ArgumentCaptor<Consumer<ChunkAccess>> answer = ArgumentCaptor.forClass(Consumer.class);
        verify(scheduler, atLeastOnce()).scheduleChunkLoad(eq(3), eq(-4), eq(false), same(ChunkStatus.FULL), eq(true), any(Priority.class), answer.capture());
        return answer.getValue();
    }

    @SuppressWarnings("unchecked")
    private Consumer<ChunkAccess> runLoad() {
        ArgumentCaptor<Runnable> load = ArgumentCaptor.forClass(Runnable.class);
        verify(scheduler).scheduleChunkTask(eq(3), eq(-4), load.capture());
        load.getValue().run();
        ArgumentCaptor<Consumer<ChunkAccess>> answer = ArgumentCaptor.forClass(Consumer.class);
        InOrder order = inOrder(manager, scheduler);
        order.verify(manager).processTicketUpdates();
        order.verify(scheduler).scheduleChunkLoad(eq(3), eq(-4), same(ChunkStatus.FULL), eq(false), any(Priority.class), answer.capture());
        return answer.getValue();
    }
}
