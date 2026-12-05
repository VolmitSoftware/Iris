package art.arcane.iris.world.history;

import java.io.IOException;

/**
 * Cross-checks between the manifest, chunk ownership, recorded semantics and transition snapshots. Ownership outside
 * the active boundary is only legal while a cutover is pending, and then only for the outgoing activation.
 */
final class HistoryConsistency {
    private HistoryConsistency() {
    }

    static GenerationActivation requireActivation(GenerationHistoryStore store, long activationId) {
        return store.activation(activationId).orElseThrow(() -> new IllegalStateException(
                "Generation ownership references missing activation " + activationId + "."
        ));
    }

    static void requireInitialAdoptionState(GenerationManifest manifest, GenerationEpoch expectedEpoch) throws IOException {
        if (manifest.epochs().size() != 1
                || manifest.activations().size() != 1
                || manifest.pendingActivation().isPresent()
                || !manifest.activeEpoch().equals(expectedEpoch)) {
            throw new IOException("Legacy pack adoption does not match the initialized generation history.");
        }
    }

    static GenerationEpoch requireEpoch(GenerationHistoryStore store, String epochId) {
        return store.epoch(epochId).orElseThrow(() -> new IllegalStateException(
                "Generation activation references missing epoch " + epochId + "."
        ));
    }

    static GenerationActivation resolveActivation(
            GenerationHistoryStore store,
            ChunkGenerationOwnership ownership,
            int chunkX,
            int chunkZ
    ) {
        long activationId = ownership.resolve(chunkX, chunkZ, store.activeActivation().activationId());
        return requireActivation(store, activationId);
    }

    static void requireTransitionSnapshotIdentities(
            GenerationActivation activation,
            GenerationBoundary boundary,
            TerrainBoundarySignatureStore.Snapshot terrainSnapshot
    ) throws IOException {
        GenerationTransition transition = activation.transition();
        if (transition == null || !transition.isComplete()) {
            throw new IOException("Generation activation " + activation.activationId()
                    + " has an incomplete transition recipe.");
        }
        if (!transition.boundaryIdentity().equals(boundary.identity())) {
            throw new IOException("Generation boundary identity does not match activation "
                    + activation.activationId() + ".");
        }
        if (!transition.terrainSignatureIdentity().equals(terrainSnapshot.identity())) {
            throw new IOException("Terrain signature identity does not match activation "
                    + activation.activationId() + ".");
        }
    }

    static void requireSupportedPackFingerprints(GenerationManifest manifest) throws IOException {
        for (GenerationEpoch epoch : manifest.epochs()) {
            GenerationPackFingerprint.requireSupported(epoch.packFingerprintVersion());
        }
    }

    /**
     * Every assignment must name a published activation, and the assignments must cover exactly the historical
     * chunks of the active boundary, which is null for the initial activation.
     */
    static void requireOwnershipMatchesBoundary(
            GenerationHistoryStore store,
            ChunkGenerationOwnership ownership,
            GenerationBoundary activeBoundary
    ) throws IOException {
        long activeActivationId = store.activeActivation().activationId();
        boolean pendingCutover = store.pendingActivation().isPresent();
        int[] assignedCount = new int[1];
        ownership.forEachAssignment((chunkX, chunkZ, activationId) -> {
            assignedCount[0] = Math.addExact(assignedCount[0], 1);
            requirePublishedActivation(store, activeActivationId, chunkX, chunkZ, activationId);
            if (activeBoundary != null && activeBoundary.isHistoricalChunk(chunkX, chunkZ)) {
                return;
            }
            requireOutgoingClaim(pendingCutover, activeActivationId, chunkX, chunkZ, activationId);
        });

        int expectedCount = activeBoundary == null ? 0 : activeBoundary.historicalChunkCount();
        if (!pendingCutover && assignedCount[0] != expectedCount) {
            throw new IOException("Generation ownership coverage mismatch: expected "
                    + expectedCount + " historical chunks but found " + assignedCount[0] + ".");
        }
        if (activeBoundary == null) {
            return;
        }
        activeBoundary.forEachHistoricalChunk((chunkX, chunkZ) -> {
            if (!ownership.isExplicitlyAssigned(chunkX, chunkZ)) {
                throw new IOException("Generation ownership is missing historical chunk "
                        + chunkX + "," + chunkZ + ".");
            }
        });
    }

    static void requireSemanticsMatchOwnership(
            GenerationSemanticIndex semantics,
            GenerationHistoryStore store,
            ChunkGenerationOwnership ownership
    ) throws IOException {
        semantics.forEachRecord(record -> {
            if (store.activation(record.activationId()).isEmpty()) {
                throw new IOException("Chunk " + record.chunkX() + "," + record.chunkZ()
                        + " records semantics for missing generation activation "
                        + record.activationId() + ".");
            }
            GenerationActivation expected = resolveActivation(store, ownership, record.chunkX(), record.chunkZ());
            if (record.activationId() != expected.activationId()) {
                throw new IOException("Chunk " + record.chunkX() + "," + record.chunkZ()
                        + " records semantics for activation " + record.activationId()
                        + " but ownership resolves activation " + expected.activationId() + ".");
            }
        });
    }

    static void requireExplicitOwnership(ChunkGenerationOwnership ownership, WorldChunkInventory inventory)
            throws IOException {
        boolean[] missing = new boolean[1];
        long[] firstMissing = new long[1];
        inventory.forEach((chunkX, chunkZ) -> {
            if (!missing[0] && !ownership.isExplicitlyAssigned(chunkX, chunkZ)) {
                missing[0] = true;
                firstMissing[0] = ChunkGenerationOwnership.packChunk(chunkX, chunkZ);
            }
        });
        if (!missing[0]) {
            return;
        }
        long first = firstMissing[0];
        throw new IOException("Generated chunk " + ChunkGenerationOwnership.chunkX(first)
                + "," + ChunkGenerationOwnership.chunkZ(first)
                + " was not durably assigned before generation activation promotion.");
    }

    private static void requirePublishedActivation(
            GenerationHistoryStore store,
            long activeActivationId,
            int chunkX,
            int chunkZ,
            long activationId
    ) throws IOException {
        if (store.activation(activationId).isEmpty()) {
            throw new IOException("Chunk " + chunkX + "," + chunkZ
                    + " references missing generation activation " + activationId + ".");
        }
        if (activationId > activeActivationId) {
            throw new IOException("Chunk " + chunkX + "," + chunkZ
                    + " references unpublished generation activation " + activationId + ".");
        }
    }

    private static void requireOutgoingClaim(
            boolean pendingCutover,
            long activeActivationId,
            int chunkX,
            int chunkZ,
            long activationId
    ) throws IOException {
        if (!pendingCutover) {
            throw new IOException("Generation ownership contains chunk " + chunkX + "," + chunkZ
                    + " outside the active immutable boundary.");
        }
        if (activationId != activeActivationId) {
            throw new IOException("Pending generation cutover contains an invalid outgoing claim for chunk "
                    + chunkX + "," + chunkZ + ": expected activation "
                    + activeActivationId + " but found " + activationId + ".");
        }
    }
}
