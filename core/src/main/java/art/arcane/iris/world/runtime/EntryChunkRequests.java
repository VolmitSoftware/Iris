package art.arcane.iris.world.runtime;

import art.arcane.volmlib.util.math.Position2;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.function.Function;

/** Asks the server for the chunks around the entry point of a new world, all at once and the nearest first. */
public final class EntryChunkRequests {
    private EntryChunkRequests() {
    }

    /** Ends with the entry chunk once all chunks have ended, so a failure never leaves one generating behind it. */
    public static <C> CompletableFuture<C> request(EntryArea area, Function<Position2, CompletableFuture<C>> server) {
        List<CompletableFuture<C>> requests = new ArrayList<>();
        for (Position2 chunk : area.finishedChunks()) {
            requests.add(request(server, chunk));
        }
        CompletableFuture<C> finished = new CompletableFuture<>();
        CompletableFuture.allOf(requests.toArray(CompletableFuture<?>[]::new)).whenComplete((Void ignored, Throwable failure) -> {
            if (failure == null) {
                finished.complete(requests.getFirst().join());
            } else {
                finished.completeExceptionally(failureOf(requests));
            }
        });
        return finished;
    }

    private static <C> CompletableFuture<C> request(Function<Position2, CompletableFuture<C>> server, Position2 chunk) {
        try {
            CompletableFuture<C> request = Objects.requireNonNull(
                    server.apply(chunk), "Entry chunk request returned no completion future.");
            return request.thenApply((C loaded) -> Objects.requireNonNull(loaded, "Entry chunk request completed without a chunk."));
        } catch (RuntimeException | Error failure) {
            return CompletableFuture.failedFuture(failure);
        }
    }

    private static Throwable failureOf(List<? extends CompletableFuture<?>> requests) {
        Throwable first = null;
        Map<Throwable, Boolean> known = new IdentityHashMap<>();
        for (CompletableFuture<?> request : requests) {
            if (!request.isCompletedExceptionally()) {
                continue;
            }
            Throwable failure = request.exceptionNow();
            while (failure instanceof CompletionException && failure.getCause() != null) {
                failure = failure.getCause();
            }
            if (known.put(failure, Boolean.TRUE) != null) {
                continue;
            }
            if (first == null) {
                first = failure;
            } else {
                first.addSuppressed(failure);
            }
        }
        return first;
    }
}
