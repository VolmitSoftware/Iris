package art.arcane.iris.structure.placement;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Queue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.function.Predicate;

/**
 * The looks a search takes at its starts, in the order they are added. A look takes seconds, so there is a quicker guess
 * before each, the next ones on threads of their own. Starts that seem to be refused are put off, and looked at only when
 * nothing else stands.
 */
final class StartLooks {
    /** How many starts are guessed at side by side. It takes as many refusals to get there, as most searches end at the first start. */
    private static final int MAX_AHEAD = 3;

    private final Predicate<int[]> open;
    private final Predicate<int[]> guess;
    private final Predicate<int[]> look;
    private final Queue<Guess> waiting = new ArrayDeque<>();
    private final List<int[]> doubtful = new ArrayList<>();
    private int refused;
    private boolean stands;

    /**
     * @param open  whether a start may still be the answer; asked from any thread
     * @param guess whether a start seems to stand; each asked on a new thread
     * @param look  whether it does
     */
    StartLooks(Predicate<int[]> open, Predicate<int[]> guess, Predicate<int[]> look) {
        this.open = open;
        this.guess = guess;
        this.look = look;
    }

    /** Adds the chunk of a start. Returns after a look at the first that waits once enough of them do. */
    void add(int[] chunk) {
        waiting.add(new Guess(chunk));
        guessAhead();
        if (waiting.size() > MAX_AHEAD) {
            lookAtNext();
        }
    }

    void finish() {
        while (!waiting.isEmpty()) {
            lookAtNext();
        }
        for (int[] chunk : doubtful) {
            if (!stands && open.test(chunk)) {
                stands = look.test(chunk);
            }
        }
        doubtful.clear();
    }

    private void lookAtNext() {
        guessAhead();
        Guess next = waiting.remove();
        if (!open.test(next.chunk)) {
            return;
        }
        if (!next.seemsToStand()) {
            doubtful.add(next.chunk);
            refused++;
        } else if (look.test(next.chunk)) {
            stands = true;
        } else {
            refused++;
        }
    }

    private void guessAhead() {
        int ahead = Math.min(MAX_AHEAD, refused + 1);
        for (Guess next : waiting) {
            if (ahead-- == 0) {
                return;
            }
            next.start();
        }
    }

    private final class Guess {
        private final int[] chunk;
        private CompletableFuture<Boolean> answer;

        private Guess(int[] chunk) {
            this.chunk = chunk;
        }

        private void start() {
            if (answer != null) {
                return;
            }
            CompletableFuture<Boolean> pending = new CompletableFuture<>();
            answer = pending;
            Thread.ofPlatform().daemon().name("Iris Structure Search Guess").start(() -> {
                try {
                    pending.complete(open.test(chunk) && guess.test(chunk));
                } catch (Throwable failure) {
                    pending.completeExceptionally(failure);
                }
            });
        }

        private boolean seemsToStand() {
            try {
                return answer.join();
            } catch (CompletionException failure) {
                if (failure.getCause() instanceof RuntimeException cause) {
                    throw cause;
                }
                if (failure.getCause() instanceof Error cause) {
                    throw cause;
                }
                throw failure;
            }
        }
    }
}
