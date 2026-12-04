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
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * Finishes transactions an earlier process left in the staging directory: prepared ones are restored from their
 * backups, committed ones are verified and cleaned up, and directories without a journal are discarded.
 */
final class StructureTransactionRecovery {
    private static final int MAX_RECOVERY_TRANSACTIONS = 1_024;
    private static final String OWNERSHIP_MANIFEST_DIRECTORY = ".iris/structure-manifests/";

    private final StructureFileOperations files;
    private final StructurePackPaths paths;
    private final StructureTransactionFiles transactions;
    private final StructureRecoveryClaims claims;

    StructureTransactionRecovery(
            StructureFileOperations files,
            StructurePackPaths paths,
            StructureTransactionFiles transactions,
            StructureRecoveryClaims claims
    ) {
        this.files = files;
        this.paths = paths;
        this.transactions = transactions;
        this.claims = claims;
    }

    private enum RecoveryOutcome {
        RESTORED_PREPARED,
        CLEANED_COMMITTED,
        CLEANED_ORPHAN
    }

    StructureRecoveryResult recoverIncomplete() {
        Path stagingRoot = paths.stagingRoot();
        if (!files.exists(stagingRoot)) {
            return new StructureRecoveryResult(0, 0, 0, List.of());
        }
        if (!files.isDirectory(stagingRoot)) {
            return failedRecovery(stagingRoot,
                    new IOException("Structure staging root is not a directory: " + stagingRoot));
        }

        List<Path> transactionRoots;
        try {
            transactionRoots = files.list(stagingRoot, MAX_RECOVERY_TRANSACTIONS);
        } catch (IOException | RuntimeException e) {
            return failedRecovery(stagingRoot, e);
        }
        if (transactionRoots.size() > MAX_RECOVERY_TRANSACTIONS) {
            return failedRecovery(stagingRoot, new IOException("Structure recovery transaction count exceeds "
                    + MAX_RECOVERY_TRANSACTIONS));
        }
        return recoverAll(transactionRoots);
    }

    IOException failure(StructureRecoveryResult recovery) {
        IOException failure = new IOException("Unable to recover " + recovery.failures().size()
                + " incomplete structure transaction(s) under " + paths.stagingRoot());
        for (StructureRecoveryResult.Failure recoveryFailure : recovery.failures()) {
            failure.addSuppressed(recoveryFailure.cause());
        }
        return failure;
    }

    StructureTransactionJournal readPreparedRemovalJournal(Path transactionRoot) throws IOException {
        Path journalPath = recoveryJournalPath(transactionRoot);
        if (journalPath == null || !files.isRegularFile(journalPath)) {
            throw new IOException("Missing prepared removal journal at " + transactionRoot);
        }
        try {
            return StructureTransactionJournal.fromJson(StructurePackPaths.readState(
                    journalPath,
                    "Prepared removal journal"
            ));
        } catch (RuntimeException e) {
            throw new IOException("Invalid prepared removal journal at " + journalPath, e);
        }
    }

    /** Checks that a prepared removal is still exactly the coordinator-owned removal it was when claimed. */
    void verifyPreparedRemovalAuthority(Path transactionRoot, UUID transactionId) throws IOException {
        StructureTransactionJournal journal = readPreparedRemovalJournal(transactionRoot);
        if (!journal.transactionId().equals(transactionId)
                || journal.phase() != StructureTransactionJournal.Phase.PREPARED) {
            throw new IOException("Prepared removal journal does not match its datapack coordinator");
        }
        boolean ownershipManifestPresent = false;
        Path backupRoot = transactionRoot.resolve("backup").normalize();
        for (StructureTransactionJournal.Target state : journal.targets()) {
            verifyPreparedRemovalTarget(backupRoot, state);
            ownershipManifestPresent |= state.relativePath().startsWith(OWNERSHIP_MANIFEST_DIRECTORY);
        }
        if (!ownershipManifestPresent) {
            throw new IOException("External coordinator removal has no structure ownership manifest");
        }
    }

    void verifyCommittedTransaction(StructureTransactionJournal journal) throws IOException {
        for (StructureTransactionJournal.Target state : journal.targets()) {
            Path target = paths.resolveTarget(state.relativePath());
            if (state.replacementHash().isEmpty()) {
                if (files.exists(target)) {
                    throw new IOException("Committed structure transaction retained a removed target: "
                            + state.relativePath());
                }
                continue;
            }
            if (!files.isRegularFile(target)) {
                throw new IOException("Committed structure transaction target is missing or is not a regular file: "
                        + state.relativePath());
            }
            String actualHash = files.sha256(target);
            if (!state.replacementHash().equals(actualHash)) {
                throw new IOException("Committed structure transaction target hash mismatch for "
                        + state.relativePath());
            }
        }
    }

    void restorePreparedTransaction(
            Path transactionRoot,
            StructureTransactionJournal journal
    ) throws IOException {
        Throwable recoveryFailure = null;
        ArrayList<StructureTransactionJournal.Target> targets = new ArrayList<>(journal.targets());
        Collections.reverse(targets);
        for (StructureTransactionJournal.Target state : targets) {
            try {
                restorePreparedTarget(transactionRoot, state);
            } catch (IOException | RuntimeException e) {
                recoveryFailure = StructureTransactionFiles.appendFailure(recoveryFailure, e);
            }
        }
        if (recoveryFailure != null) {
            throw new IOException("Unable to restore prepared structure transaction " + transactionRoot,
                    recoveryFailure);
        }
    }

    private StructureRecoveryResult recoverAll(List<Path> transactionRoots) {
        ArrayList<StructureRecoveryResult.Failure> failures = new ArrayList<>();
        int restoredPrepared = 0;
        int cleanedCommitted = 0;
        int cleanedOrphans = 0;
        for (Path transactionRoot : transactionRoots) {
            try {
                RecoveryOutcome outcome = recoverTransaction(transactionRoot);
                switch (outcome) {
                    case RESTORED_PREPARED -> restoredPrepared++;
                    case CLEANED_COMMITTED -> cleanedCommitted++;
                    case CLEANED_ORPHAN -> cleanedOrphans++;
                }
            } catch (IOException | RuntimeException e) {
                failures.add(new StructureRecoveryResult.Failure(transactionRoot, e));
            }
        }
        return new StructureRecoveryResult(
                restoredPrepared,
                cleanedCommitted,
                cleanedOrphans,
                failures
        );
    }

    private static StructureRecoveryResult failedRecovery(Path stagingRoot, Throwable failure) {
        return new StructureRecoveryResult(
                0,
                0,
                0,
                List.of(new StructureRecoveryResult.Failure(stagingRoot, failure))
        );
    }

    private RecoveryOutcome recoverTransaction(Path transactionRoot) throws IOException {
        Path normalizedRoot = transactionRoot.toAbsolutePath().normalize();
        Path stagingRoot = paths.stagingRoot();
        if (!Objects.equals(normalizedRoot.getParent(), stagingRoot)) {
            throw new IOException("Structure transaction is not a direct child of " + stagingRoot);
        }
        paths.rejectSymbolicLinks(stagingRoot, normalizedRoot);
        if (!files.isDirectory(normalizedRoot)) {
            files.deleteTree(normalizedRoot);
            files.forceDirectory(stagingRoot);
            return RecoveryOutcome.CLEANED_ORPHAN;
        }

        Path journalPath = recoveryJournalPath(normalizedRoot);
        if (journalPath == null) {
            if (hasRecoveryData(normalizedRoot.resolve("backup"))) {
                throw new IOException("Structure transaction has backups but no recovery journal: "
                        + normalizedRoot);
            }
            transactions.cleanupTransaction(normalizedRoot);
            return RecoveryOutcome.CLEANED_ORPHAN;
        }
        StructureTransactionJournal journal = readRecoveryJournal(normalizedRoot, journalPath);
        return switch (journal.phase()) {
            case PREPARED -> {
                restorePreparedTransaction(normalizedRoot, journal);
                transactions.cleanupTransaction(normalizedRoot);
                yield RecoveryOutcome.RESTORED_PREPARED;
            }
            case COMMITTED -> {
                verifyCommittedTransaction(journal);
                transactions.cleanupTransaction(normalizedRoot);
                yield RecoveryOutcome.CLEANED_COMMITTED;
            }
        };
    }

    /** The transaction's journal, once it is known to belong to this directory and to no active coordinator. */
    private StructureTransactionJournal readRecoveryJournal(Path transactionRoot, Path journalPath) throws IOException {
        if (!files.isRegularFile(journalPath)) {
            throw new IOException("Structure transaction journal is not a regular file: " + journalPath);
        }
        StructureTransactionJournal journal;
        try {
            journal = StructureTransactionJournal.fromJson(StructurePackPaths.readState(
                    journalPath,
                    "Structure transaction journal"
            ));
        } catch (RuntimeException e) {
            throw new IOException("Invalid structure transaction journal at " + journalPath, e);
        }
        String directoryName = Objects.requireNonNull(transactionRoot.getFileName(), "transaction directory name")
                .toString();
        if (!journal.transactionId().toString().equals(directoryName)) {
            throw new IOException("Structure transaction journal id " + journal.transactionId()
                    + " does not match directory " + directoryName);
        }
        if (claims.hasActiveOwner(transactionRoot, journal.transactionId())) {
            throw new IOException("Structure transaction recovery is owned by an active datapack coordinator: "
                    + transactionRoot);
        }
        return journal;
    }

    private Path recoveryJournalPath(Path transactionRoot) throws IOException {
        Path journalPath = transactionRoot.resolve(StructureTransactionJournal.FILE_NAME);
        if (files.exists(journalPath)) {
            return journalPath;
        }
        Path nextJournalPath = transactionRoot.resolve(StructureTransactionJournal.NEXT_FILE_NAME);
        if (!files.exists(nextJournalPath)) {
            return null;
        }
        if (!files.isRegularFile(nextJournalPath)) {
            throw new IOException("Structure transaction next journal is not a regular file: "
                    + nextJournalPath);
        }
        return nextJournalPath;
    }

    private void verifyPreparedRemovalTarget(Path backupRoot, StructureTransactionJournal.Target state)
            throws IOException {
        if (!state.hadOriginal() || !state.replacementHash().isEmpty()) {
            throw new IOException("External coordinator claimed a non-removal structure transaction");
        }
        Path target = paths.resolveTarget(state.relativePath());
        if (files.exists(target)) {
            throw new IOException("Prepared removal target reappeared before coordinator recovery: "
                    + state.relativePath());
        }
        Path backup = paths.resolveTransactionPath(backupRoot, state.relativePath());
        if (!files.isRegularFile(backup)) {
            throw new IOException("Prepared removal backup is missing or not a regular file: "
                    + state.relativePath());
        }
        transactions.verifyOriginalContent(backup, state);
    }

    private void restorePreparedTarget(
            Path transactionRoot,
            StructureTransactionJournal.Target state
    ) throws IOException {
        Path target = paths.resolveTarget(state.relativePath());
        Path backupRoot = transactionRoot.resolve("backup").normalize();
        Path backup = paths.resolveTransactionPath(backupRoot, state.relativePath());
        Path targetParent = Objects.requireNonNull(target.getParent(), "recovery target parent");
        if (!state.hadOriginal()) {
            transactions.removeReplacementIfPresent(target, state);
            return;
        }
        if (!files.exists(backup)) {
            transactions.verifyOriginalTarget(target, state);
            files.forceFile(target);
            files.forceDirectory(targetParent);
            return;
        }
        if (!files.isRegularFile(backup)) {
            throw new IOException("Structure transaction backup is not a regular file: " + backup);
        }
        transactions.verifyOriginalContent(backup, state);
        if (files.isRegularFile(target) && state.originalHash().equals(files.sha256(target))) {
            files.deleteIfExists(backup);
            files.forceFile(target);
            files.forceDirectory(targetParent);
            files.forceDirectory(Objects.requireNonNull(backup.getParent(), "recovery backup parent"));
            return;
        }
        transactions.removeReplacementIfPresent(target, state);
        files.createDirectories(targetParent);
        files.moveNew(backup, target);
        files.forceFile(target);
        files.forceDirectory(targetParent);
        files.forceDirectory(Objects.requireNonNull(backup.getParent(), "recovery backup parent"));
    }

    private boolean hasRecoveryData(Path backupRoot) throws IOException {
        if (!files.exists(backupRoot)) {
            return false;
        }
        if (!files.isDirectory(backupRoot)) {
            return true;
        }
        for (Path child : files.list(backupRoot)) {
            if (!files.isDirectory(child) || hasRecoveryData(child)) {
                return true;
            }
        }
        return false;
    }
}
