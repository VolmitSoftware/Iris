package art.arcane.iris.pack.datapack;

import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

public class DatapackCrashRecoveryTest extends DatapackIngestSupport {
    @Test
    public void publishingInstallCrashRollsEveryWorldBackToTheCommittedManifest() throws Exception {
        File root = temporaryFolder.newFolder("install-crash-rollback-root");
        File world = temporaryFolder.newFolder("install-crash-rollback-world");
        DatapackIngestService.Entry original = entry("managed", "v1", "1", "old-sha");
        DatapackIngestService.Entry desired = entry("managed", "v2", "2", "new-sha");
        writeManifest(root, original);

        File target = new File(world, desired.id);
        writeManagedDatapack(target, original, "old");
        String originalHash = ownershipHash(target);
        File scratch = new File(world.getParentFile(), ".iris-datapack-install");
        assertTrue(scratch.mkdirs());
        File pending = new File(scratch, "managed-pending");
        File backup = new File(scratch, "managed-backup");
        writeManagedDatapack(pending, desired, "new");
        String desiredHash = ownershipHash(pending);
        Files.move(target.toPath(), backup.toPath());
        Files.move(pending.toPath(), target.toPath());
        Map<String, Object> directory = installDirectory(target, pending, backup, true, originalHash, desiredHash);
        File transaction = writeCoordinator(root, "INSTALL", "PUBLISHING", desired, false,
                List.of(directory), List.of());

        DatapackScratchRecovery.recoverTransactions(root, List.of(world));

        assertEquals("old", Files.readString(new File(target, "value.txt").toPath(), StandardCharsets.UTF_8));
        assertFalse(backup.exists());
        assertFalse(transaction.exists());
    }

    @Test
    public void publishedInstallCrashKeepsEveryWorldAfterTheManifestCommit() throws Exception {
        File root = temporaryFolder.newFolder("install-crash-commit-root");
        File world = temporaryFolder.newFolder("install-crash-commit-world");
        DatapackIngestService.Entry original = entry("managed", "v1", "1", "old-sha");
        DatapackIngestService.Entry desired = entry("managed", "v2", "2", "new-sha");
        writeManifest(root, desired);

        File target = new File(world, desired.id);
        writeManagedDatapack(target, original, "old");
        String originalHash = ownershipHash(target);
        File scratch = new File(world.getParentFile(), ".iris-datapack-install");
        assertTrue(scratch.mkdirs());
        File pending = new File(scratch, "managed-pending-commit");
        File backup = new File(scratch, "managed-backup-commit");
        writeManagedDatapack(pending, desired, "new");
        String desiredHash = ownershipHash(pending);
        Files.move(target.toPath(), backup.toPath());
        Files.move(pending.toPath(), target.toPath());
        Map<String, Object> directory = installDirectory(target, pending, backup, true, originalHash, desiredHash);
        File transaction = writeCoordinator(root, "INSTALL", "PUBLISHED", desired, false,
                List.of(directory), List.of());

        DatapackScratchRecovery.recoverTransactions(root, List.of(world));

        assertEquals("new", Files.readString(new File(target, "value.txt").toPath(), StandardCharsets.UTF_8));
        assertFalse(backup.exists());
        assertFalse(transaction.exists());
    }

    @Test
    public void publishingInstallCrashRemovesFinderMetadataBeforeRollback() throws Exception {
        File root = temporaryFolder.newFolder("finder-install-crash-rollback-root");
        File world = temporaryFolder.newFolder("finder-install-crash-rollback-world");
        DatapackIngestService.Entry entry = entry("managed", "v1", "1", "sha");
        writeManifest(root, entry);

        File target = new File(world, entry.id);
        writeManagedDatapack(target, entry, "old");
        String originalHash = ownershipHash(target);
        File scratch = new File(world.getParentFile(), ".iris-datapack-install");
        assertTrue(scratch.mkdirs());
        File pending = new File(scratch, "managed-pending-finder");
        File backup = new File(scratch, "managed-backup-finder");
        writeManagedDatapack(pending, entry, "new");
        assertTrue(new File(pending, "data/nova_structures").mkdirs());
        DatapackOwnership.writeOwnership(pending, entry);
        String desiredHash = ownershipHash(pending);
        Files.move(target.toPath(), backup.toPath());
        Files.move(pending.toPath(), target.toPath());
        Map<String, Object> directory = installDirectory(
                target, pending, backup, true, originalHash, desiredHash);
        File transaction = writeCoordinator(root, "INSTALL", "PUBLISHING", entry, true,
                List.of(directory), List.of());
        Files.writeString(new File(target, ".DS_Store").toPath(), "finder", StandardCharsets.UTF_8);
        Files.writeString(new File(target, "data/.DS_Store").toPath(), "finder", StandardCharsets.UTF_8);
        Files.writeString(new File(target, "data/nova_structures/.DS_Store").toPath(),
                "finder", StandardCharsets.UTF_8);

        DatapackScratchRecovery.recoverTransactions(root, List.of(world));

        assertEquals("old", Files.readString(new File(target, "value.txt").toPath(), StandardCharsets.UTF_8));
        assertFalse(new File(target, ".DS_Store").exists());
        assertFalse(backup.exists());
        assertFalse(transaction.exists());
    }

    @Test
    public void publishingInstallCrashStillRejectsAuthoredContentMutation() throws Exception {
        File root = temporaryFolder.newFolder("changed-install-crash-rollback-root");
        File world = temporaryFolder.newFolder("changed-install-crash-rollback-world");
        DatapackIngestService.Entry entry = entry("managed", "v1", "1", "sha");
        writeManifest(root, entry);

        File target = new File(world, entry.id);
        writeManagedDatapack(target, entry, "old");
        String originalHash = ownershipHash(target);
        File scratch = new File(world.getParentFile(), ".iris-datapack-install");
        assertTrue(scratch.mkdirs());
        File pending = new File(scratch, "managed-pending-changed");
        File backup = new File(scratch, "managed-backup-changed");
        writeManagedDatapack(pending, entry, "new");
        String desiredHash = ownershipHash(pending);
        Files.move(target.toPath(), backup.toPath());
        Files.move(pending.toPath(), target.toPath());
        Map<String, Object> directory = installDirectory(
                target, pending, backup, true, originalHash, desiredHash);
        File transaction = writeCoordinator(root, "INSTALL", "PUBLISHING", entry, true,
                List.of(directory), List.of());
        Files.writeString(new File(target, "value.txt").toPath(), "changed", StandardCharsets.UTF_8);

        try {
            DatapackScratchRecovery.recoverTransactions(root, List.of(world));
            fail("Expected authored datapack mutation to block recovery");
        } catch (IOException expected) {
            assertTrue(expected.getMessage().contains("content changed"));
        }

        assertEquals("changed", Files.readString(
                new File(target, "value.txt").toPath(), StandardCharsets.UTF_8));
        assertTrue(backup.exists());
        assertTrue(transaction.exists());
    }

    @Test
    public void publishingInstallCrashRestoresManagedStagingWithEveryWorld() throws Exception {
        File root = temporaryFolder.newFolder("staging-install-crash-rollback-root");
        DatapackIngestService.Entry original = entry("managed", "v1", "1", "old-sha");
        DatapackIngestService.Entry desired = entry("managed", "v2", "2", "new-sha");
        writeManifest(root, original);

        File staging = new File(root, "staging");
        assertTrue(staging.mkdirs());
        File target = new File(staging, desired.id);
        writeManagedDatapack(target, original, "old");
        String originalHash = ownershipHash(target);
        File scratch = new File(root, ".iris-datapack-install");
        assertTrue(scratch.mkdirs());
        File pending = new File(scratch, "managed-" + UUID.randomUUID());
        File backup = new File(scratch, "managed-backup-" + UUID.randomUUID());
        writeManagedDatapack(pending, desired, "new");
        String desiredHash = ownershipHash(pending);
        Files.move(target.toPath(), backup.toPath());
        Files.move(pending.toPath(), target.toPath());
        Map<String, Object> directory = installDirectory(
                target, pending, backup, true, originalHash, desiredHash);
        File transaction = writeCoordinator(root, "INSTALL", "PUBLISHING", desired, false,
                List.of(directory), List.of());

        DatapackScratchRecovery.recoverTransactions(root, List.of());

        assertEquals("old", Files.readString(new File(target, "value.txt").toPath(), StandardCharsets.UTF_8));
        assertFalse(backup.exists());
        assertFalse(transaction.exists());
    }

    @Test
    public void publishedInstallCrashKeepsManagedStagingAfterManifestCommit() throws Exception {
        File root = temporaryFolder.newFolder("staging-install-crash-commit-root");
        DatapackIngestService.Entry original = entry("managed", "v1", "1", "old-sha");
        DatapackIngestService.Entry desired = entry("managed", "v2", "2", "new-sha");
        writeManifest(root, desired);

        File staging = new File(root, "staging");
        assertTrue(staging.mkdirs());
        File target = new File(staging, desired.id);
        writeManagedDatapack(target, original, "old");
        String originalHash = ownershipHash(target);
        File scratch = new File(root, ".iris-datapack-install");
        assertTrue(scratch.mkdirs());
        File pending = new File(scratch, "managed-" + UUID.randomUUID());
        File backup = new File(scratch, "managed-backup-" + UUID.randomUUID());
        writeManagedDatapack(pending, desired, "new");
        String desiredHash = ownershipHash(pending);
        Files.move(target.toPath(), backup.toPath());
        Files.move(pending.toPath(), target.toPath());
        Map<String, Object> directory = installDirectory(
                target, pending, backup, true, originalHash, desiredHash);
        File transaction = writeCoordinator(root, "INSTALL", "PUBLISHED", desired, false,
                List.of(directory), List.of());

        DatapackScratchRecovery.recoverTransactions(root, List.of());

        assertEquals("new", Files.readString(new File(target, "value.txt").toPath(), StandardCharsets.UTF_8));
        assertFalse(backup.exists());
        assertFalse(transaction.exists());
    }

    @Test
    public void publishingLegacyStagingCrashRestoresTheExactUnmarkedDirectory() throws Exception {
        File root = temporaryFolder.newFolder("legacy-staging-crash-rollback-root");
        DatapackIngestService.Entry original = entry("managed", "v1", "1", "old-sha");
        DatapackIngestService.Entry desired = entry("managed", "v2", "2", "new-sha");
        writeManifest(root, original);
        File staging = new File(root, "staging");
        assertTrue(staging.mkdirs());
        File target = new File(staging, desired.id);
        writeLegacyDatapack(target, "old");
        DatapackOwnership.writeOwnership(target, original);
        String originalHash = ownershipHash(target);
        assertTrue(new File(target, ".iris-managed.json").delete());
        File scratch = new File(root, ".iris-datapack-install");
        assertTrue(scratch.mkdirs());
        File pending = new File(scratch, "managed-" + UUID.randomUUID());
        File backup = new File(scratch, "managed-backup-" + UUID.randomUUID());
        writeManagedDatapack(pending, desired, "new");
        String desiredHash = ownershipHash(pending);
        Files.move(target.toPath(), backup.toPath());
        Files.move(pending.toPath(), target.toPath());
        Map<String, Object> directory = installDirectory(
                target, pending, backup, true, originalHash, desiredHash);
        File transaction = writeCoordinator(root, "INSTALL", "PUBLISHING", desired, false,
                List.of(directory), List.of());

        DatapackScratchRecovery.recoverTransactions(root, List.of());

        assertEquals("old", Files.readString(new File(target, "value.txt").toPath(), StandardCharsets.UTF_8));
        assertTrue(new File(target, ".DS_Store").isFile());
        assertFalse(new File(target, ".iris-managed.json").exists());
        assertFalse(backup.exists());
        assertFalse(transaction.exists());
    }

    @Test
    public void publishedLegacyStagingCrashCommitsTheManagedDirectory() throws Exception {
        File root = temporaryFolder.newFolder("legacy-staging-crash-commit-root");
        DatapackIngestService.Entry original = entry("managed", "v1", "1", "old-sha");
        DatapackIngestService.Entry desired = entry("managed", "v2", "2", "new-sha");
        writeManifest(root, desired);
        File staging = new File(root, "staging");
        assertTrue(staging.mkdirs());
        File target = new File(staging, desired.id);
        writeLegacyDatapack(target, "old");
        DatapackOwnership.writeOwnership(target, original);
        String originalHash = ownershipHash(target);
        assertTrue(new File(target, ".iris-managed.json").delete());
        File scratch = new File(root, ".iris-datapack-install");
        assertTrue(scratch.mkdirs());
        File pending = new File(scratch, "managed-" + UUID.randomUUID());
        File backup = new File(scratch, "managed-backup-" + UUID.randomUUID());
        writeManagedDatapack(pending, desired, "new");
        String desiredHash = ownershipHash(pending);
        Files.move(target.toPath(), backup.toPath());
        Files.move(pending.toPath(), target.toPath());
        Map<String, Object> directory = installDirectory(
                target, pending, backup, true, originalHash, desiredHash);
        File transaction = writeCoordinator(root, "INSTALL", "PUBLISHED", desired, false,
                List.of(directory), List.of());

        DatapackScratchRecovery.recoverTransactions(root, List.of());

        assertEquals("new", Files.readString(new File(target, "value.txt").toPath(), StandardCharsets.UTF_8));
        assertTrue(new File(target, ".iris-managed.json").isFile());
        assertFalse(backup.exists());
        assertFalse(transaction.exists());
    }

    @Test
    public void publishingRemovalCrashRestoresDirectoriesWhenTheManifestStillOwnsThem() throws Exception {
        File root = temporaryFolder.newFolder("removal-crash-rollback-root");
        File world = temporaryFolder.newFolder("removal-crash-rollback-world");
        DatapackIngestService.Entry entry = entry("managed", "v1", "1", "sha");
        writeManifest(root, entry);
        File target = new File(world, entry.id);
        writeManagedDatapack(target, entry, "owned");
        String originalHash = ownershipHash(target);
        File scratch = new File(world.getParentFile(), ".iris-datapack-remove");
        assertTrue(scratch.mkdirs());
        File backup = new File(scratch, "managed-removal-backup");
        Files.move(target.toPath(), backup.toPath());
        Map<String, Object> directory = removalDirectory(target, backup, originalHash);
        File transaction = writeCoordinator(root, "REMOVE", "PUBLISHING", entry, true,
                List.of(directory), List.of());

        DatapackScratchRecovery.recoverTransactions(root, List.of(world));

        assertEquals("owned", Files.readString(new File(target, "value.txt").toPath(), StandardCharsets.UTF_8));
        assertFalse(backup.exists());
        assertFalse(transaction.exists());
    }

    @Test
    public void publishedRemovalCrashDeletesBackupsAfterTheManifestCommit() throws Exception {
        File root = temporaryFolder.newFolder("removal-crash-commit-root");
        File world = temporaryFolder.newFolder("removal-crash-commit-world");
        DatapackIngestService.Entry entry = entry("managed", "v1", "1", "sha");
        writeManifest(root, null);
        File target = new File(world, entry.id);
        writeManagedDatapack(target, entry, "owned");
        String originalHash = ownershipHash(target);
        File scratch = new File(world.getParentFile(), ".iris-datapack-remove");
        assertTrue(scratch.mkdirs());
        File backup = new File(scratch, "managed-removal-backup-commit");
        Files.move(target.toPath(), backup.toPath());
        Map<String, Object> directory = removalDirectory(target, backup, originalHash);
        File transaction = writeCoordinator(root, "REMOVE", "PUBLISHED", entry, true,
                List.of(directory), List.of());

        DatapackScratchRecovery.recoverTransactions(root, List.of(world));

        assertFalse(target.exists());
        assertFalse(backup.exists());
        assertFalse(transaction.exists());
    }

    @Test
    public void recoveryUsesTheLastPublishedJournalWhenTheNextWriteIsTorn() throws Exception {
        File root = temporaryFolder.newFolder("torn-next-root");
        DatapackIngestService.Entry entry = entry("managed", "v1", "1", "sha");
        writeManifest(root, entry);
        File transaction = writeCoordinator(root, "INSTALL", "PUBLISHING", entry, true,
                List.of(), List.of());
        Files.writeString(new File(transaction, "journal.next.json").toPath(), "{torn", StandardCharsets.UTF_8);

        DatapackScratchRecovery.recoverTransactions(root, List.of());

        assertFalse(transaction.exists());
    }

    @Test
    public void recoveryDiscardsOnlyATornFirstJournalBeforeParticipantMutation() throws Exception {
        File root = temporaryFolder.newFolder("torn-first-root");
        File transactionRoot = new File(new File(root, ".iris-datapack-transactions"), UUID.randomUUID().toString());
        assertTrue(transactionRoot.mkdirs());
        Files.writeString(new File(transactionRoot, "journal.next.json").toPath(), "{torn", StandardCharsets.UTF_8);

        DatapackScratchRecovery.recoverTransactions(root, List.of());

        assertFalse(transactionRoot.exists());
    }

    private Map<String, Object> removalDirectory(File target, File backup, String originalHash) throws Exception {
        Map<String, Object> directory = new LinkedHashMap<>();
        directory.put("target", target.getAbsolutePath());
        directory.put("pending", "");
        directory.put("backup", backup.getAbsolutePath());
        directory.put("hadTarget", true);
        directory.put("originalHash", originalHash);
        directory.put("desiredHash", "");
        File original = backup.isDirectory() ? backup : target;
        directory.put("originalMarkerHash", DatapackOwnership.ownershipMarkerFingerprint(original));
        directory.put("desiredMarkerHash", "");
        directory.put("originalIdentity", DatapackSupport.directoryIdentity(original));
        directory.put("desiredIdentity", "");
        directory.put("targetRoot", target.getParentFile().toPath().toRealPath().toString());
        directory.put("scratchRoot", backup.getParentFile().toPath().toRealPath().toString());
        directory.put("targetRootIdentity", DatapackSupport.directoryIdentity(target.getParentFile()));
        directory.put("scratchRootIdentity", DatapackSupport.directoryIdentity(backup.getParentFile()));
        return directory;
    }
}
