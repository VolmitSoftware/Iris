package art.arcane.iris.world.history;

import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import art.arcane.iris.generation.transition.TransitionSpecification;

/**
 * Loads the transition boundary, terrain signatures and generation plan of an activation and keeps the most recent
 * ones. Not thread-safe: the generation history calls it under its lock.
 */
final class ActivationTransitions {
    private static final int MAXIMUM_CACHED_BOUNDARIES = 4;
    private static final int MAXIMUM_CACHED_TERRAIN_SIGNATURES = 4;
    private static final int MAXIMUM_CACHED_TRANSITION_PLANS = 4;

    private final GenerationHistoryStore store;
    private final GenerationBoundaryStore boundaries;
    private final TerrainBoundarySignatureStore terrainSignatureStore;
    private final Map<Long, GenerationBoundary> boundaryCache = boundedCache(MAXIMUM_CACHED_BOUNDARIES);
    private final Map<Long, TerrainBoundarySignatureStore.Snapshot> terrainSignatureCache =
            boundedCache(MAXIMUM_CACHED_TERRAIN_SIGNATURES);
    private final Map<Long, TransitionGenerationPlan> transitionPlanCache = boundedCache(MAXIMUM_CACHED_TRANSITION_PLANS);

    ActivationTransitions(
            GenerationHistoryStore store,
            GenerationBoundaryStore boundaries,
            TerrainBoundarySignatureStore terrainSignatureStore
    ) {
        this.store = Objects.requireNonNull(store, "store");
        this.boundaries = Objects.requireNonNull(boundaries, "boundaries");
        this.terrainSignatureStore = Objects.requireNonNull(terrainSignatureStore, "terrainSignatureStore");
    }

    GenerationBoundary boundary(long activationId) throws IOException {
        GenerationActivation activation = requireActivation(activationId);
        if (activation.parentActivationId() == null) {
            throw new IllegalArgumentException("The initial generation activation has no transition boundary.");
        }
        GenerationBoundary cached = boundaryCache.get(activationId);
        if (cached != null) {
            return cached;
        }
        GenerationBoundary loaded = boundaries.load(activationId);
        boundaryCache.put(activationId, loaded);
        return loaded;
    }

    TerrainBoundarySignatureStore.Snapshot terrainSignatures(
            long activationId
    ) throws IOException {
        GenerationActivation activation = requireActivation(activationId);
        if (activation.isInitial()) {
            throw new IllegalArgumentException("The initial generation activation has no terrain signatures.");
        }
        TerrainBoundarySignatureStore.Snapshot snapshot = terrainSignatureCache.get(activationId);
        if (snapshot == null) {
            snapshot = terrainSignatureStore.load(activationId);
            terrainSignatureCache.put(activationId, snapshot);
        }
        HistoryConsistency.requireTransitionSnapshotIdentities(activation, boundary(activationId), snapshot);
        return snapshot;
    }

    TransitionGenerationPlan transitionPlan(long activationId) throws IOException {
        TransitionGenerationPlan cached = transitionPlanCache.get(activationId);
        if (cached != null) {
            return cached;
        }
        GenerationActivation activation = requireActivation(activationId);
        if (activation.isInitial()) {
            throw new IllegalArgumentException("The initial generation activation has no transition plan.");
        }
        GenerationTransition transition = Objects.requireNonNull(
                activation.transition(),
                "activation transition"
        );
        if (!transition.isComplete()) {
            throw new IllegalStateException("Generation transition is not complete for activation "
                    + activationId + ".");
        }
        GenerationActivation parent = requireActivation(activation.parentActivationId());
        GenerationBoundary boundary = boundary(activationId);
        TerrainBoundarySignatureStore.Snapshot terrainSnapshot = terrainSignatures(activationId);
        HistoryConsistency.requireTransitionSnapshotIdentities(activation, boundary, terrainSnapshot);
        TransitionGenerationPlan plan = new TransitionGenerationPlan(
                new TransitionSpecification(
                        activation.activationId(),
                        requireEpoch(parent.epochId()).epochId(),
                        requireEpoch(activation.epochId()).epochId(),
                        transition.algorithmVersion(),
                        transition.widthBlocks(),
                        transition.boundaryIdentity(),
                        transition.terrainSignatureIdentity()
                ),
                boundary,
                terrainSnapshot
        );
        transitionPlanCache.put(activationId, plan);
        return plan;
    }

    private GenerationActivation requireActivation(long activationId) {
        return HistoryConsistency.requireActivation(store, activationId);
    }

    private GenerationEpoch requireEpoch(String epochId) {
        return HistoryConsistency.requireEpoch(store, epochId);
    }

    private static <K, V> Map<K, V> boundedCache(int maximumSize) {
        return new LinkedHashMap<>(maximumSize, 0.75F, true) {
            @Override
            protected boolean removeEldestEntry(Map.Entry<K, V> eldest) {
                return size() > maximumSize;
            }
        };
    }
}
