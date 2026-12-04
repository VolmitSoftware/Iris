package art.arcane.iris.pack.datapack;

import org.junit.Test;
import org.junit.Assume;

import java.io.File;
import java.io.IOException;
import java.net.StandardProtocolFamily;
import java.net.UnixDomainSocketAddress;
import java.nio.channels.ServerSocketChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

public class DatapackRecoveryScratchTest extends DatapackIngestSupport {
    @Test
    public void recoveryDeletesAnUnjournaledPreparedInstallCopy() throws Exception {
        File root = temporaryFolder.newFolder("orphan-install-pending-root");
        File scratch = new File(root, ".iris-datapack-install");
        assertTrue(scratch.mkdirs());
        File pending = new File(scratch, "managed-" + UUID.randomUUID());
        assertTrue(pending.mkdirs());
        Files.writeString(new File(pending, "partial.dat").toPath(), "partial", StandardCharsets.UTF_8);

        DatapackScratchRecovery.recoverTransactions(root, List.of());

        assertFalse(pending.exists());
        assertFalse(scratch.exists());
    }

    @Test
    public void recoveryRemovesFinderMetadataFromInstallScratch() throws Exception {
        File root = temporaryFolder.newFolder("orphan-install-finder-metadata-root");
        File scratch = new File(root, ".iris-datapack-install");
        assertTrue(scratch.mkdirs());
        File pending = new File(scratch, "managed-" + UUID.randomUUID());
        assertTrue(pending.mkdirs());
        Files.writeString(new File(pending, "partial.dat").toPath(), "partial", StandardCharsets.UTF_8);
        File metadata = new File(scratch, ".DS_Store");
        Files.writeString(metadata.toPath(), "finder", StandardCharsets.UTF_8);

        DatapackScratchRecovery.recoverTransactions(root, List.of());

        assertFalse(metadata.exists());
        assertFalse(pending.exists());
        assertFalse(scratch.exists());
    }

    @Test
    public void installScratchDeletionRetriesATransientDirectoryFailure() throws Exception {
        File root = temporaryFolder.newFolder("transient-install-scratch-delete-root");
        DeleteAttemptFile scratch = new DeleteAttemptFile(
                new File(root, "managed-" + UUID.randomUUID()).getPath(), 2);
        assertTrue(scratch.mkdir());
        Files.writeString(new File(scratch, ".DS_Store").toPath(), "finder", StandardCharsets.UTF_8);

        DatapackInstall.deleteInstallScratch(scratch, "test datapack install scratch");

        assertFalse(scratch.exists());
        assertEquals(2, scratch.deleteAttempts());
    }

    @Test
    public void installScratchDeletionStillFailsAfterBoundedRetries() throws Exception {
        File root = temporaryFolder.newFolder("persistent-install-scratch-delete-root");
        DeleteAttemptFile scratch = new DeleteAttemptFile(
                new File(root, "managed-" + UUID.randomUUID()).getPath(), Integer.MAX_VALUE);
        assertTrue(scratch.mkdir());

        try {
            DatapackInstall.deleteInstallScratch(scratch, "test datapack install scratch");
            fail("Expected persistent scratch deletion failure");
        } catch (IOException expected) {
            assertTrue(expected.getMessage().contains("Could not remove test datapack install scratch"));
        }

        assertTrue(scratch.exists());
        assertEquals(3, scratch.deleteAttempts());
    }

    @Test
    public void recoveryRejectsFinderMetadataDirectoryInInstallScratch() throws Exception {
        File root = temporaryFolder.newFolder("orphan-install-finder-directory-root");
        File scratch = new File(root, ".iris-datapack-install");
        assertTrue(scratch.mkdirs());
        File metadata = new File(scratch, ".DS_Store");
        assertTrue(metadata.mkdirs());

        try {
            DatapackScratchRecovery.recoverTransactions(root, List.of());
            fail("Expected suspicious Finder metadata to block recovery");
        } catch (IOException expected) {
            assertTrue(expected.getMessage().contains("Suspicious datapack recovery artifact"));
        }
        assertTrue(metadata.isDirectory());
    }

    @Test
    public void recoveryPreservesAndBlocksOnAnUnjournaledInstallBackup() throws Exception {
        File root = temporaryFolder.newFolder("orphan-install-backup-root");
        File scratch = new File(root, ".iris-datapack-install");
        assertTrue(scratch.mkdirs());
        File backup = new File(scratch, "managed-backup-" + UUID.randomUUID());
        assertTrue(backup.mkdirs());
        Files.writeString(new File(backup, "prior.dat").toPath(), "prior", StandardCharsets.UTF_8);

        try {
            DatapackScratchRecovery.recoverTransactions(root, List.of());
            fail("Expected an unjournaled backup to block recovery");
        } catch (IOException expected) {
            assertTrue(expected.getMessage().contains("unjournaled datapack install backup"));
        }
        assertEquals("prior", Files.readString(new File(backup, "prior.dat").toPath(), StandardCharsets.UTF_8));
    }

    @Test
    public void recoveryBoundsTransactionCountBeforeLoadingAnyJournal() throws Exception {
        File root = temporaryFolder.newFolder("transaction-count-bound");
        File transactions = new File(root, ".iris-datapack-transactions");
        assertTrue(transactions.mkdirs());
        File first = null;
        for (int i = 0; i < 1_025; i++) {
            File transaction = new File(transactions, UUID.randomUUID().toString());
            assertTrue(transaction.mkdir());
            if (first == null) {
                first = transaction;
            }
        }

        try {
            DatapackScratchRecovery.recoverTransactions(root, List.of());
            fail("Expected excessive transaction count to be rejected");
        } catch (Exception expected) {
            assertTrue(expected.getMessage().contains("transaction count"));
        }
        assertTrue(first != null && first.exists());
    }

    @Test
    public void recoveryRemovesHarmlessFinderMetadata() throws Exception {
        File root = temporaryFolder.newFolder("transaction-finder-metadata");
        File transactions = new File(root, ".iris-datapack-transactions");
        assertTrue(transactions.mkdirs());
        File metadata = new File(transactions, ".DS_Store");
        Files.writeString(metadata.toPath(), "finder", StandardCharsets.UTF_8);

        assertTrue(DatapackScratchRecovery.recoverTransactions(root, List.of()));

        assertFalse(metadata.exists());
    }

    @Test
    public void recoveryReportsUnchangedWhenNoRecoveryArtifactsExist() throws Exception {
        File root = temporaryFolder.newFolder("unchanged-recovery-root");

        assertFalse(DatapackScratchRecovery.recoverTransactions(root, List.of()));
    }

    @Test
    public void recoveryDeletesOnlyExactlyNamedPendingStagingScratch() throws Exception {
        File root = temporaryFolder.newFolder("pending-staging-recovery-root");
        File staging = new File(root, "staging");
        assertTrue(staging.mkdirs());
        File pending = new File(staging, ".pending-managed-" + UUID.randomUUID());
        assertTrue(pending.mkdirs());
        Files.writeString(new File(pending, ".iris-extract-part.tmp").toPath(), "partial",
                StandardCharsets.UTF_8);
        File lookalike = new File(staging, ".pending-managed-not-a-uuid");
        assertTrue(lookalike.mkdirs());

        DatapackScratchRecovery.recoverTransactions(root, List.of());

        assertFalse(pending.exists());
        assertTrue(lookalike.isDirectory());
    }

    @Test
    public void recoveryRefusesExactlyNamedSymbolicLinkStagingScratch() throws Exception {
        File root = temporaryFolder.newFolder("linked-staging-recovery-root");
        File staging = new File(root, "staging");
        assertTrue(staging.mkdirs());
        File outside = temporaryFolder.newFolder("linked-staging-recovery-outside");
        File linked = new File(staging, ".pending-managed-" + UUID.randomUUID());
        try {
            Files.createSymbolicLink(linked.toPath(), outside.toPath());
        } catch (Exception e) {
            Assume.assumeNoException(e);
        }

        try {
            DatapackScratchRecovery.recoverTransactions(root, List.of());
            fail("Expected symbolic-link staging scratch to be rejected");
        } catch (IOException expected) {
            assertTrue(expected.getMessage().contains("staging scratch artifact"));
        }
        assertTrue(Files.isSymbolicLink(linked.toPath()));
        assertTrue(outside.isDirectory());
    }

    @Test
    public void recoveryRefusesSpecialFilesInsidePendingStagingScratch() throws Exception {
        Path temporaryBase = Path.of("/tmp");
        Assume.assumeTrue(Files.isDirectory(temporaryBase));
        File root = Files.createTempDirectory(temporaryBase, "iris-s-").toFile();
        File staging = new File(root, "staging");
        assertTrue(staging.mkdirs());
        File pending = new File(staging, ".pending-m-" + UUID.randomUUID());
        assertTrue(pending.mkdirs());
        Path socket = new File(pending, "s").toPath();
        try {
            try (ServerSocketChannel channel = ServerSocketChannel.open(StandardProtocolFamily.UNIX)) {
                channel.bind(UnixDomainSocketAddress.of(socket));
                try {
                    DatapackScratchRecovery.recoverTransactions(root, List.of());
                    fail("Expected special staging scratch file to be rejected");
                } catch (IOException expected) {
                    assertTrue(expected.getMessage().contains("unsupported file"));
                }
            }
            assertTrue(pending.isDirectory());
        } catch (UnsupportedOperationException e) {
            Assume.assumeNoException(e);
        } finally {
            Files.deleteIfExists(socket);
            Files.deleteIfExists(pending.toPath());
            Files.deleteIfExists(staging.toPath());
            Files.deleteIfExists(root.toPath());
        }
    }

    @Test
    public void recoveryRestoresTheSoleVerifiedStagingBackupWhenTargetIsMissing() throws Exception {
        File root = temporaryFolder.newFolder("staging-backup-restore-root");
        File staging = new File(root, "staging");
        assertTrue(staging.mkdirs());
        DatapackIngestService.Entry entry = entry("managed", "v1", "1", "sha");
        File target = new File(staging, entry.id);
        writeManagedDatapack(target, entry, "old");
        File backup = new File(staging, ".backup-managed-" + UUID.randomUUID());
        Files.move(target.toPath(), backup.toPath());

        DatapackScratchRecovery.recoverTransactions(root, List.of());

        assertEquals("old", Files.readString(new File(target, "value.txt").toPath(),
                StandardCharsets.UTF_8));
        assertFalse(backup.exists());
    }

    @Test
    public void recoveryRetiresVerifiedStagingBackupBesideAValidTarget() throws Exception {
        File root = temporaryFolder.newFolder("staging-backup-retire-root");
        File staging = new File(root, "staging");
        assertTrue(staging.mkdirs());
        DatapackIngestService.Entry entry = entry("managed", "v2", "2", "sha");
        File target = new File(staging, entry.id);
        File backup = new File(staging, ".backup-managed-" + UUID.randomUUID());
        writeManagedDatapack(target, entry, "new");
        writeManagedDatapack(backup, entry, "old");

        DatapackScratchRecovery.recoverTransactions(root, List.of());

        assertEquals("new", Files.readString(new File(target, "value.txt").toPath(),
                StandardCharsets.UTF_8));
        assertFalse(backup.exists());
    }

    @Test
    public void recoveryPreservesAmbiguousStagingBackups() throws Exception {
        File root = temporaryFolder.newFolder("staging-backup-ambiguous-root");
        File staging = new File(root, "staging");
        assertTrue(staging.mkdirs());
        DatapackIngestService.Entry entry = entry("managed", "v1", "1", "sha");
        File first = new File(staging, ".backup-managed-" + UUID.randomUUID());
        File second = new File(staging, ".backup-managed-" + UUID.randomUUID());
        writeManagedDatapack(first, entry, "first");
        writeManagedDatapack(second, entry, "second");

        try {
            DatapackScratchRecovery.recoverTransactions(root, List.of());
            fail("Expected ambiguous staging backups to be preserved");
        } catch (IOException expected) {
            assertTrue(expected.getMessage().contains("Ambiguous"));
        }
        assertTrue(first.isDirectory());
        assertTrue(second.isDirectory());
        assertFalse(new File(staging, entry.id).exists());
    }

    private static final class DeleteAttemptFile extends File {
        private final int successfulAttempt;
        private int deleteAttempts;

        private DeleteAttemptFile(String pathname, int successfulAttempt) {
            super(pathname);
            this.successfulAttempt = successfulAttempt;
        }

        @Override
        public boolean delete() {
            deleteAttempts++;
            return deleteAttempts >= successfulAttempt && super.delete();
        }

        private int deleteAttempts() {
            return deleteAttempts;
        }
    }
}
