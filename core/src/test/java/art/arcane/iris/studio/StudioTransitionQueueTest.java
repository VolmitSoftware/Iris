package art.arcane.iris.studio;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class StudioTransitionQueueTest {
    @Test
    public void studioTransitionsWaitForTheInFlightOpenBeforeReplacement() {
        StudioSVC.StudioTransitionQueue transitions = new StudioSVC.StudioTransitionQueue();
        CompletableFuture<String> firstGate = new CompletableFuture<>();
        CompletableFuture<String> secondGate = new CompletableFuture<>();
        List<String> events = new ArrayList<>();

        CompletableFuture<String> first = transitions.submit(() -> {
            events.add("first-start");
            return firstGate;
        });
        CompletableFuture<String> second = transitions.submit(() -> {
            events.add("second-start");
            return secondGate;
        });

        assertEquals(List.of("first-start"), events);
        assertFalse(first.isDone());
        assertFalse(second.isDone());

        firstGate.complete("first");
        assertEquals(List.of("first-start", "second-start"), events);
        assertEquals("first", first.join());
        assertFalse(second.isDone());

        secondGate.complete("second");
        assertEquals("second", second.join());
    }

    @Test
    public void externallyCompletedTransitionStillHoldsTheQueueUntilItsOperationSettles() {
        StudioSVC.StudioTransitionQueue transitions = new StudioSVC.StudioTransitionQueue();
        CompletableFuture<String> firstGate = new CompletableFuture<>();
        CompletableFuture<String> secondGate = new CompletableFuture<>();
        List<String> events = new ArrayList<>();

        CompletableFuture<String> first = transitions.submit(() -> {
            events.add("first-start");
            return firstGate;
        });
        CompletableFuture<String> second = transitions.submit(() -> {
            events.add("second-start");
            return secondGate;
        });

        assertTrue(first.completeExceptionally(new IllegalStateException("public timeout")));
        assertEquals(List.of("first-start"), events);
        assertFalse(second.isDone());

        firstGate.complete("late-first");
        assertEquals(List.of("first-start", "second-start"), events);
        assertFalse(second.isDone());

        secondGate.complete("second");
        assertEquals("second", second.join());
    }
}
