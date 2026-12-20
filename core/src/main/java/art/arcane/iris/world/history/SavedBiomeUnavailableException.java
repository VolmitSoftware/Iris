package art.arcane.iris.world.history;

public sealed class SavedBiomeUnavailableException extends IllegalStateException {
    private final boolean loading;

    public SavedBiomeUnavailableException(String message, boolean loading) {
        super(message);
        this.loading = loading;
    }

    public SavedBiomeUnavailableException(String message, Throwable cause) {
        super(message, cause);
        loading = false;
    }

    static SavedBiomeUnavailableException pendingRead(String message) {
        return new PendingRead(message);
    }

    public boolean isLoading() {
        return loading;
    }

    // A pending read is expected during repeated spawn checks. Other failures retain their stack.
    private static final class PendingRead extends SavedBiomeUnavailableException {
        private PendingRead(String message) {
            super(message, true);
        }

        @Override
        public synchronized Throwable fillInStackTrace() {
            return this;
        }
    }
}
