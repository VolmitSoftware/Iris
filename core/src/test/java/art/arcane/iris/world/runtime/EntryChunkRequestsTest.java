package art.arcane.iris.world.runtime;

import org.bukkit.Chunk;
import org.bukkit.World;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.mockito.MockedStatic;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.when;

public class EntryChunkRequestsTest {
    private static final EntryArea AREA = EntryArea.seenFrom(0, 0);

    private final World world = mock(World.class);
    private final WorldRuntimeControlService runtime = mock(WorldRuntimeControlService.class);
    private MockedStatic<WorldRuntimeControlService> control;

    @Before
    public void prepare() {
        control = mockStatic(WorldRuntimeControlService.class);
        control.when(WorldRuntimeControlService::get).thenReturn(runtime);
    }

    @After
    public void release() {
        control.close();
    }

    @Test
    public void everyChunkIsUrgentAndTheNearestIsAskedForFirst() {
        List<String> asked = new ArrayList<>();
        when(runtime.requestChunkAsync(eq(world), anyInt(), anyInt(), eq(true), eq(true))).thenAnswer(invocation -> {
            asked.add(invocation.getArgument(1) + "," + invocation.getArgument(2));
            return new CompletableFuture<Chunk>();
        });

        assertFalse(EntryChunkRequests.request(world, AREA).isDone());

        assertEquals(AREA.finishedChunks().stream().map(chunk -> chunk.getX() + "," + chunk.getZ()).toList(), asked);
    }

    @Test
    public void theEntryChunkIsTheAnswerOnceAllAreThere() {
        Chunk entry = mock(Chunk.class);
        CompletableFuture<Chunk> neighbours = new CompletableFuture<>();
        when(runtime.requestChunkAsync(eq(world), anyInt(), anyInt(), eq(true), eq(true))).thenReturn(neighbours);
        when(runtime.requestChunkAsync(world, 0, 0, true, true)).thenReturn(CompletableFuture.completedFuture(entry));
        CompletableFuture<Chunk> finished = EntryChunkRequests.request(world, AREA);
        assertFalse(finished.isDone());

        neighbours.complete(mock(Chunk.class));

        assertSame(entry, finished.join());
    }

    @Test
    public void aRefusedChunkWaitsForTheOthersBeforeItFails() {
        CompletableFuture<Chunk> pending = new CompletableFuture<>();
        IllegalStateException refused = new IllegalStateException("entry neighbour request rejected");
        when(runtime.requestChunkAsync(eq(world), anyInt(), anyInt(), eq(true), eq(true))).thenReturn(pending);
        when(runtime.requestChunkAsync(world, -1, -1, true, true)).thenThrow(refused);
        CompletableFuture<Chunk> finished = EntryChunkRequests.request(world, AREA);
        assertFalse(finished.isDone());

        pending.complete(mock(Chunk.class));

        assertSame(refused, failure(finished));
    }

    @Test
    public void theFailureOfTheEntryChunkNamesTheOthersOnce() {
        CompletableFuture<Chunk> neighbours = new CompletableFuture<>();
        IllegalStateException entryFailure = new IllegalStateException("entry chunk failed");
        IllegalArgumentException neighbourFailure = new IllegalArgumentException("entry neighbour failed");
        when(runtime.requestChunkAsync(eq(world), anyInt(), anyInt(), eq(true), eq(true))).thenReturn(neighbours);
        when(runtime.requestChunkAsync(world, 0, 0, true, true)).thenReturn(CompletableFuture.failedFuture(entryFailure));
        CompletableFuture<Chunk> finished = EntryChunkRequests.request(world, AREA);

        neighbours.completeExceptionally(neighbourFailure);

        assertSame(entryFailure, failure(finished));
        assertEquals(List.of(neighbourFailure), List.of(entryFailure.getSuppressed()));
    }

    @Test
    public void anAnswerWithoutAChunkIsAFailure() {
        when(runtime.requestChunkAsync(eq(world), anyInt(), anyInt(), eq(true), eq(true)))
                .thenReturn(CompletableFuture.completedFuture(null));

        assertTrue(failure(EntryChunkRequests.request(world, AREA)).getMessage().contains("without a chunk"));
    }

    private static Throwable failure(CompletableFuture<Chunk> finished) {
        return assertThrows(ExecutionException.class, finished::get).getCause();
    }
}
