package art.arcane.iris.spi;

import org.junit.Test;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

public class FutureCompletionTest {
    @Test
    public void aComputationCompletesTheFutureWithItsValue() {
        CompletableFuture<String> future = new CompletableFuture<>();

        FutureCompletion.complete(future, () -> "computed");

        assertEquals("computed", future.join());
    }

    @Test
    public void aFailedComputationCompletesTheFutureExceptionallyWithTheSameFailure() {
        CompletableFuture<String> future = new CompletableFuture<>();
        IllegalStateException failure = new IllegalStateException("expected by the test");

        FutureCompletion.complete(future, () -> {
            throw failure;
        });

        assertSame(failure, causeOf(future));
    }

    @Test
    public void aVirtualMachineErrorCompletesTheFutureAndIsNotRethrown() {
        CompletableFuture<Void> future = new CompletableFuture<>();
        StackOverflowError overflow = new StackOverflowError("expected by the test");

        FutureCompletion.run(future, () -> {
            throw overflow;
        });

        assertSame(overflow, causeOf(future));
    }

    @Test
    public void anInterruptedComputationRestoresTheInterruptFlag() {
        CompletableFuture<Void> future = new CompletableFuture<>();
        InterruptedException interruption = new InterruptedException("expected by the test");

        try {
            FutureCompletion.run(future, () -> {
                throw interruption;
            });

            assertTrue(Thread.currentThread().isInterrupted());
            assertSame(interruption, causeOf(future));
        } finally {
            Thread.interrupted();
        }
    }

    @Test
    public void aCompletedActionCompletesTheFutureWithNull() {
        CompletableFuture<Void> future = new CompletableFuture<>();
        AtomicBoolean ran = new AtomicBoolean();

        FutureCompletion.run(future, () -> ran.set(true));

        assertTrue(ran.get());
        assertNull(future.join());
    }

    @Test
    public void aHandOffLeavesTheFutureToTheWorkItArranged() {
        CompletableFuture<String> future = new CompletableFuture<>();

        assertTrue(FutureCompletion.handOff(future, () -> {
        }));

        assertFalse(future.isDone());
    }

    @Test
    public void aThrowingHandOffFailsTheFuture() {
        CompletableFuture<String> future = new CompletableFuture<>();
        IllegalStateException refused = new IllegalStateException("expected by the test");

        assertFalse(FutureCompletion.handOff(future, () -> {
            throw refused;
        }));

        assertSame(refused, causeOf(future));
    }

    @Test
    public void aStartedOperationReturnsItsOwnFuture() {
        CompletableFuture<String> running = new CompletableFuture<>();

        assertSame(running, FutureCompletion.start(() -> running));
    }

    @Test
    public void anOperationThatThrowsBeforeStartingBecomesAFailedFuture() {
        OutOfMemoryError exhausted = new OutOfMemoryError("expected by the test");

        CompletableFuture<String> started = FutureCompletion.start(() -> {
            throw exhausted;
        });

        assertSame(exhausted, causeOf(started));
    }

    private static Throwable causeOf(CompletableFuture<?> future) {
        assertTrue(future.isCompletedExceptionally());
        return assertThrows(CompletionException.class, future::join).getCause();
    }
}
