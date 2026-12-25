package art.arcane.iris.studio.editor;

import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.function.Supplier;

/** The studio worlds that are open on this server. */
@FunctionalInterface
public interface OpenStudios {
    List<Studio> list();

    /** {@code hotload} takes over the files of {@code pack} and fails with the reason when it cannot. */
    record Studio(Path pack, Supplier<CompletableFuture<Void>> hotload) {
    }
}
