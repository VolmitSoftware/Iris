package art.arcane.iris.generation.transition;

import java.util.Objects;

/**
 * Identifies one transition between a historical epoch and the epoch that generates new terrain beside it.
 */
public record TransitionSpecification(
        long activationId,
        String oldEpochId,
        String newEpochId,
        int algorithmVersion,
        int widthBlocks,
        String boundaryIdentity,
        String terrainSignatureIdentity
) {
    public TransitionSpecification {
        if (activationId <= 0L) {
            throw new IllegalArgumentException("Activation ID must be positive");
        }
        oldEpochId = requireIdentifier(oldEpochId, "Old epoch ID");
        newEpochId = requireIdentifier(newEpochId, "New epoch ID");
        boundaryIdentity = requireIdentifier(boundaryIdentity, "Boundary identity");
        terrainSignatureIdentity = requireIdentifier(
                terrainSignatureIdentity,
                "Terrain signature identity"
        );
        if (oldEpochId.equals(newEpochId)) {
            throw new IllegalArgumentException("Transition epoch IDs must differ");
        }
        if (widthBlocks < 0) {
            throw new IllegalArgumentException("Transition width cannot be negative");
        }
        if (algorithmVersion < 1) {
            throw new IllegalArgumentException("Transition algorithm version must be positive");
        }
    }

    private static String requireIdentifier(String identifier, String label) {
        String requiredIdentifier = Objects.requireNonNull(identifier, label);
        if (requiredIdentifier.isBlank()) {
            throw new IllegalArgumentException(label + " cannot be blank");
        }
        return requiredIdentifier;
    }
}
