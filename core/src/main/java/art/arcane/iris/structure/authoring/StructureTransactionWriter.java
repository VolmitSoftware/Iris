/*
 * Iris is a World Generator for Minecraft Bukkit Servers
 * Copyright (c) 2022 Arcane Arts (Volmit Software)
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */

package art.arcane.iris.structure.authoring;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.locks.ReentrantLock;

/**
 * Writes, claims and removes owned structures in a pack as crash-safe transactions. Every operation holds the
 * pack's in-process lock and its file lock, and first recovers whatever an interrupted process left behind.
 */
public final class StructureTransactionWriter {
    private static final LockedRemovalValidator NO_REMOVAL_VALIDATION = () -> {
    };
    private static final ConcurrentMap<Path, ReentrantLock> ROOT_LOCKS = new ConcurrentHashMap<>();

    private final Path packRoot;
    private final StructureFileOperations files;
    private final ReentrantLock rootLock;
    private final StructurePackPaths paths;
    private final StructureTransactionFiles transactions;
    private final StructureReadSetVerifier readSets;
    private final StructureWritePlanner planner;
    private final StructureRemovalPlanner removals;
    private final StructureRecoveryClaims claims;
    private final StructureTransactionRecovery recovery;
    private final StructureWriteCommit commits;

    public StructureTransactionWriter(Path packRoot) {
        this(packRoot, new NioStructureFileOperations());
    }

    StructureTransactionWriter(Path packRoot, StructureFileOperations files) {
        this.packRoot = StructurePackPaths.canonicalPackRoot(Objects.requireNonNull(packRoot, "packRoot"));
        this.files = Objects.requireNonNull(files, "files");
        rootLock = ROOT_LOCKS.computeIfAbsent(this.packRoot, ignored -> new ReentrantLock());
        paths = new StructurePackPaths(this.packRoot);
        transactions = new StructureTransactionFiles(files, paths);
        readSets = new StructureReadSetVerifier(files, paths);
        planner = new StructureWritePlanner(files, paths);
        removals = new StructureRemovalPlanner(files, paths);
        claims = new StructureRecoveryClaims(files, this.packRoot);
        recovery = new StructureTransactionRecovery(files, paths, transactions, claims);
        commits = new StructureWriteCommit(files, paths, transactions, readSets);
    }

    public Path packRoot() {
        return packRoot;
    }

    public Path ownershipManifestPath(StructureKey key) {
        Objects.requireNonNull(key, "key");
        return paths.resolveTarget(StructureOwnershipManifest.relativePath(key));
    }

    public StructureRecoveryResult recoverIncompleteTransactions() {
        rootLock.lock();
        try (StructureProcessLock ignored = StructureProcessLock.acquire(paths)) {
            return recovery.recoverIncomplete();
        } catch (IOException | RuntimeException e) {
            return new StructureRecoveryResult(
                    0,
                    0,
                    0,
                    List.of(new StructureRecoveryResult.Failure(packRoot, e))
            );
        } finally {
            rootLock.unlock();
        }
    }

    public StructureWriteResult write(StructureResourceBundle bundle, StructureWriteMode mode) {
        return write(bundle, new StructureWriteOptions(mode, false));
    }

    public Optional<StructureSource> ownedSource(StructureKey key) throws IOException {
        Objects.requireNonNull(key, "key");
        rootLock.lock();
        try (StructureProcessLock ignored = StructureProcessLock.acquire(paths)) {
            requireRecovered();
            Path manifestPath = ownershipManifestPath(key);
            if (!files.exists(manifestPath)) {
                return Optional.empty();
            }
            if (!files.isRegularFile(manifestPath)) {
                throw new IOException("Structure ownership manifest is not a regular file: " + manifestPath);
            }
            StructureOwnershipManifest manifest;
            try {
                manifest = StructureOwnershipManifest.fromJson(StructurePackPaths.readState(
                        manifestPath,
                        "Structure ownership manifest"
                ));
            } catch (RuntimeException e) {
                throw new IOException("Invalid structure ownership manifest at " + manifestPath, e);
            }
            if (!manifest.structure().equals(key)) {
                throw new IOException("Structure ownership manifest belongs to " + manifest.structure());
            }
            return Optional.of(manifest.source());
        } finally {
            rootLock.unlock();
        }
    }

    public boolean removeOwned(StructureKey key, StructureSource.Kind sourceKind, StructureKey sourceKey) throws IOException {
        return removeOwned(new OwnedRemoval(
                key,
                sourceKind,
                sourceKey,
                Optional.empty(),
                Optional.empty()));
    }

    public boolean removeManagedDatapackOwned(
            StructureKey key,
            StructureSource.Kind sourceKind,
            StructureKey sourceKey
    ) throws IOException {
        return removeOwned(OwnedRemoval.managedDatapack(key, sourceKind, sourceKey));
    }

    private boolean removeOwned(OwnedRemoval request) throws IOException {
        try (PreparedRemoval removal = prepareOwnedRemovals(List.of(request))) {
            boolean changed = removal.changed();
            removal.markCommitted();
            removal.finishCommit();
            return changed;
        }
    }

    public PreparedRemoval prepareOwnedRemovals(List<OwnedRemoval> removals) throws IOException {
        return prepareOwnedRemovals(removals, NO_REMOVAL_VALIDATION);
    }

    public PreparedRemoval prepareOwnedRemovals(
            List<OwnedRemoval> removals,
            LockedRemovalValidator validator
    ) throws IOException {
        return prepareOwnedRemovals(removals, false, validator);
    }

    public PreparedRemoval prepareMatchingOwnedRemovals(List<OwnedRemoval> removals) throws IOException {
        return prepareOwnedRemovals(removals, true, NO_REMOVAL_VALIDATION);
    }

    /**
     * Backs up every owned target under a prepared journal and returns holding both locks. On failure the backups
     * are restored, the transaction is cleaned up when that worked, and the locks are released.
     */
    private PreparedRemoval prepareOwnedRemovals(
            List<OwnedRemoval> removals,
            boolean skipOwnershipMismatches,
            LockedRemovalValidator validator
    ) throws IOException {
        Objects.requireNonNull(removals, "removals");
        List<OwnedRemoval> requests = List.copyOf(removals);
        LockedRemovalValidator requiredValidator = Objects.requireNonNull(
                validator,
                "locked removal validator");
        rootLock.lock();
        StructureProcessLock processLock = null;
        Path transactionRoot = null;
        LinkedHashMap<Path, Path> backups = new LinkedHashMap<>();
        try {
            processLock = StructureProcessLock.acquire(paths);
            requireRecovered();
            requiredValidator.validate();
            List<StructureTransactionJournal.Target> targets = this.removals.plan(requests, skipOwnershipMismatches);
            if (targets.isEmpty()) {
                return new PreparedRemoval(null, null, backups, processLock, false);
            }

            UUID transactionId = UUID.randomUUID();
            transactionRoot = paths.transactionRoot(transactionId);
            Path backupRoot = transactionRoot.resolve("backup");
            StructureTransactionJournal journal = StructureTransactionJournal.prepared(
                    transactionId,
                    targets
            );
            files.createDirectories(backupRoot);
            transactions.writeJournal(transactionRoot, journal);
            files.forceDirectory(transactionRoot);
            files.forceDirectory(paths.stagingRoot());
            transactions.verifyTargetSnapshot(journal);
            transactions.backupTargets(journal, backupRoot, backups);
            return new PreparedRemoval(transactionRoot, journal, backups, processLock, true);
        } catch (IOException | RuntimeException preparationFailure) {
            Optional<Throwable> rollbackFailure = transactions.rollback(backups, List.of());
            if (rollbackFailure.isPresent()) {
                preparationFailure.addSuppressed(rollbackFailure.get());
            } else if (transactionRoot != null) {
                transactions.cleanupAfterFailure(transactionRoot, preparationFailure);
            }
            if (processLock != null) {
                try {
                    processLock.close();
                } catch (IOException closeFailure) {
                    preparationFailure.addSuppressed(closeFailure);
                }
            }
            rootLock.unlock();
            if (preparationFailure instanceof IOException ioFailure) {
                throw ioFailure;
            }
            throw new IOException("Failed preparing owned structure removal", preparationFailure);
        }
    }

    public record OwnedRemoval(
            StructureKey key,
            StructureSource.Kind sourceKind,
            StructureKey sourceKey,
            Optional<StructureOwnershipManifest.Origin> requiredOrigin,
            Optional<String> expectedManifestHash
    ) {
        public OwnedRemoval {
            Objects.requireNonNull(key, "key");
            Objects.requireNonNull(sourceKind, "sourceKind");
            Objects.requireNonNull(sourceKey, "sourceKey");
            requiredOrigin = Objects.requireNonNull(requiredOrigin, "requiredOrigin");
            expectedManifestHash = Objects.requireNonNull(expectedManifestHash, "expectedManifestHash");
            if (expectedManifestHash.isPresent()
                    && !StructureHash.isSha256(expectedManifestHash.get())) {
                throw new IllegalArgumentException("Expected ownership manifest hash must be SHA-256");
            }
        }

        public static OwnedRemoval managedDatapack(
                StructureKey key,
                StructureSource.Kind sourceKind,
                StructureKey sourceKey
        ) {
            return new OwnedRemoval(
                    key,
                    sourceKind,
                    sourceKey,
                    Optional.of(StructureOwnershipManifest.Origin.MANAGED_DATAPACK),
                    Optional.empty()
            );
        }
    }

    @FunctionalInterface
    public interface LockedRemovalValidator {
        void validate() throws IOException;
    }

    public record PreparedRemovalToken(Path packRoot, UUID transactionId) {
        public PreparedRemovalToken {
            packRoot = StructurePackPaths.canonicalPackRoot(Objects.requireNonNull(packRoot, "packRoot"));
            Objects.requireNonNull(transactionId, "transactionId");
        }
    }

    public record RecoveryOwner(Path transactionRoot, UUID transactionId, UUID claimId) {
        public RecoveryOwner {
            transactionRoot = StructureRecoveryClaims.validateOwnerRoot(Objects.requireNonNull(transactionRoot, "transactionRoot"));
            Objects.requireNonNull(transactionId, "transactionId");
            Objects.requireNonNull(claimId, "claimId");
            if (!transactionId.toString().equals(transactionRoot.getFileName().toString())) {
                throw new IllegalArgumentException("Recovery owner transaction id does not match its directory");
            }
        }
    }

    public boolean verifyRecoveryOwner(
            PreparedRemovalToken token,
            RecoveryOwner owner,
            boolean verifyPreparedState
    ) throws IOException {
        Objects.requireNonNull(token, "token");
        Objects.requireNonNull(owner, "owner");
        if (!packRoot.equals(token.packRoot())) {
            throw new IOException("Prepared removal token belongs to a different pack root");
        }
        Path transactionRoot = paths.transactionRoot(token.transactionId());
        if (!files.exists(transactionRoot)) {
            return false;
        }
        claims.verify(transactionRoot, token.transactionId(), owner);
        if (verifyPreparedState) {
            recovery.verifyPreparedRemovalAuthority(transactionRoot, token.transactionId());
        }
        return true;
    }

    public void resolvePreparedRemoval(PreparedRemovalToken token, boolean commit) throws IOException {
        resolvePreparedRemoval(token, null, commit);
    }

    public void resolvePreparedRemoval(
            PreparedRemovalToken token,
            RecoveryOwner owner,
            boolean commit
    ) throws IOException {
        Objects.requireNonNull(token, "token");
        if (!packRoot.equals(token.packRoot())) {
            throw new IOException("Prepared removal token belongs to a different pack root");
        }
        rootLock.lock();
        try (StructureProcessLock ignored = StructureProcessLock.acquire(paths)) {
            Path transactionRoot = paths.transactionRoot(token.transactionId());
            if (!files.exists(transactionRoot)) {
                return;
            }
            if (owner != null) {
                claims.verify(transactionRoot, token.transactionId(), owner);
            }
            StructureTransactionJournal journal = recovery.readPreparedRemovalJournal(transactionRoot);
            if (!journal.transactionId().equals(token.transactionId())) {
                throw new IOException("Prepared removal journal id does not match " + token.transactionId());
            }
            if (commit) {
                recovery.verifyCommittedTransaction(journal);
            } else {
                recovery.restorePreparedTransaction(transactionRoot, journal);
            }
            transactions.cleanupTransaction(transactionRoot);
        } finally {
            rootLock.unlock();
        }
    }

    public final class PreparedRemoval implements AutoCloseable {
        private final Path transactionRoot;
        private final StructureTransactionJournal journal;
        private final LinkedHashMap<Path, Path> backups;
        private final StructureProcessLock processLock;
        private final boolean changed;
        private boolean committed;
        private boolean closed;

        private PreparedRemoval(
                Path transactionRoot,
                StructureTransactionJournal journal,
                LinkedHashMap<Path, Path> backups,
                StructureProcessLock processLock,
                boolean changed
        ) {
            this.transactionRoot = transactionRoot;
            this.journal = journal;
            this.backups = backups;
            this.processLock = processLock;
            this.changed = changed;
        }

        public boolean changed() {
            return changed;
        }

        public Optional<PreparedRemovalToken> recoveryToken() {
            if (transactionRoot == null) {
                return Optional.empty();
            }
            UUID transactionId = UUID.fromString(Objects.requireNonNull(
                    transactionRoot.getFileName(),
                    "prepared removal transaction directory"
            ).toString());
            return Optional.of(new PreparedRemovalToken(packRoot, transactionId));
        }

        public void claimRecoveryOwner(RecoveryOwner owner) throws IOException {
            requireOpen();
            Objects.requireNonNull(owner, "owner");
            if (transactionRoot == null) {
                return;
            }
            claims.write(transactionRoot, owner);
        }

        public void markCommitted() throws IOException {
            requireOpen();
            if (transactionRoot == null) {
                committed = true;
                return;
            }
            boolean committedJournalWritten = false;
            try {
                transactions.writeJournal(transactionRoot, journal.committed());
                committedJournalWritten = true;
                files.forceDirectory(transactionRoot);
                committed = true;
            } catch (IOException | RuntimeException commitFailure) {
                if (committedJournalWritten || transactions.isCommittedJournal(transactionRoot, commitFailure)) {
                    committed = true;
                }
                if (commitFailure instanceof IOException ioFailure) {
                    throw ioFailure;
                }
                throw new IOException("Failed marking owned structure removal committed", commitFailure);
            }
        }

        public void finishCommit() throws IOException {
            requireOpen();
            if (!committed) {
                throw new IllegalStateException("Owned structure removal has not been marked committed");
            }
            IOException failure = null;
            if (transactionRoot != null) {
                try {
                    transactions.cleanupTransaction(transactionRoot);
                } catch (IOException | RuntimeException cleanupFailure) {
                    failure = new IOException("Owned structure removal committed but cleanup remains at "
                            + transactionRoot, cleanupFailure);
                }
            }
            IOException releaseFailure = release();
            if (failure == null) {
                failure = releaseFailure;
            } else if (releaseFailure != null) {
                failure.addSuppressed(releaseFailure);
            }
            if (failure != null) {
                throw failure;
            }
        }

        public void rollback() throws IOException {
            if (closed) {
                return;
            }
            IOException failure = null;
            if (transactionRoot != null) {
                Optional<Throwable> rollbackFailure = transactions.rollback(backups, List.of());
                if (rollbackFailure.isPresent()) {
                    failure = new IOException("Failed restoring prepared owned structure removal at "
                            + transactionRoot, rollbackFailure.get());
                } else {
                    try {
                        transactions.cleanupTransaction(transactionRoot);
                    } catch (IOException | RuntimeException cleanupFailure) {
                        failure = new IOException("Restored owned structure removal but cleanup remains at "
                                + transactionRoot, cleanupFailure);
                    }
                }
            }
            IOException releaseFailure = release();
            if (failure == null) {
                failure = releaseFailure;
            } else if (releaseFailure != null) {
                failure.addSuppressed(releaseFailure);
            }
            if (failure != null) {
                throw failure;
            }
        }

        public void leaveForRecovery() throws IOException {
            if (closed) {
                return;
            }
            IOException releaseFailure = release();
            if (releaseFailure != null) {
                throw releaseFailure;
            }
        }

        @Override
        public void close() throws IOException {
            rollback();
        }

        private void requireOpen() {
            if (closed) {
                throw new IllegalStateException("Owned structure removal transaction is closed");
            }
        }

        private IOException release() {
            IOException failure = null;
            try {
                processLock.close();
            } catch (IOException e) {
                failure = e;
            } finally {
                closed = true;
                rootLock.unlock();
            }
            return failure;
        }
    }

    public StructureWriteResult preview(StructureResourceBundle bundle, StructureWriteMode mode) {
        return write(bundle, StructureWriteOptions.preview(mode));
    }

    public StructureWriteResult claimExisting(
            StructureOwnershipManifest manifest,
            StructureTransactionReadSet readSet
    ) {
        Objects.requireNonNull(manifest, "manifest");
        Objects.requireNonNull(readSet, "readSet");
        for (Map.Entry<String, String> resource : manifest.resourceHashes().entrySet()) {
            String expectedHash = readSet.fileHashes().get(resource.getKey());
            if (!resource.getValue().equals(expectedHash)) {
                throw new IllegalArgumentException(
                        "Claim read set does not pin owned resource " + resource.getKey());
            }
        }
        rootLock.lock();
        try (StructureProcessLock ignored = StructureProcessLock.acquire(paths)) {
            StructureRecoveryResult recovered = recovery.recoverIncomplete();
            if (!recovered.successful()) {
                return StructureWriteResults.claim(
                        StructureWriteResult.Status.FAILED,
                        manifest,
                        List.of(),
                        Optional.of(recovery.failure(recovered))
                );
            }
            List<StructureWriteResult.Conflict> conflicts = claimConflicts(manifest, readSet);
            if (!conflicts.isEmpty()) {
                StructureWriteResult.Status status = conflicts.stream().anyMatch(conflict ->
                        conflict.reason() == StructureWriteResult.ConflictReason.MANIFEST_EXISTS)
                        ? StructureWriteResult.Status.ADD_ONLY_CONFLICT
                        : StructureWriteResult.Status.OWNERSHIP_CONFLICT;
                return StructureWriteResults.claim(status, manifest, conflicts, Optional.empty());
            }
            return commits.commitClaim(manifest, readSet);
        } catch (IOException | RuntimeException exception) {
            return StructureWriteResults.claim(
                    StructureWriteResult.Status.FAILED,
                    manifest,
                    List.of(),
                    Optional.of(exception)
            );
        } finally {
            rootLock.unlock();
        }
    }

    public StructureWriteResult write(StructureResourceBundle bundle, StructureWriteOptions options) {
        return writeVerified(
                bundle,
                options,
                StructureTransactionReadSet.empty(),
                StructureOwnershipManifest.Provenance.created()
        );
    }

    public StructureWriteResult writeManagedDatapack(
            StructureResourceBundle bundle,
            StructureWriteMode mode
    ) {
        Objects.requireNonNull(bundle, "bundle");
        Objects.requireNonNull(mode, "mode");
        if (bundle.source().kind() != StructureSource.Kind.DATAPACK
                && bundle.source().kind() != StructureSource.Kind.VANILLA) {
            throw new IllegalArgumentException("Managed datapack writes require a datapack or vanilla source");
        }
        return writeVerified(
                bundle,
                new StructureWriteOptions(mode, false),
                StructureTransactionReadSet.empty(),
                StructureWritePlanner.managedDatapackProvenance(bundle),
                ExistingProvenancePolicy.INSTALL_MANAGED_DATAPACK
        );
    }

    public StructureWriteResult writeVerified(
            StructureResourceBundle bundle,
            StructureWriteOptions options,
            StructureTransactionReadSet readSet,
            StructureOwnershipManifest.Provenance provenance
    ) {
        return writeVerified(
                bundle,
                options,
                readSet,
                provenance,
                ExistingProvenancePolicy.PRESERVE
        );
    }

    private StructureWriteResult writeVerified(
            StructureResourceBundle bundle,
            StructureWriteOptions options,
            StructureTransactionReadSet readSet,
            StructureOwnershipManifest.Provenance provenance,
            ExistingProvenancePolicy provenancePolicy
    ) {
        Objects.requireNonNull(bundle, "bundle");
        Objects.requireNonNull(options, "options");
        Objects.requireNonNull(readSet, "readSet");
        Objects.requireNonNull(provenance, "provenance");
        Objects.requireNonNull(provenancePolicy, "provenancePolicy");
        rootLock.lock();
        try {
            if (options.dryRun()) {
                return writeLocked(bundle, options, readSet, provenance, provenancePolicy);
            }
            try (StructureProcessLock ignored = StructureProcessLock.acquire(paths)) {
                return writeLocked(bundle, options, readSet, provenance, provenancePolicy);
            }
        } catch (IOException | RuntimeException e) {
            return StructureWriteResults.failed(bundle, e);
        } finally {
            rootLock.unlock();
        }
    }

    private StructureWriteResult writeLocked(
            StructureResourceBundle bundle,
            StructureWriteOptions options,
            StructureTransactionReadSet readSet,
            StructureOwnershipManifest.Provenance provenance,
            ExistingProvenancePolicy provenancePolicy
    )
            throws IOException {
        if (!options.dryRun()) {
            StructureRecoveryResult recovered = recovery.recoverIncomplete();
            if (!recovered.successful()) {
                return StructureWriteResults.failed(bundle, recovery.failure(recovered));
            }
        }
        List<StructureWriteResult.Conflict> readSetConflicts = readSets.verify(readSet);
        if (!readSetConflicts.isEmpty()) {
            return StructureWriteResults.readSetConflict(bundle, readSetConflicts);
        }
        StructureWritePlan plan = planner.plan(bundle, options, provenance, provenancePolicy);
        if (!plan.conflicts().isEmpty()) {
            StructureWriteResult.Status status = options.mode() == StructureWriteMode.ADD_ONLY
                    ? StructureWriteResult.Status.ADD_ONLY_CONFLICT
                    : StructureWriteResult.Status.OWNERSHIP_CONFLICT;
            return StructureWriteResults.of(status, plan, Optional.empty());
        }
        if (options.dryRun()) {
            return StructureWriteResults.of(StructureWriteResult.Status.DRY_RUN, plan, Optional.empty());
        }
        if (plan.action() == StructureWriteResult.Action.NONE) {
            return StructureWriteResults.of(StructureWriteResult.Status.UNCHANGED, plan, Optional.empty());
        }
        return commits.commit(plan, readSet);
    }

    /** Read-set conflicts plus an existing manifest, since a claim may only add ownership. */
    private List<StructureWriteResult.Conflict> claimConflicts(
            StructureOwnershipManifest manifest,
            StructureTransactionReadSet readSet
    ) {
        List<StructureWriteResult.Conflict> conflicts = readSets.verify(readSet);
        Path manifestPath = ownershipManifestPath(manifest.structure());
        if (!files.exists(manifestPath)) {
            return conflicts;
        }
        ArrayList<StructureWriteResult.Conflict> updated = new ArrayList<>(conflicts);
        updated.add(StructureWriteResult.Conflict.at(
                manifest.relativePath(),
                StructureWriteResult.ConflictReason.MANIFEST_EXISTS));
        return StructureWriteResults.orderedConflicts(updated);
    }

    private void requireRecovered() throws IOException {
        StructureRecoveryResult recovered = recovery.recoverIncomplete();
        if (!recovered.successful()) {
            throw recovery.failure(recovered);
        }
    }
}
