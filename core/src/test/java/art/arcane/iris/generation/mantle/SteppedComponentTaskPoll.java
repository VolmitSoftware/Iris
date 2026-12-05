package art.arcane.iris.generation.mantle;

import art.arcane.iris.testsupport.Await;

import java.time.Duration;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeoutException;

/**
 * A component task poll that times out only when the test advances it, so a test walks every waiter
 * through its slow-component handling one round at a time instead of racing a wall clock.
 */
final class SteppedComponentTaskPoll implements ComponentTaskPoll {
    private static final Duration WAITER_ARRIVAL_GUARD = Duration.ofSeconds(10L);

    private final Object rounds = new Object();
    private long round;
    private int waitersInRound;

    @Override
    public void awaitCompletion(CompletableFuture<Void> completion)
            throws InterruptedException, ExecutionException, TimeoutException {
        completion.whenComplete((ignored, failure) -> wakeWaiters());
        if (!completesWithinRound(completion)) {
            throw new TimeoutException("Poll round ended");
        }
        completion.get();
    }

    /**
     * Ends the current round: every waiter parked in it times out once and arrives in the next round.
     */
    void advance() {
        synchronized (rounds) {
            round++;
            waitersInRound = 0;
            rounds.notifyAll();
        }
    }

    void awaitWaiters(int count) {
        Await.until(count + " component task waiters in the current poll round", WAITER_ARRIVAL_GUARD,
                () -> waitersInRound() >= count);
    }

    private boolean completesWithinRound(CompletableFuture<Void> completion) throws InterruptedException {
        synchronized (rounds) {
            long arrivalRound = round;
            waitersInRound++;
            while (round == arrivalRound && !completion.isDone()) {
                rounds.wait();
            }
            return completion.isDone();
        }
    }

    private int waitersInRound() {
        synchronized (rounds) {
            return waitersInRound;
        }
    }

    private void wakeWaiters() {
        synchronized (rounds) {
            rounds.notifyAll();
        }
    }
}
