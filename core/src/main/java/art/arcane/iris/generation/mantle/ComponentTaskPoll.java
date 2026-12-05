package art.arcane.iris.generation.mantle;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * One bounded wait for a mantle component task to complete. A wait that ends before the task does
 * throws {@link TimeoutException}, which hands the waiter a chance to notice a dropped submission
 * or report a slow component before it waits again.
 */
@FunctionalInterface
public interface ComponentTaskPoll {
    long INTERVAL_MS = 1000L;
    ComponentTaskPoll WALL_CLOCK = completion -> completion.get(INTERVAL_MS, TimeUnit.MILLISECONDS);

    void awaitCompletion(CompletableFuture<Void> completion)
            throws InterruptedException, ExecutionException, TimeoutException;
}
