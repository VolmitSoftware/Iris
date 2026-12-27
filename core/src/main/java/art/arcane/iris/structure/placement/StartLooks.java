package art.arcane.iris.structure.placement;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Queue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.function.Predicate;

/**
 * The looks a search takes at its starts, begun in the order they are added and each on a thread of its own. A look takes
 * seconds, most of them waiting for the rivers around, so there is a quicker guess before it. Starts that seem to be refused
 * are put off, and looked at only when nothing else stands.
 */
final class StartLooks {
    /** How many starts are looked at side by side. It takes as many refusals to get there, as most searches end at the first start. */
    private static final int MAX_AHEAD = 3;

    private final Predicate<int[]> open;
    private final Predicate<int[]> guess;
    private final Predicate<int[]> look;
    private final Queue<Look> waiting = new ArrayDeque<>();
    private final List<int[]> doubtful = new ArrayList<>();
    private int refused;
    private boolean stands;

    /**
     * @param open  whether a start may still be the answer
     * @param guess whether a start seems to stand
     * @param look  whether it does; all three are asked from any thread
     */
    StartLooks(Predicate<int[]> open, Predicate<int[]> guess, Predicate<int[]> look) {
        this.open = open;
        this.guess = guess;
        this.look = look;
    }

    /** Adds the chunk of a start. Returns once the first that waits is looked at, if enough of them do. */
    void add(int[] chunk) {
        waiting.add(new Look(chunk));
        lookAhead();
        if (waiting.size() > MAX_AHEAD) {
            takeNext();
        }
    }

    void finish() {
        while (!waiting.isEmpty()) {
            takeNext();
        }
        for (int[] chunk : doubtful) {
            if (!stands && open.test(chunk)) {
                stands = look.test(chunk);
            }
        }
        doubtful.clear();
    }

    private void takeNext() {
        lookAhead();
        Look next = waiting.remove();
        switch (next.answer()) {
            case STANDS -> stands = true;
            case REFUSED -> refused++;
            case DOUBTFUL -> {
                doubtful.add(next.chunk);
                refused++;
            }
            case TOO_FAR -> {
            }
        }
    }

    private void lookAhead() {
        int ahead = Math.min(MAX_AHEAD, refused + 1);
        for (Look next : waiting) {
            if (ahead-- == 0) {
                return;
            }
            next.start();
        }
    }

    private enum Answer {
        STANDS, REFUSED, DOUBTFUL, TOO_FAR
    }

    private final class Look {
        private final int[] chunk;
        private CompletableFuture<Answer> answer;

        private Look(int[] chunk) {
            this.chunk = chunk;
        }

        private void start() {
            if (answer != null) {
                return;
            }
            CompletableFuture<Answer> pending = new CompletableFuture<>();
            answer = pending;
            Thread.ofPlatform().daemon().name("Iris Structure Search Look").start(() -> {
                try {
                    pending.complete(find());
                } catch (Throwable failure) {
                    pending.completeExceptionally(failure);
                }
            });
        }

        private Answer find() {
            if (!open.test(chunk)) {
                return Answer.TOO_FAR;
            }
            if (!guess.test(chunk)) {
                return Answer.DOUBTFUL;
            }
            return !open.test(chunk) ? Answer.TOO_FAR : look.test(chunk) ? Answer.STANDS : Answer.REFUSED;
        }

        private Answer answer() {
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
