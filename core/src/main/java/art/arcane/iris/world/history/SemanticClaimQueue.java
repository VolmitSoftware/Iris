package art.arcane.iris.world.history;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.locks.LockSupport;
import art.arcane.iris.generation.locator.ChunkGenerationSemantics;

/**
 * Queues the semantic claims of concurrent generation stages so one writer persists them in batches under the history
 * lock while the other claimants park until their claim settles.
 */
final class SemanticClaimQueue {
    private static final int MAXIMUM_SEMANTIC_BATCH = 32;
    private static final int MAXIMUM_PENDING_SEMANTIC_CLAIMS = 128;
    private static final long SEMANTIC_CLAIM_PARK_NANOS = 10_000_000L;

    private final GenerationSemanticIndex semantics;
    private final ClaimValidation validation;
    private final HistoryLock historyLock;
    private final ArrayBlockingQueue<PendingSemanticClaim> pendingSemanticClaims =
            new ArrayBlockingQueue<>(MAXIMUM_PENDING_SEMANTIC_CLAIMS);
    private final AtomicBoolean semanticWriter = new AtomicBoolean();

    SemanticClaimQueue(GenerationSemanticIndex semantics, ClaimValidation validation, HistoryLock historyLock) {
        this.semantics = Objects.requireNonNull(semantics, "semantics");
        this.validation = Objects.requireNonNull(validation, "validation");
        this.historyLock = Objects.requireNonNull(historyLock, "historyLock");
    }

    boolean claim(GenerationHistory.GenerationStage stage, ChunkGenerationSemantics update) throws IOException {
        PendingSemanticClaim pending = new PendingSemanticClaim(
                Objects.requireNonNull(stage, "generation stage"),
                Objects.requireNonNull(update, "update"));
        while (!pendingSemanticClaims.offer(pending)) {
            historyLock.holding(this::persistPendingSemanticClaims);
        }
        while (!pending.settled) {
            if (!semanticWriter.compareAndSet(false, true)) {
                LockSupport.parkNanos(pending, SEMANTIC_CLAIM_PARK_NANOS);
                continue;
            }
            try {
                historyLock.holding(() -> {
                    while (!pending.claim.completed) {
                        persistPendingSemanticClaims();
                    }
                });
            } finally {
                semanticWriter.set(false);
                PendingSemanticClaim next = pendingSemanticClaims.peek();
                if (next != null) {
                    LockSupport.unpark(next.owner);
                }
            }
        }
        return pending.claim.result();
    }

    int queuedClaims() {
        return pendingSemanticClaims.size();
    }

    int remainingCapacity() {
        return pendingSemanticClaims.remainingCapacity();
    }

    private void persistPendingSemanticClaims() {
        List<PendingSemanticClaim> batch = new ArrayList<>(MAXIMUM_SEMANTIC_BATCH);
        List<GenerationSemanticIndex.Claim> claims = new ArrayList<>(MAXIMUM_SEMANTIC_BATCH);
        PendingSemanticClaim current = null;
        try {
            for (int count = 0; count < MAXIMUM_SEMANTIC_BATCH; count++) {
                current = pendingSemanticClaims.poll();
                if (current == null) {
                    break;
                }
                batch.add(current);
                try {
                    validation.validate(current.stage, current.claim.update);
                    claims.add(current.claim);
                } catch (RuntimeException failure) {
                    current.claim.fail(failure);
                }
                current = null;
            }
            semantics.claimAndPersistBatch(claims);
        } catch (RuntimeException | Error failure) {
            boolean reported = false;
            if (current != null) {
                reported = current.claim.fail(failure);
            }
            for (PendingSemanticClaim pending : batch) {
                reported |= pending.claim.fail(failure);
            }
            while ((current = pendingSemanticClaims.poll()) != null) {
                reported |= current.claim.fail(failure);
                current.settle();
            }
            if (!reported) {
                throw failure;
            }
        } finally {
            for (PendingSemanticClaim pending : batch) {
                pending.settle();
            }
        }
    }

    @FunctionalInterface
    interface ClaimValidation {
        void validate(GenerationHistory.GenerationStage stage, ChunkGenerationSemantics update);
    }

    private static final class PendingSemanticClaim {
        private final GenerationHistory.GenerationStage stage;
        private final GenerationSemanticIndex.Claim claim;
        private final Thread owner = Thread.currentThread();
        private volatile boolean settled;

        private PendingSemanticClaim(GenerationHistory.GenerationStage stage, ChunkGenerationSemantics update) {
            this.stage = stage;
            this.claim = new GenerationSemanticIndex.Claim(update);
        }

        private void settle() {
            if (!claim.completed || settled) {
                return;
            }
            settled = true;
            LockSupport.unpark(owner);
        }
    }
}
