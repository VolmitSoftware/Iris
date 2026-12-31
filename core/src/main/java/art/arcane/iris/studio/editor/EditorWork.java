package art.arcane.iris.studio.editor;

import art.arcane.volmlib.util.editor.EditorRefusal;
import art.arcane.volmlib.util.editor.EditorTokens;
import art.arcane.volmlib.util.editor.service.EditorContext;
import art.arcane.volmlib.util.editor.service.EditorError;
import art.arcane.volmlib.util.editor.service.EditorReplies;
import art.arcane.volmlib.util.editor.transport.EditorResponse;
import com.google.gson.JsonObject;

import java.io.IOException;
import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.atomic.AtomicBoolean;

/** Answers that take their time. After five seconds the caller hears that it works, and asks the same again for the result. */
final class EditorWork {
    static final Duration SLOW = Duration.ofSeconds(5);
    static final Duration KEEP = Duration.ofSeconds(60);
    static final int LIMIT = 64;

    /** How far the work is. */
    @FunctionalInterface
    interface Progress {
        Progress NONE = (done, of) -> {
        };

        void at(int done, int of);
    }

    /** May block. A failed future it waits for counts as its own failure. */
    @FunctionalInterface
    interface Task {
        EditorResponse run(Progress progress) throws EditorError, IOException;
    }

    private record Count(int done, int of) {
    }

    private static final class Running {
        private final CompletableFuture<EditorResponse> answer = new CompletableFuture<>();
        private volatile Count count;
        private volatile Instant finished;
    }

    private final EditorContext<IrisEditorScope> context;
    private final Map<String, Running> running = new HashMap<>();

    EditorWork(EditorContext<IrisEditorScope> context) {
        this.context = context;
    }

    /** {@code request} names what is asked for. The same request of a token joins work that runs and takes a result nobody took. */
    CompletionStage<EditorResponse> answer(EditorTokens.Token<IrisEditorScope> token, String request, Task task) throws EditorError {
        String key = token.id() + " " + request;
        Running work;
        synchronized (running) {
            work = running.get(key);
            if (work == null) {
                if (running.size() >= LIMIT) {
                    throw new EditorError(EditorError.Code.BUSY, "Too many requests are being answered.", 1000, null);
                }
                work = new Running();
                running.put(key, work);
                Running started = work;
                Thread.ofVirtual().name("Iris-editor-work").start(() -> run(started, token.id(), task));
            }
        }
        Running joined = work;
        CompletableFuture<EditorResponse> answer = new CompletableFuture<>();
        AtomicBoolean sent = new AtomicBoolean();
        joined.answer.thenAccept(response -> {
            if (sent.compareAndSet(false, true)) {
                // A completion callback can immediately ask again. Retire this result first.
                synchronized (running) {
                    running.remove(key, joined);
                }
                answer.complete(response);
            }
        });
        if (!sent.get()) {
            context.later(SLOW, () -> {
                if (sent.compareAndSet(false, true)) {
                    // The timer must stay free while the response is written to a socket.
                    Thread.ofVirtual().start(() -> answer.complete(working(joined.count)));
                }
            });
        }
        return answer;
    }

    private void run(Running work, String tokenId, Task task) {
        EditorResponse response;
        try {
            context.tokens().stillValid(tokenId);
            response = task.run((done, of) -> work.count = new Count(done, of));
            context.tokens().stillValid(tokenId);
        } catch (EditorRefusal refused) {
            response = EditorReplies.error(EditorError.of(refused));
        } catch (EditorError refused) {
            response = EditorReplies.error(refused);
        } catch (LinkArchive.TooLarge tooLarge) {
            response = EditorReplies.error(new EditorError(EditorError.Code.TOO_LARGE, tooLarge.getMessage()));
        } catch (CompletionException failure) {
            response = context.internal(failure.getCause() == null ? failure : failure.getCause());
        } catch (IOException | RuntimeException | Error failure) {
            response = context.internal(failure);
        }
        work.finished = context.clock().instant();
        work.answer.complete(response);
    }

    /** Drops results that nobody asked for again. */
    void sweep() {
        Instant old = context.clock().instant().minus(KEEP);
        synchronized (running) {
            running.values().removeIf(work -> work.finished != null && work.finished.isBefore(old));
        }
    }

    private static EditorResponse working(Count count) {
        JsonObject body = new JsonObject();
        body.addProperty("working", true);
        if (count != null) {
            body.addProperty("done", count.done());
            body.addProperty("of", count.of());
        }
        return EditorResponse.json(202, body);
    }
}
