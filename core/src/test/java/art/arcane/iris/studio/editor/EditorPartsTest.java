package art.arcane.iris.studio.editor;

import art.arcane.volmlib.util.editor.service.EditorError;
import com.google.gson.JsonObject;
import org.junit.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Arrays;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.zip.GZIPInputStream;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertThrows;

public class EditorPartsTest {
    private final EditorBench.Time clock = new EditorBench.Time();
    private final EditorParts parts = new EditorParts(clock);
    private final AtomicInteger made = new AtomicInteger();
    private byte[] content = noise(EditorParts.PIECE * 2 + 100, 4);

    private static byte[] noise(int bytes, long seed) {
        byte[] noise = new byte[bytes];
        new Random(seed).nextBytes(noise);
        return noise;
    }

    private JsonObject ask(Map<String, String> query) throws Exception {
        return parts.answer("craft", query, () -> {
            made.incrementAndGet();
            return EditorParts.Content.zip(content);
        });
    }

    private static byte[] data(JsonObject part) {
        return Base64.getDecoder().decode(part.get("data").getAsString());
    }

    @Test
    public void aSmallContentHasTheShapeOfTheContract() throws Exception {
        JsonObject expected = EditorBench.fixture("part");
        byte[] bytes = data(expected);
        JsonObject part = parts.answer("catalog", Map.of(), () -> new EditorParts.Content(EditorSnapshot.digest(bytes), "gzip", bytes));
        assertEquals(expected, part);
        JsonObject held = parts.answer("catalog", Map.of("have", expected.get("sha256").getAsString()), () -> new EditorParts.Content(EditorSnapshot.digest(bytes), "gzip", bytes));
        assertEquals(EditorBench.fixture("part-held"), held);
        try (GZIPInputStream gzip = new GZIPInputStream(new ByteArrayInputStream(EditorParts.Content.gzip("{}".getBytes(StandardCharsets.UTF_8)).bytes()))) {
            assertEquals("{}", new String(gzip.readAllBytes(), StandardCharsets.UTF_8));
        }
    }

    @Test
    public void thePiecesOfOneContentMakeItAgain() throws Exception {
        ByteArrayOutputStream received = new ByteArrayOutputStream();
        while (received.size() < content.length) {
            JsonObject part = ask(Map.of("at", Integer.toString(received.size())));
            assertEquals(received.size(), part.get("at").getAsInt());
            assertEquals(content.length, part.get("bytes").getAsInt());
            received.write(data(part));
        }
        assertArrayEquals(content, received.toByteArray());
        assertEquals("the pieces come from one reading", 1, made.get());
    }

    @Test
    public void aContentIsMadeAgainAMinuteAfterTheLastPiece() throws Exception {
        String before = ask(Map.of()).get("sha256").getAsString();
        content = noise(EditorParts.PIECE + 1, 5);
        for (int wait = 0; wait < 3; wait++) {
            clock.pass(Duration.ofSeconds(50));
            parts.sweep();
            assertEquals(before, ask(Map.of("at", "100")).get("sha256").getAsString());
        }
        clock.pass(Duration.ofSeconds(61));
        parts.sweep();
        JsonObject part = ask(Map.of("at", Integer.toString(EditorParts.PIECE * 2)));
        assertNotEquals("another hash makes Studio start again", before, part.get("sha256").getAsString());
        assertEquals("", part.get("data").getAsString());
    }

    @Test
    public void theFirstPieceIsAlwaysReadAnew() throws Exception {
        ask(Map.of());
        content = noise(EditorParts.PIECE + 1, 6);
        assertEquals(EditorSnapshot.digest(content), ask(Map.of("at", "0")).get("sha256").getAsString());
        assertArrayEquals(Arrays.copyOf(content, EditorParts.PIECE), data(ask(Map.of())));
    }

    @Test
    public void positionsThatAreNoneAreRefused() {
        for (String at : List.of("-1", "x", "", "99999999999")) {
            EditorError refused = assertThrows(EditorError.class, () -> ask(Map.of("at", at)));
            assertEquals(EditorError.Code.INVALID_REQUEST, refused.code());
        }
    }

    @Test
    public void theOldestContentsGiveWayToNewOnes() throws Exception {
        int size = (int) (EditorParts.KEPT_BYTES / 2);
        AtomicInteger reads = new AtomicInteger();
        for (String key : List.of("one", "two", "three", "one")) {
            parts.answer(key, Map.of("at", "1"), () -> {
                reads.incrementAndGet();
                return new EditorParts.Content(key, "zip", new byte[size]);
            });
        }
        assertEquals(4, reads.get());
        parts.answer("three", Map.of("at", "1"), () -> {
            throw new AssertionError("still kept");
        });
    }
}
