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

/**
 * Commits a planned write, or an ownership claim, as a journaled transaction: stage, journal as prepared, back up
 * the originals, install, then journal as committed. A failure before the committed journal rolls everything back.
 */
final class StructureWriteCommit {
    private static final String STAGED_MANIFEST = "ownership-manifest.json";

    private final StructureFileOperations files;
    private final StructurePackPaths paths;
    private final StructureTransactionFiles transactions;
    private final StructureReadSetVerifier readSets;

    StructureWriteCommit(
            StructureFileOperations files,
            StructurePackPaths paths,
            StructureTransactionFiles transactions,
            StructureReadSetVerifier readSets
    ) {
        this.files = files;
        this.paths = paths;
        this.transactions = transactions;
        this.readSets = readSets;
    }

    StructureWriteResult commit(StructureWritePlan plan, StructureTransactionReadSet readSet) {
        UUID transactionId = UUID.randomUUID();
        Path transactionRoot = paths.transactionRoot(transactionId);
        Path stagedRoot = transactionRoot.resolve("staged");
        Path backupRoot = transactionRoot.resolve("backup");
        Path stagedManifest = stagedRoot.resolve(STAGED_MANIFEST);
        LinkedHashMap<Path, Path> backups = new LinkedHashMap<>();
        ArrayList<StructureInstalledTarget> installedTargets = new ArrayList<>();
        StructureTransactionJournal journal;

        try {
            files.createDirectories(stagedRoot);
            files.createDirectories(backupRoot);
            stageResources(plan, stagedRoot, stagedManifest);
            journal = createJournal(plan, transactionId);
            transactions.writeJournal(transactionRoot, journal);
            files.forceDirectory(transactionRoot);
            files.forceDirectory(paths.stagingRoot());
            readSets.requireUnchanged(readSet);
            transactions.verifyTargetSnapshot(journal);
            transactions.backupTargets(journal, backupRoot, backups);
            installResources(plan, stagedRoot, stagedManifest, installedTargets);
        } catch (IOException | RuntimeException commitFailure) {
            return rollbackResult(plan, transactionRoot, backups, installedTargets, commitFailure);
        }

        boolean committedJournalWritten = false;
        try {
            transactions.writeJournal(transactionRoot, journal.committed());
            committedJournalWritten = true;
            files.forceDirectory(transactionRoot);
        } catch (IOException | RuntimeException commitPhaseFailure) {
            if (committedJournalWritten || transactions.isCommittedJournal(transactionRoot, commitPhaseFailure)) {
                return StructureWriteResults.of(
                        StructureWriteResult.Status.COMMITTED_CLEANUP_REQUIRED,
                        plan,
                        Optional.of(commitPhaseFailure)
                );
            }
            return rollbackResult(plan, transactionRoot, backups, installedTargets, commitPhaseFailure);
        }

        try {
            transactions.cleanupTransaction(transactionRoot);
        } catch (IOException | RuntimeException cleanupFailure) {
            return StructureWriteResults.of(
                    StructureWriteResult.Status.COMMITTED_CLEANUP_REQUIRED,
                    plan,
                    Optional.of(cleanupFailure)
            );
        }

        StructureWriteResult.Status status = plan.action() == StructureWriteResult.Action.ADD
                ? StructureWriteResult.Status.ADDED
                : StructureWriteResult.Status.OVERWRITTEN;
        return StructureWriteResults.of(status, plan, Optional.empty());
    }

    StructureWriteResult commitClaim(
            StructureOwnershipManifest manifest,
            StructureTransactionReadSet readSet
    ) {
        UUID transactionId = UUID.randomUUID();
        Path transactionRoot = paths.transactionRoot(transactionId);
        Path stagedRoot = transactionRoot.resolve("staged");
        Path backupRoot = transactionRoot.resolve("backup");
        Path stagedManifest = stagedRoot.resolve(STAGED_MANIFEST);
        byte[] manifestContent = manifest.toJson();
        ArrayList<StructureInstalledTarget> installedTargets = new ArrayList<>();
        StructureTransactionJournal journal;
        try {
            if (manifestContent.length > StructurePackPaths.MAX_STATE_BYTES) {
                throw new IOException("Structure ownership manifest exceeds "
                        + StructurePackPaths.MAX_STATE_BYTES + " bytes");
            }
            files.createDirectories(stagedRoot);
            files.createDirectories(backupRoot);
            files.writeNew(stagedManifest, manifestContent);
            files.forceFile(stagedManifest);
            StructureTransactionJournal.Target target = new StructureTransactionJournal.Target(
                    manifest.relativePath(),
                    false,
                    "",
                    StructureHash.sha256(manifestContent));
            journal = StructureTransactionJournal.prepared(transactionId, List.of(target));
            transactions.writeJournal(transactionRoot, journal);
            files.forceDirectory(transactionRoot);
            files.forceDirectory(paths.stagingRoot());
            readSets.requireUnchanged(readSet);
            transactions.verifyTargetSnapshot(journal);
            Path manifestTarget = paths.resolveTarget(manifest.relativePath());
            files.createDirectories(Objects.requireNonNull(manifestTarget.getParent(), "manifest target parent"));
            files.moveNew(stagedManifest, manifestTarget);
            installedTargets.add(new StructureInstalledTarget(manifestTarget, StructureHash.sha256(manifestContent)));
            files.forceFile(manifestTarget);
            files.forceDirectory(Objects.requireNonNull(manifestTarget.getParent(), "manifest target parent"));
        } catch (IOException | RuntimeException commitFailure) {
            return rollbackClaimResult(manifest, transactionRoot, installedTargets, commitFailure);
        }

        boolean committedJournalWritten = false;
        try {
            transactions.writeJournal(transactionRoot, journal.committed());
            committedJournalWritten = true;
            files.forceDirectory(transactionRoot);
        } catch (IOException | RuntimeException commitPhaseFailure) {
            if (committedJournalWritten || transactions.isCommittedJournal(transactionRoot, commitPhaseFailure)) {
                return StructureWriteResults.claim(
                        StructureWriteResult.Status.COMMITTED_CLEANUP_REQUIRED,
                        manifest,
                        List.of(),
                        Optional.of(commitPhaseFailure));
            }
            return rollbackClaimResult(manifest, transactionRoot, installedTargets, commitPhaseFailure);
        }

        try {
            transactions.cleanupTransaction(transactionRoot);
        } catch (IOException | RuntimeException cleanupFailure) {
            return StructureWriteResults.claim(
                    StructureWriteResult.Status.COMMITTED_CLEANUP_REQUIRED,
                    manifest,
                    List.of(),
                    Optional.of(cleanupFailure));
        }
        return StructureWriteResults.claim(
                StructureWriteResult.Status.ADDED,
                manifest,
                List.of(),
                Optional.empty());
    }

    private void stageResources(StructureWritePlan plan, Path stagedRoot, Path stagedManifest) throws IOException {
        for (StructureResourceBundle.Resource resource : plan.bundle().resources().values()) {
            Path staged = stagedRoot.resolve(resource.relativePath()).normalize();
            files.createDirectories(Objects.requireNonNull(staged.getParent(), "staged parent"));
            files.writeNew(staged, resource.contentForWrite());
            files.forceFile(staged);
        }
        files.createDirectories(Objects.requireNonNull(stagedManifest.getParent(), "manifest parent"));
        files.writeNew(stagedManifest, plan.nextManifestContent());
        files.forceFile(stagedManifest);
    }

    private StructureTransactionJournal createJournal(StructureWritePlan plan, UUID transactionId) throws IOException {
        ArrayList<StructureTransactionJournal.Target> targets = new ArrayList<>(plan.affectedResources().size());
        for (String relativePath : plan.affectedResources()) {
            Path target = paths.resolveTarget(relativePath);
            boolean hadOriginal = files.exists(target);
            targets.add(new StructureTransactionJournal.Target(
                    relativePath,
                    hadOriginal,
                    hadOriginal ? files.sha256(target) : "",
                    plan.replacementHash(relativePath)
            ));
        }
        return StructureTransactionJournal.prepared(transactionId, targets);
    }

    private void installResources(
            StructureWritePlan plan,
            Path stagedRoot,
            Path stagedManifest,
            List<StructureInstalledTarget> installedTargets
    ) throws IOException {
        for (StructureResourceBundle.Resource resource : plan.bundle().resources().values()) {
            Path source = stagedRoot.resolve(resource.relativePath()).normalize();
            Path target = paths.resolveTarget(resource.relativePath());
            files.createDirectories(Objects.requireNonNull(target.getParent(), "target parent"));
            files.moveNew(source, target);
            installedTargets.add(new StructureInstalledTarget(target, resource.contentHash()));
            files.forceFile(target);
            files.forceDirectory(Objects.requireNonNull(target.getParent(), "target parent"));
        }
        Path manifestTarget = paths.resolveTarget(plan.nextManifest().relativePath());
        files.createDirectories(Objects.requireNonNull(manifestTarget.getParent(), "manifest target parent"));
        files.moveNew(stagedManifest, manifestTarget);
        installedTargets.add(new StructureInstalledTarget(
                manifestTarget,
                StructureHash.sha256(plan.nextManifestContent())
        ));
        files.forceFile(manifestTarget);
        files.forceDirectory(Objects.requireNonNull(manifestTarget.getParent(), "manifest target parent"));
    }

    private StructureWriteResult rollbackResult(
            StructureWritePlan plan,
            Path transactionRoot,
            Map<Path, Path> backups,
            List<StructureInstalledTarget> installedTargets,
            Throwable commitFailure
    ) {
        Optional<Throwable> rollbackFailure = transactions.rollback(backups, installedTargets);
        if (rollbackFailure.isPresent()) {
            IOException retainedRecovery = new IOException(
                    "Transaction recovery data retained at " + transactionRoot,
                    rollbackFailure.get()
            );
            commitFailure.addSuppressed(retainedRecovery);
            return StructureWriteResults.of(StructureWriteResult.Status.FAILED, plan, Optional.of(commitFailure));
        }
        transactions.cleanupAfterFailure(transactionRoot, commitFailure);
        if (commitFailure instanceof StructureReadSetChangedException readSetChanged) {
            return StructureWriteResults.readSetConflict(plan.bundle(), List.of(readSetChanged.conflict()));
        }
        return StructureWriteResults.of(StructureWriteResult.Status.ROLLED_BACK, plan, Optional.of(commitFailure));
    }

    private StructureWriteResult rollbackClaimResult(
            StructureOwnershipManifest manifest,
            Path transactionRoot,
            List<StructureInstalledTarget> installedTargets,
            Throwable failure
    ) {
        Optional<Throwable> rollbackFailure = transactions.rollback(Map.of(), installedTargets);
        if (rollbackFailure.isPresent()) {
            failure.addSuppressed(new IOException(
                    "Transaction recovery data retained at " + transactionRoot,
                    rollbackFailure.get()));
            return StructureWriteResults.claim(
                    StructureWriteResult.Status.FAILED,
                    manifest,
                    List.of(),
                    Optional.of(failure));
        }
        transactions.cleanupAfterFailure(transactionRoot, failure);
        if (failure instanceof StructureReadSetChangedException readSetChanged) {
            return StructureWriteResults.claim(
                    StructureWriteResult.Status.OWNERSHIP_CONFLICT,
                    manifest,
                    List.of(readSetChanged.conflict()),
                    Optional.empty());
        }
        return StructureWriteResults.claim(
                StructureWriteResult.Status.ROLLED_BACK,
                manifest,
                List.of(),
                Optional.of(failure));
    }
}
