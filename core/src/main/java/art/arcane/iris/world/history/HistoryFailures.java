package art.arcane.iris.world.history;

import java.io.IOException;

final class HistoryFailures {
    private HistoryFailures() {
    }

    /** Rethrows an unchecked failure as it is and returns a checked one as an IOException for the caller to throw. */
    static IOException propagate(Throwable failure, String message) {
        if (failure instanceof IOException ioFailure) {
            return ioFailure;
        }
        if (failure instanceof RuntimeException runtimeFailure) {
            throw runtimeFailure;
        }
        if (failure instanceof Error error) {
            throw error;
        }
        return new IOException(message, failure);
    }
}
