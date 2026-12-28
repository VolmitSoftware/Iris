package art.arcane.iris.studio.editor;

import art.arcane.volmlib.util.editor.service.EditorError;
import art.arcane.volmlib.util.editor.service.EditorReplies;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.util.Base64;
import java.util.LinkedHashSet;
import java.util.Optional;
import java.util.Set;
import java.util.zip.Deflater;

/** The files of a pack that one request asks for, as many as fit one piece. */
final class PackFiles {
    static final int MAX_NAMES = 500;
    // The headers of an entry, without its name that stands in two of them.
    private static final int ENTRY = 128;

    private PackFiles() {
    }

    /** The paths of {@code {"files":[...]}}, each once and in the order asked. */
    static Set<String> names(JsonObject body) throws EditorError {
        EditorReplies.fields(body, Set.of("files"));
        if (!(body.get("files") instanceof JsonArray asked) || asked.isEmpty() || asked.size() > MAX_NAMES) {
            throw invalid("files must be a list of 1 to " + MAX_NAMES + " paths.");
        }
        Set<String> names = new LinkedHashSet<>();
        for (JsonElement name : asked) {
            if (!name.isJsonPrimitive() || !name.getAsJsonPrimitive().isString() || !LinkArchive.isPath(name.getAsString())) {
                throw invalid("files holds something that is not a path.");
            }
            names.add(name.getAsString());
        }
        return names;
    }

    static JsonObject answer(EditorSnapshot pack, Set<String> names) throws IOException {
        JsonArray large = new JsonArray();
        JsonArray gone = new JsonArray();
        int left = EditorParts.PIECE;
        byte[] archive;
        try (LinkArchive zip = new LinkArchive()) {
            for (String name : names) {
                Optional<byte[]> file = read(pack, name);
                if (file.isEmpty()) {
                    gone.add(name);
                    continue;
                }
                int size = deflated(file.get()) + ENTRY + 2 * name.getBytes(StandardCharsets.UTF_8).length;
                if (size > EditorParts.PIECE) {
                    large.add(name);
                    continue;
                }
                if (size > left) {
                    break;
                }
                left -= size;
                zip.put(name, file.get());
            }
            archive = zip.finish();
        }
        JsonObject answer = new JsonObject();
        answer.addProperty("archive", Base64.getEncoder().encodeToString(archive));
        answer.add("large", large);
        answer.add("gone", gone);
        return answer;
    }

    static Optional<byte[]> read(EditorSnapshot pack, String name) throws IOException {
        Optional<Path> file = pack.file(name);
        if (file.isEmpty()) {
            return Optional.empty();
        }
        try (InputStream in = Files.newInputStream(file.get(), LinkOption.NOFOLLOW_LINKS)) {
            return Optional.of(in.readAllBytes());
        } catch (NoSuchFileException deleted) {
            return Optional.empty();
        }
    }

    private static int deflated(byte[] data) {
        Deflater deflater = new Deflater(Deflater.DEFAULT_COMPRESSION, true);
        try {
            deflater.setInput(data);
            deflater.finish();
            byte[] buffer = new byte[16384];
            int size = 0;
            while (!deflater.finished()) {
                size += deflater.deflate(buffer);
            }
            return size;
        } finally {
            deflater.end();
        }
    }

    private static EditorError invalid(String message) {
        return new EditorError(EditorError.Code.INVALID_REQUEST, message);
    }
}
