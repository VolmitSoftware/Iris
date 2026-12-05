package art.arcane.iris.studio;

import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

/** Studios that an owner-controlled session holds open, which a plain close must not tear down. */
public interface StudioCloseGuard {
    /** Why the studio of this project may not be closed directly; empty when it may. */
    Optional<String> closeRefusal(String projectName);

    /**
     * Completes once the owner's session holding this project has closed so an ordinary studio can replace it;
     * empty when no session holds the project.
     */
    Optional<CompletableFuture<Void>> awaitReplacementClose(String projectName, UUID ownerId);
}
