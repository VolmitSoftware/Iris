package art.arcane.iris.studio.editor;

import art.arcane.iris.pack.AtomicDirectoryPublisher;
import art.arcane.volmlib.util.editor.service.EditorError;
import art.arcane.volmlib.util.editor.service.EditorReplies;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.io.ByteArrayInputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.security.DigestOutputStream;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipException;
import java.util.zip.ZipInputStream;

/** The new contents a pairing sent for a change, on disk under their hash until the change is applied. */
final class EditorUploads {
    static final long TOKEN_BYTES = 64L << 20;
    static final Duration KEEP = Duration.ofMinutes(10);
    static final Pattern HASH = Pattern.compile("[0-9a-f]{64}");
    private static final String PART = ".part";

    private final Path folder;
    private final Clock clock;
    private final Map<String, Instant> used = new HashMap<>();

    /** Starts empty: what a stopped server left behind belongs to no request any more. */
    EditorUploads(Path folder, Clock clock) throws IOException {
        this.folder = folder;
        this.clock = clock;
        AtomicDirectoryPublisher.deleteTree(folder);
    }

    /** Takes {@code {"archive"}} or one piece {@code {"sha256","bytes","at","data"}} and names the contents that are complete. */
    synchronized JsonObject take(String tokenId, JsonObject body) throws EditorError, IOException {
        Path own = Files.createDirectories(folder.resolve(tokenId));
        used.put(tokenId, clock.instant());
        List<String> held = body.has("archive") ? archive(own, body) : piece(own, body);
        JsonArray names = new JsonArray();
        held.forEach(names::add);
        JsonObject answer = new JsonObject();
        answer.add("held", names);
        return answer;
    }

    private static List<String> archive(Path own, JsonObject body) throws EditorError, IOException {
        EditorReplies.fields(body, Set.of("archive"));
        byte[] archive = bytes(body, "archive");
        long left = TOKEN_BYTES - size(own);
        List<String> held = new ArrayList<>();
        try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(archive))) {
            for (ZipEntry entry = zip.getNextEntry(); entry != null; entry = zip.getNextEntry()) {
                if (!HASH.matcher(entry.getName()).matches()) {
                    throw invalid("archive holds an entry that is not named by its SHA-256.");
                }
                left -= store(own, entry.getName(), zip, left);
                held.add(entry.getName());
            }
        } catch (ZipException | EOFException broken) {
            throw invalid("archive is not a ZIP.");
        }
        if (held.isEmpty()) {
            throw invalid("archive is not a ZIP with files.");
        }
        return held;
    }

    /** Returns what the file adds to the folder. */
    private static long store(Path own, String sha256, InputStream in, long left) throws EditorError, IOException {
        Path file = own.resolve(sha256);
        if (Files.exists(file)) {
            return 0;
        }
        Path written = own.resolve(sha256 + ".zip");
        MessageDigest digest = EditorSnapshot.sha256();
        long bytes = 0;
        try {
            try (OutputStream out = new DigestOutputStream(Files.newOutputStream(written), digest)) {
                byte[] buffer = new byte[16384];
                for (int read; (read = in.read(buffer)) >= 0; ) {
                    if ((bytes += read) > left) {
                        throw full();
                    }
                    out.write(buffer, 0, read);
                }
            }
            if (!HexFormat.of().formatHex(digest.digest()).equals(sha256)) {
                throw invalid("The content of " + sha256 + " has another SHA-256.");
            }
            Files.move(written, file, StandardCopyOption.REPLACE_EXISTING);
            Files.deleteIfExists(own.resolve(sha256 + PART));
            return bytes;
        } finally {
            Files.deleteIfExists(written);
        }
    }

    private static List<String> piece(Path own, JsonObject body) throws EditorError, IOException {
        EditorReplies.fields(body, Set.of("sha256", "bytes", "at", "data"));
        String sha256 = EditorReplies.string(body, "sha256", HASH);
        long bytes = number(body, "bytes");
        long at = number(body, "at");
        byte[] data = bytes(body, "data");
        if (at + data.length > bytes) {
            throw invalid("The piece ends behind the file.");
        }
        if (Files.exists(own.resolve(sha256))) {
            return List.of(sha256);
        }
        Path part = own.resolve(sha256 + PART);
        long held = Files.exists(part) ? Files.size(part) : 0;
        if (at > held) {
            throw behind("The piece starts behind what the server holds.", held);
        }
        int known = (int) Math.min(held - at, data.length);
        if (size(own) + data.length - known > TOKEN_BYTES) {
            throw full();
        }
        Files.write(part, Arrays.copyOfRange(data, known, data.length), StandardOpenOption.CREATE, StandardOpenOption.APPEND, LinkOption.NOFOLLOW_LINKS);
        if (Files.size(part) < bytes) {
            return List.of();
        }
        if (Files.size(part) != bytes || !EditorSnapshot.digest(part).equals(sha256)) {
            Files.delete(part);
            throw behind("The content of " + sha256 + " has another SHA-256.", 0);
        }
        Files.move(part, own.resolve(sha256), StandardCopyOption.REPLACE_EXISTING);
        return List.of(sha256);
    }

    /** The complete content of that hash, kept for another while. */
    synchronized Optional<Path> find(String tokenId, String sha256) {
        Path file = folder.resolve(tokenId).resolve(sha256);
        if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) {
            return Optional.empty();
        }
        used.put(tokenId, clock.instant());
        return Optional.of(file);
    }

    /** Deletes contents that were written into a pack. */
    synchronized void applied(String tokenId, Iterable<String> hashes) throws IOException {
        for (String sha256 : hashes) {
            Files.deleteIfExists(folder.resolve(tokenId).resolve(sha256));
        }
    }

    synchronized void ended(String tokenId) throws IOException {
        used.remove(tokenId);
        AtomicDirectoryPublisher.deleteTree(folder.resolve(tokenId));
    }

    synchronized void sweep() throws IOException {
        Instant old = clock.instant().minus(KEEP);
        for (String tokenId : used.entrySet().stream().filter(each -> each.getValue().isBefore(old)).map(Map.Entry::getKey).toList()) {
            ended(tokenId);
        }
    }

    synchronized void clear() throws IOException {
        used.clear();
        AtomicDirectoryPublisher.deleteTree(folder);
    }

    private static long size(Path own) throws IOException {
        long bytes = 0;
        try (Stream<Path> files = Files.list(own)) {
            for (Path file : files.toList()) {
                bytes += Files.size(file);
            }
        }
        return bytes;
    }

    private static byte[] bytes(JsonObject body, String field) throws EditorError {
        JsonElement value = body.get(field);
        if (value != null && value.isJsonPrimitive() && value.getAsJsonPrimitive().isString()) {
            try {
                byte[] bytes = Base64.getDecoder().decode(value.getAsString());
                if (bytes.length > EditorParts.PIECE) {
                    throw new EditorError(EditorError.Code.TOO_LARGE, field + " takes at most 704 KiB.");
                }
                return bytes;
            } catch (IllegalArgumentException malformed) {
                // Falls through to the refusal.
            }
        }
        throw invalid(field + " is not Base64.");
    }

    private static long number(JsonObject body, String field) throws EditorError {
        JsonElement value = body.get(field);
        if (value == null || !value.isJsonPrimitive() || !value.getAsJsonPrimitive().isNumber() || !value.getAsString().matches("[0-9]{1,10}")) {
            throw invalid(field + " is not a number of bytes.");
        }
        return value.getAsLong();
    }

    private static EditorError full() {
        return new EditorError(EditorError.Code.TOO_LARGE, "The uploads of this pairing take more than 64 MiB.");
    }

    private static EditorError behind(String message, long held) {
        JsonObject extra = new JsonObject();
        extra.addProperty("at", held);
        return new EditorError(EditorError.Code.INVALID_REQUEST, message, -1, extra);
    }

    private static EditorError invalid(String message) {
        return new EditorError(EditorError.Code.INVALID_REQUEST, message);
    }
}
