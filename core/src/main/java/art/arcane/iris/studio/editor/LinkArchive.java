package art.arcane.iris.studio.editor;

import com.google.gson.JsonObject;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.time.LocalDateTime;
import java.util.Base64;
import java.util.HashSet;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/** A ZIP for Iris Studio within the limits of the link. The same files in the same order give the same bytes. */
final class LinkArchive implements AutoCloseable {
    static final long MAX_SOURCE = 256L << 20;
    static final int MAX_ARCHIVE = 48 << 20;
    static final int MAX_FILES = 65_535;
    private static final LocalDateTime TIME = LocalDateTime.of(1980, 1, 1, 0, 0);

    static final class TooLarge extends IOException {
        TooLarge() {
            super("The files are too large for the Studio link.");
        }
    }

    private final ByteArrayOutputStream bytes = new ByteArrayOutputStream();
    private final ZipOutputStream zip = new ZipOutputStream(bytes);
    private final Set<String> paths = new HashSet<>();
    private long left = MAX_SOURCE;

    void put(String path, byte[] file) throws IOException {
        put(path, new ByteArrayInputStream(file), file.length);
    }

    /** Fails when {@code file} does not have exactly {@code size} bytes. */
    void put(String path, InputStream file, long size) throws IOException {
        if (!isPath(path) || !paths.add(path)) {
            throw new IOException("Unusable archive path");
        }
        if (size > left || paths.size() > MAX_FILES) {
            throw new TooLarge();
        }
        left -= size;
        ZipEntry entry = new ZipEntry(path);
        entry.setTimeLocal(TIME);
        zip.putNextEntry(entry);
        long remaining = size;
        byte[] buffer = new byte[16384];
        for (int read; (read = file.read(buffer)) >= 0; ) {
            if ((remaining -= read) < 0) {
                throw new IOException("A file changed while it was read.");
            }
            zip.write(buffer, 0, read);
            if (bytes.size() > MAX_ARCHIVE) {
                throw new TooLarge();
            }
        }
        if (remaining != 0) {
            throw new IOException("A file changed while it was read.");
        }
        zip.closeEntry();
    }

    byte[] finish() throws IOException {
        zip.close();
        if (bytes.size() > MAX_ARCHIVE) {
            throw new TooLarge();
        }
        return bytes.toByteArray();
    }

    @Override public void close() throws IOException {
        zip.close();
    }

    /** The answer that carries {@code archive}. Studio checks the digest before it reads the ZIP. */
    static JsonObject answer(String id, byte[] archive) {
        JsonObject answer = new JsonObject();
        answer.addProperty("id", id);
        answer.addProperty("sha256", EditorSnapshot.digest(archive));
        answer.addProperty("archive", Base64.getEncoder().encodeToString(archive));
        return answer;
    }

    private static boolean isPath(String path) {
        if (path.isEmpty() || path.length() > 1024 || path.chars().anyMatch(each -> each < ' ' || each == '\\' || each == ':')) {
            return false;
        }
        for (String segment : path.split("/", -1)) {
            if (segment.isEmpty() || segment.equals(".") || segment.equals("..")) {
                return false;
            }
        }
        return true;
    }
}
