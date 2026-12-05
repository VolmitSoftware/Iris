package art.arcane.iris.world.history;

import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.util.Locale;
import java.util.Objects;

/** A catalog's body: reads end at its declared length, and a file shorter than that is truncated, not short. */
final class BoundedCatalogInput extends InputStream {
    private final InputStream input;
    private final String truncationMessage;
    private long remaining;

    BoundedCatalogInput(InputStream input, long remaining, String subject) {
        this.input = input;
        this.remaining = remaining;
        this.truncationMessage = "Unexpected end of bounded " + subject.toLowerCase(Locale.ROOT) + " input";
    }

    @Override
    public int read() throws IOException {
        if (remaining == 0L) {
            return -1;
        }
        int value = input.read();
        if (value < 0) {
            throw new EOFException(truncationMessage);
        }
        remaining--;
        return value;
    }

    @Override
    public int read(byte[] buffer, int offset, int length) throws IOException {
        Objects.checkFromIndexSize(offset, length, buffer.length);
        if (remaining == 0L) {
            return -1;
        }
        int read = input.read(buffer, offset, (int) Math.min(length, remaining));
        if (read < 0) {
            throw new EOFException(truncationMessage);
        }
        remaining -= read;
        return read;
    }

    @Override
    public void close() throws IOException {
        input.close();
    }

    long remaining() {
        return remaining;
    }
}
