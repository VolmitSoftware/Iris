package art.arcane.iris.studio.jigsaw;

import art.arcane.iris.studio.StudioCloseGuard;

import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

/** Keeps an owner's Jigsaw Studio open until its owner closes it or replaces it with an ordinary studio. */
public final class JigsawStudioCloseGuard implements StudioCloseGuard {
    @Override
    public Optional<String> closeRefusal(String projectName) {
        JigsawStudioActivation.Request request = JigsawStudioActivation.getRequest(projectName);
        if (request == null) {
            return Optional.empty();
        }
        return Optional.ofNullable(JigsawStudioService.get().closeProtectionFailure(request.requestId()));
    }

    @Override
    public Optional<CompletableFuture<Void>> awaitReplacementClose(String projectName, UUID ownerId) {
        JigsawStudioActivation.Request request = JigsawStudioActivation.getRequest(projectName);
        if (request == null) {
            return Optional.empty();
        }
        return Optional.of(JigsawStudioService.get().awaitCloseForReplacement(request.requestId(), ownerId));
    }
}
