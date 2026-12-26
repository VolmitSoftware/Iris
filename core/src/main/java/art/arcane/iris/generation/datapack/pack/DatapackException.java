package art.arcane.iris.generation.datapack.pack;

/** A pack that cannot be read. The message names the file. */
public final class DatapackException extends RuntimeException {
    private static final long serialVersionUID = 1L;

    public DatapackException(String message) {
        super(message);
    }

    public DatapackException(String message, Throwable cause) {
        super(message, cause);
    }
}
