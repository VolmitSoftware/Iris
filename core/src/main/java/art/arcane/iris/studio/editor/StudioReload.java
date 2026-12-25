package art.arcane.iris.studio.editor;

import com.google.gson.JsonArray;

import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/** Hotloads the studio worlds of a changed pack and collects why one could not take the files over. */
final class StudioReload {
    // Studio reads at most 16 KiB of an answer, and one character can take six bytes in it.
    private static final int MAX_ERRORS = 3;
    private static final int MAX_LENGTH = 800;

    private StudioReload() {
    }

    /** Empty when every world reloaded. A world that needs longer than {@code limit} keeps reloading. */
    static JsonArray run(List<OpenStudios.Studio> studios, Duration limit) {
        List<CompletableFuture<Void>> pending = new ArrayList<>();
        for (OpenStudios.Studio studio : studios) {
            pending.add(start(studio));
        }
        long deadline = System.nanoTime() + limit.toNanos();
        Set<String> errors = new LinkedHashSet<>();
        for (CompletableFuture<Void> reload : pending) {
            String error = await(reload, deadline);
            if (error != null && errors.size() < MAX_ERRORS) {
                errors.add(error);
            }
        }
        JsonArray result = new JsonArray();
        errors.forEach(result::add);
        return result;
    }

    private static CompletableFuture<Void> start(OpenStudios.Studio studio) {
        try {
            return studio.hotload().get();
        } catch (RuntimeException failure) {
            return CompletableFuture.failedFuture(failure);
        }
    }

    private static String await(CompletableFuture<Void> reload, long deadline) {
        try {
            reload.get(Math.max(0L, deadline - System.nanoTime()), TimeUnit.NANOSECONDS);
            return null;
        } catch (TimeoutException slow) {
            return "The studio world is still reloading.";
        } catch (ExecutionException failure) {
            return describe(failure.getCause());
        } catch (CancellationException cancelled) {
            return "The studio world was closed before it reloaded.";
        } catch (InterruptedException stopped) {
            Thread.currentThread().interrupt();
            return "The server stopped before the studio world reloaded.";
        }
    }

    private static String describe(Throwable failure) {
        StringBuilder text = new StringBuilder();
        Set<Throwable> seen = new LinkedHashSet<>();
        for (Throwable cause = failure; cause != null && seen.add(cause); cause = cause.getCause()) {
            boolean wrapper = cause.getCause() != null
                    && (cause instanceof CompletionException || cause instanceof ExecutionException);
            String message = cause.getMessage();
            if (wrapper || message == null || message.isBlank() || text.indexOf(message) >= 0) {
                continue;
            }
            text.append(text.isEmpty() ? "" : ": ").append(message);
        }
        String line = text.isEmpty() ? failure.getClass().getSimpleName() : text.toString();
        line = line.replaceAll("\\p{Cntrl}+", " ").strip();
        return line.length() > MAX_LENGTH ? line.substring(0, MAX_LENGTH - 3) + "..." : line;
    }
}
