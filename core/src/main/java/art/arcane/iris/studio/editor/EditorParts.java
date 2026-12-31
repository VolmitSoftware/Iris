package art.arcane.iris.studio.editor;

import art.arcane.volmlib.util.editor.service.EditorError;
import com.google.gson.JsonObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.Base64;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.zip.GZIPOutputStream;

/** Gives out content too large for one answer in pieces. */
final class EditorParts {
    static final int PIECE = 704 << 10;
    static final long KEPT_BYTES = 128L << 20;
    static final Duration KEEP = Duration.ofSeconds(60);

    /** What is transferred. The hash and the size are of {@code bytes} as they are. */
    record Content(String sha256, String encoding, byte[] bytes) {
        static Content gzip(byte[] plain) throws IOException {
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            try (GZIPOutputStream gzip = new GZIPOutputStream(bytes)) {
                gzip.write(plain);
            }
            byte[] compressed = bytes.toByteArray();
            return new Content(EditorSnapshot.digest(compressed), "gzip", compressed);
        }

        static Content zip(byte[] archive) {
            return new Content(EditorSnapshot.digest(archive), "zip", archive);
        }
    }

    @FunctionalInterface
    interface Source {
        Content make() throws EditorError, IOException;
    }

    private record Kept(Content content, Instant asked) {
    }

    private final Clock clock;
    // In the order of the last request, oldest first.
    private final Map<String, Kept> kept = new LinkedHashMap<>();

    EditorParts(Clock clock) {
        this.clock = clock;
    }

    /** {@code key} names the content for the pieces that follow; {@code query} may hold {@code at} and {@code have}. */
    JsonObject answer(String key, Map<String, String> query, Source source) throws EditorError, IOException {
        long at = at(query.getOrDefault("at", "0"));
        Content content = at == 0 ? null : known(key);
        if (content == null) {
            content = source.make();
        }
        keep(key, content);
        JsonObject part = new JsonObject();
        part.addProperty("sha256", content.sha256());
        part.addProperty("bytes", content.bytes().length);
        part.addProperty("encoding", content.encoding());
        if (content.sha256().equals(query.get("have"))) {
            return part;
        }
        int from = (int) Math.min(at, content.bytes().length);
        part.addProperty("at", at);
        part.addProperty("data", Base64.getEncoder().encodeToString(Arrays.copyOfRange(content.bytes(), from, Math.min(content.bytes().length, from + PIECE))));
        return part;
    }

    private static long at(String text) throws EditorError {
        if (!text.matches("[0-9]{1,10}")) {
            throw new EditorError(EditorError.Code.INVALID_REQUEST, "at is not a position.");
        }
        return Long.parseLong(text);
    }

    private synchronized Content known(String key) {
        Kept known = kept.get(key);
        return known == null ? null : known.content();
    }

    private synchronized void keep(String key, Content content) {
        kept.remove(key);
        if (content.bytes().length <= PIECE) {
            return;
        }
        kept.put(key, new Kept(content, clock.instant()));
        long bytes = kept.values().stream().mapToLong(each -> each.content().bytes().length).sum();
        for (Iterator<Kept> oldest = kept.values().iterator(); bytes > KEPT_BYTES; ) {
            bytes -= oldest.next().content().bytes().length;
            oldest.remove();
        }
    }

    synchronized void sweep() {
        Instant old = clock.instant().minus(KEEP);
        kept.values().removeIf(each -> each.asked().isBefore(old));
    }

    synchronized void clear() {
        kept.clear();
    }
}
