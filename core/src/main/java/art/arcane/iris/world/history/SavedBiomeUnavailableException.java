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

    public static SavedBiomeUnavailableException pendingRead(String message) {
        return new PendingRead(message);
    }

    public boolean isLoading() {
        return loading;
    }

    // Spawn checks hit pending chunks every tick on the server thread; capturing a stack per attempt dominated their cost.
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
