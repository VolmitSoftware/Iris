package art.arcane.iris.studio;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class StudioTransitionQueueTest {
    private static final String STUDIO = "studio";

    @Test
    public void studioTransitionsWaitForTheInFlightOpenBeforeReplacement() {
        StudioTransitionQueue<String> transitions = new StudioTransitionQueue<>();
        CompletableFuture<String> firstGate = new CompletableFuture<>();
        CompletableFuture<String> secondGate = new CompletableFuture<>();
        List<String> events = new ArrayList<>();

        CompletableFuture<String> first = transitions.submit(STUDIO, () -> {
            events.add("first-start");
            return firstGate;
        });
        CompletableFuture<String> second = transitions.submit(STUDIO, () -> {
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
        StudioTransitionQueue<String> transitions = new StudioTransitionQueue<>();
        CompletableFuture<String> firstGate = new CompletableFuture<>();
        CompletableFuture<String> secondGate = new CompletableFuture<>();
        List<String> events = new ArrayList<>();

        CompletableFuture<String> first = transitions.submit(STUDIO, () -> {
            events.add("first-start");
            return firstGate;
        });
        CompletableFuture<String> second = transitions.submit(STUDIO, () -> {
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

    @Test
    public void differentStudiosDoNotBlockEachOther() {
        StudioTransitionQueue<UUID> transitions = new StudioTransitionQueue<>();
        CompletableFuture<Void> firstGate = new CompletableFuture<>();

        CompletableFuture<Void> first = transitions.submit(UUID.randomUUID(), () -> firstGate);
        CompletableFuture<Void> second = transitions.submit(
                UUID.randomUUID(),
                () -> CompletableFuture.completedFuture(null));

        assertFalse(first.isDone());
        assertTrue(second.isDone());
    }

    @Test
    public void failedTransitionDoesNotPoisonTheStudioQueue() {
        StudioTransitionQueue<UUID> transitions = new StudioTransitionQueue<>();
        UUID owner = UUID.randomUUID();
        AtomicInteger starts = new AtomicInteger();

        CompletableFuture<Void> first = transitions.submit(owner, () -> CompletableFuture.failedFuture(
                new IllegalStateException("expected")));
        CompletableFuture<Void> second = transitions.submit(owner, () -> {
            starts.incrementAndGet();
            return CompletableFuture.completedFuture(null);
        });

        assertTrue(first.isCompletedExceptionally());
        assertTrue(second.isDone());
        assertEquals(1, starts.get());
    }

    @Test
    public void transitionThatThrowsFailsOnlyItsOwnFuture() {
        StudioTransitionQueue<String> transitions = new StudioTransitionQueue<>();

        CompletableFuture<Void> thrown = transitions.submit(STUDIO, () -> {
            throw new IllegalStateException("expected");
        });
        CompletableFuture<String> next = transitions.submit(STUDIO, () -> CompletableFuture.completedFuture("next"));

        assertTrue(thrown.isCompletedExceptionally());
        assertEquals("next", next.join());
    }
}
