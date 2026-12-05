package art.arcane.iris.pack.loading;

import com.google.gson.JsonParseException;

/** A pack names an engine stream that does not exist. */
public final class UnknownStreamException extends JsonParseException {
    public UnknownStreamException(String message) {
        super(message);
    }
}
