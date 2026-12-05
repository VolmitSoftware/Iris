package art.arcane.iris.studio.jigsaw;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/** Which of a bay's chunks have generated, received the bay's blocks and been verified, or why the bay failed. */
final class JigsawStudioBayPopulation {
    private final Set<Long> requiredChunks;
    private final Set<Long> generatedChunks = ConcurrentHashMap.newKeySet();
    private final Set<Long> appliedChunks = ConcurrentHashMap.newKeySet();
    private final Set<Long> hydratedChunks = ConcurrentHashMap.newKeySet();
    private volatile String failure;

    JigsawStudioBayPopulation(Set<Long> requiredChunks, String failure) {
        this.requiredChunks = Set.copyOf(requiredChunks);
        this.failure = failure == null ? "" : failure;
    }

    boolean markGenerated(long chunk) {
        if (!requiredChunks.contains(chunk)) {
            return false;
        }
        generatedChunks.add(chunk);
        return !hydratedChunks.contains(chunk) && failure.isEmpty();
    }

    boolean needsApplication(long chunk) {
        return failure.isEmpty()
                && requiredChunks.contains(chunk)
                && generatedChunks.contains(chunk)
                && !appliedChunks.contains(chunk);
    }

    boolean needsVerification(long chunk) {
        return failure.isEmpty()
                && requiredChunks.contains(chunk)
                && generatedChunks.contains(chunk)
                && appliedChunks.contains(chunk)
                && !hydratedChunks.contains(chunk);
    }

    void markApplied(long chunk) {
        if (requiredChunks.contains(chunk)) {
            appliedChunks.add(chunk);
        }
    }

    void markHydrated(long chunk) {
        if (requiredChunks.contains(chunk)) {
            hydratedChunks.add(chunk);
        }
    }

    void markFullyReady() {
        generatedChunks.addAll(requiredChunks);
        appliedChunks.addAll(requiredChunks);
        hydratedChunks.addAll(requiredChunks);
    }

    synchronized boolean fail(String reason) {
        if (!failure.isEmpty()) {
            return false;
        }
        failure = reason == null || reason.isBlank() ? "unknown hydration failure" : reason;
        return true;
    }

    JigsawStudioBayReadiness readiness() {
        boolean ready = failure.isEmpty()
                && !requiredChunks.isEmpty()
                && generatedChunks.containsAll(requiredChunks)
                && hydratedChunks.containsAll(requiredChunks);
        return new JigsawStudioBayReadiness(
                ready,
                failure,
                requiredChunks.size(),
                generatedChunks.size(),
                hydratedChunks.size());
    }
}
