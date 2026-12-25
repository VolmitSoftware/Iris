package art.arcane.iris.studio.editor;

import com.google.gson.JsonArray;
import org.junit.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class StudioReloadTest {
    private static final Duration SHORT = Duration.ofMillis(20);

    private static OpenStudios.Studio studio(CompletableFuture<Void> result) {
        return new OpenStudios.Studio(Path.of("demo"), () -> result);
    }

    private static OpenStudios.Studio failing(String message) {
        return studio(CompletableFuture.failedFuture(new IllegalStateException(message)));
    }

    @Test public void reloadedWorldsReportNothing() {
        assertEquals(new JsonArray(), StudioReload.run(List.of(studio(CompletableFuture.completedFuture(null)),
                studio(CompletableFuture.completedFuture(null))), SHORT));
    }

    @Test public void theReasonIsReadableAndNamedOnce() {
        IOException reason = new IOException("Studio pack update is invalid:\nbiomes/cold.json");
        IllegalStateException repeated = new IllegalStateException(reason.getMessage(), reason);
        IllegalStateException outer = new IllegalStateException("Iris studio hotload failed for demo", repeated);

        JsonArray errors = StudioReload.run(List.of(
                studio(CompletableFuture.failedFuture(new CompletionException(outer)))), SHORT);

        assertEquals("[\"Iris studio hotload failed for demo: Studio pack update is invalid: biomes/cold.json\"]", errors.toString());
    }

    @Test public void aReloadThatNeverStartedIsAnError() {
        OpenStudios.Studio refused = new OpenStudios.Studio(Path.of("demo"), () -> {
            throw new IllegalStateException("Studio is not ready for hotload.");
        });

        assertEquals("[\"Studio is not ready for hotload.\"]", StudioReload.run(List.of(refused), SHORT).toString());
    }

    @Test public void aSlowReloadKeepsRunning() {
        CompletableFuture<Void> slow = new CompletableFuture<>();

        JsonArray errors = StudioReload.run(List.of(studio(slow), failing("No biome.")), SHORT);

        assertEquals("[\"The studio world is still reloading.\",\"No biome.\"]", errors.toString());
        assertFalse(slow.isDone());
    }

    @Test public void theAnswerFitsTheLimitOfStudio() {
        List<OpenStudios.Studio> many = new ArrayList<>();
        for (int index = 0; index < 12; index++) {
            many.add(failing(index + "<".repeat(5_000)));
        }

        String answer = StudioReload.run(many, SHORT).toString();

        assertTrue(answer.getBytes(StandardCharsets.UTF_8).length < 15_000);
        assertTrue(answer.contains("..."));
    }
}
