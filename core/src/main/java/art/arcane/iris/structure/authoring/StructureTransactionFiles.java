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
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * The on-disk steps every structure transaction shares: its journal, the snapshot and backup of original targets,
 * rollback of installed targets and backups, and removal of the transaction directory.
 */
final class StructureTransactionFiles {
    private final StructureFileOperations files;
    private final StructurePackPaths paths;

    StructureTransactionFiles(StructureFileOperations files, StructurePackPaths paths) {
        this.files = files;
        this.paths = paths;
    }

    /** Keeps the first failure as the cause and attaches every later one to it as suppressed. */
    static Throwable appendFailure(Throwable existing, Throwable next) {
        if (existing == null) {
            return next;
        }
        existing.addSuppressed(next);
        return existing;
    }

    void writeJournal(
            Path transactionRoot,
            StructureTransactionJournal journal
    ) throws IOException {
        byte[] content = journal.toJson();
        if (content.length > StructurePackPaths.MAX_STATE_BYTES) {
            throw new IOException("Structure transaction journal exceeds "
                    + StructurePackPaths.MAX_STATE_BYTES + " bytes");
        }
        Path journalPath = transactionRoot.resolve(StructureTransactionJournal.FILE_NAME);
        Path nextJournalPath = transactionRoot.resolve(StructureTransactionJournal.NEXT_FILE_NAME);
        files.deleteIfExists(nextJournalPath);
        files.writeNew(nextJournalPath, content);
        files.forceFile(nextJournalPath);
        files.move(nextJournalPath, journalPath);
    }

    boolean isCommittedJournal(Path transactionRoot, Throwable commitPhaseFailure) {
        Path journalPath = transactionRoot.resolve(StructureTransactionJournal.FILE_NAME);
        if (!files.isRegularFile(journalPath)) {
            return false;
        }
        try {
            return StructureTransactionJournal.fromJson(StructurePackPaths.readState(
                    journalPath,
                    "Structure transaction journal"
            )).phase()
                    == StructureTransactionJournal.Phase.COMMITTED;
        } catch (IOException | RuntimeException e) {
            commitPhaseFailure.addSuppressed(e);
            return false;
        }
    }

    void verifyTargetSnapshot(StructureTransactionJournal journal) throws IOException {
        for (StructureTransactionJournal.Target state : journal.targets()) {
            Path target = paths.resolveTarget(state.relativePath());
            boolean exists = files.exists(target);
            if (exists != state.hadOriginal()) {
                throw new IOException("Structure transaction target changed during preparation: "
                        + state.relativePath());
            }
            if (state.hadOriginal()) {
                verifyOriginalTarget(target, state);
            }
        }
    }

    void backupTargets(
            StructureTransactionJournal journal,
            Path backupRoot,
            Map<Path, Path> backups
    ) throws IOException {
        for (StructureTransactionJournal.Target state : journal.targets()) {
            if (!state.hadOriginal()) {
                continue;
            }
            Path target = paths.resolveTarget(state.relativePath());
            Path backup = paths.resolveTransactionPath(backupRoot, state.relativePath());
            files.createDirectories(Objects.requireNonNull(backup.getParent(), "backup parent"));
            backups.put(target, backup);
            files.moveNew(target, backup);
            verifyOriginalContent(backup, state);
            files.forceDirectory(Objects.requireNonNull(target.getParent(), "backup target parent"));
            files.forceDirectory(Objects.requireNonNull(backup.getParent(), "backup parent"));
        }
    }

    /** Removes installed targets, then restores backups, each newest first; returns the accumulated failure. */
    Optional<Throwable> rollback(Map<Path, Path> backups, List<StructureInstalledTarget> installedTargets) {
        Throwable rollbackFailure = null;
        ArrayList<StructureInstalledTarget> reversedTargets = new ArrayList<>(installedTargets);
        Collections.reverse(reversedTargets);
        for (StructureInstalledTarget installedTarget : reversedTargets) {
            try {
                removeInstalledTarget(installedTarget);
            } catch (IOException | RuntimeException e) {
                rollbackFailure = appendFailure(rollbackFailure, e);
            }
        }

        ArrayList<Map.Entry<Path, Path>> reversedBackups = new ArrayList<>(backups.entrySet());
        Collections.reverse(reversedBackups);
        for (Map.Entry<Path, Path> entry : reversedBackups) {
            Path target = entry.getKey();
            Path backup = entry.getValue();
            if (!files.exists(backup)) {
                continue;
            }
            try {
                files.createDirectories(Objects.requireNonNull(target.getParent(), "rollback target parent"));
                files.moveNew(backup, target);
                files.forceFile(target);
                files.forceDirectory(Objects.requireNonNull(target.getParent(), "rollback target parent"));
                files.forceDirectory(Objects.requireNonNull(backup.getParent(), "rollback backup parent"));
            } catch (IOException | RuntimeException e) {
                rollbackFailure = appendFailure(rollbackFailure, e);
            }
        }
        return Optional.ofNullable(rollbackFailure);
    }

    void cleanupAfterFailure(Path transactionRoot, Throwable failure) {
        try {
            cleanupTransaction(transactionRoot);
        } catch (IOException | RuntimeException cleanupFailure) {
            failure.addSuppressed(cleanupFailure);
        }
    }

    void cleanupTransaction(Path transactionRoot) throws IOException {
        files.deleteTree(transactionRoot.resolve("staged"));
        files.deleteTree(transactionRoot.resolve("backup"));
        files.deleteIfExists(transactionRoot.resolve(StructureTransactionJournal.NEXT_FILE_NAME));
        forceExistingDirectory(transactionRoot);
        files.deleteIfExists(transactionRoot.resolve(StructureTransactionJournal.FILE_NAME));
        files.deleteTree(transactionRoot);
        Path stagingRoot = paths.stagingRoot();
        if (files.exists(stagingRoot)) {
            files.forceDirectory(stagingRoot);
        }
    }

    void verifyOriginalTarget(
            Path target,
            StructureTransactionJournal.Target state
    ) throws IOException {
        if (!files.isRegularFile(target)) {
            throw new IOException("Structure transaction original target is missing or is not a regular file for "
                    + state.relativePath());
        }
        verifyOriginalContent(target, state);
    }

    void verifyOriginalContent(
            Path path,
            StructureTransactionJournal.Target state
    ) throws IOException {
        String actualHash = files.sha256(path);
        if (!state.originalHash().equals(actualHash)) {
            throw new IOException("Structure transaction original content hash mismatch for "
                    + state.relativePath());
        }
    }

    void removeReplacementIfPresent(
            Path target,
            StructureTransactionJournal.Target state
    ) throws IOException {
        if (!files.exists(target)) {
            return;
        }
        if (!files.isRegularFile(target)) {
            throw new IOException("Structure transaction replacement is not a regular file for "
                    + state.relativePath());
        }
        if (state.replacementHash().isEmpty()) {
            throw new IOException("Unexpected replacement appeared while recovering " + state.relativePath());
        }
        String actualHash = files.sha256(target);
        if (!state.replacementHash().equals(actualHash)) {
            throw new IOException("Structure transaction replacement content changed after the interrupted write for "
                    + state.relativePath());
        }
        files.deleteIfExists(target);
        forceExistingDirectory(Objects.requireNonNull(target.getParent(), "replacement target parent"));
    }

    private void forceExistingDirectory(Path path) throws IOException {
        if (files.isDirectory(path)) {
            files.forceDirectory(path);
        }
    }

    private void removeInstalledTarget(StructureInstalledTarget installedTarget) throws IOException {
        Path target = installedTarget.path();
        if (!files.exists(target)) {
            return;
        }
        if (!files.isRegularFile(target) || !installedTarget.contentHash().equals(files.sha256(target))) {
            throw new IOException("Installed structure target changed before rollback: " + target);
        }
        files.deleteIfExists(target);
        forceExistingDirectory(Objects.requireNonNull(target.getParent(), "rollback target parent"));
    }
}
