package art.arcane.iris.world.runtime;

import art.arcane.volmlib.util.math.Position2;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.function.Function;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

public class EntryChunkRequestsTest {
    private static final EntryArea AREA = EntryArea.seenFrom(0, 0);
    private static final Position2 ENTRY = AREA.finishedChunks().getFirst();
    private static final Position2 NEIGHBOUR = AREA.finishedChunks().getLast();

    @Test
    public void theNearestChunkIsAskedForFirst() {
        List<Position2> asked = new ArrayList<>();

        assertFalse(EntryChunkRequests.request(AREA, (Position2 chunk) -> {
            asked.add(chunk);
            return new CompletableFuture<String>();
        }).isDone());

        assertEquals(AREA.finishedChunks(), asked);
    }

    @Test
    public void theEntryChunkIsTheAnswerOnceAllAreThere() {
        CompletableFuture<String> neighbours = new CompletableFuture<>();
        CompletableFuture<String> finished = EntryChunkRequests.request(AREA,
                server(ENTRY, CompletableFuture.completedFuture("entry"), neighbours));
        assertFalse(finished.isDone());

        neighbours.complete("neighbour");

        assertEquals("entry", finished.join());
    }

    @Test
    public void aRefusedChunkWaitsForTheOthersBeforeItFails() {
        CompletableFuture<String> pending = new CompletableFuture<>();
        IllegalStateException refused = new IllegalStateException("entry neighbour request rejected");
        CompletableFuture<String> finished = EntryChunkRequests.request(AREA, (Position2 chunk) -> {
            if (chunk.equals(NEIGHBOUR)) {
                throw refused;
            }
            return pending;
        });
        assertFalse(finished.isDone());

        pending.complete("loaded");

        assertSame(refused, failure(finished));
    }

    @Test
    public void theFailureOfTheEntryChunkNamesTheOthersOnce() {
        CompletableFuture<String> neighbours = new CompletableFuture<>();
        IllegalStateException entryFailure = new IllegalStateException("entry chunk failed");
        IllegalArgumentException neighbourFailure = new IllegalArgumentException("entry neighbour failed");
        CompletableFuture<String> finished = EntryChunkRequests.request(AREA,
                server(ENTRY, CompletableFuture.failedFuture(entryFailure), neighbours));

        neighbours.completeExceptionally(neighbourFailure);

        assertSame(entryFailure, failure(finished));
        assertEquals(List.of(neighbourFailure), List.of(entryFailure.getSuppressed()));
    }

    @Test
    public void anAnswerWithoutAChunkIsAFailure() {
        CompletableFuture<String> finished = EntryChunkRequests.request(AREA,
                (Position2 chunk) -> CompletableFuture.completedFuture(null));

        assertTrue(failure(finished).getMessage().contains("without a chunk"));
    }

    @Test
    public void aServerWithoutAnAnswerIsAFailure() {
        CompletableFuture<String> finished = EntryChunkRequests.request(AREA, (Position2 chunk) -> null);

        assertTrue(failure(finished).getMessage().contains("no completion future"));
    }

    private static Function<Position2, CompletableFuture<String>> server(
            Position2 special, CompletableFuture<String> answer, CompletableFuture<String> others) {
        return (Position2 chunk) -> chunk.equals(special) ? answer : others;
    }

    private static Throwable failure(CompletableFuture<String> finished) {
        return assertThrows(ExecutionException.class, finished::get).getCause();
    }
}
