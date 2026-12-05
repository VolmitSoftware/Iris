package art.arcane.iris.world.lifecycle;

import art.arcane.iris.world.lifecycle.IrisWorldRemovalService.RemovalStatus;

import java.nio.file.Path;
import java.util.Objects;
import java.util.concurrent.CompletionException;

final class RemovalFailure extends CompletionException {
    private final RemovalStatus status;
    private final Path quarantineDirectory;

    RemovalFailure(RemovalStatus status, Throwable cause) {
        this(status, cause, null);
    }

    RemovalFailure(RemovalStatus status, Throwable cause, Path quarantineDirectory) {
        super(Objects.requireNonNull(cause, "cause"));
        this.status = Objects.requireNonNull(status, "status");
        this.quarantineDirectory = quarantineDirectory;
    }

    RemovalStatus status() {
        return status;
    }

    Path quarantineDirectory() {
        return quarantineDirectory;
    }
}
