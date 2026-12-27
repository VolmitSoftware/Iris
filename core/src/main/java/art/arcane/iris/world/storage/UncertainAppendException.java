package art.arcane.iris.world.storage;

import java.io.IOException;
import java.nio.file.Path;

/** An append failed and the file could not be cut back to what it held before. */
public final class UncertainAppendException extends IOException {
    UncertainAppendException(Path file, IOException cause) {
        super("Could not confirm an append or its rollback: " + file, cause);
    }
}
