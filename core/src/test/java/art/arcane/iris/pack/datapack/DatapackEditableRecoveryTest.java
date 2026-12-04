package art.arcane.iris.pack.datapack;

import art.arcane.iris.structure.authoring.StructureKey;
import art.arcane.iris.structure.authoring.StructureRecoveryResult;
import art.arcane.iris.structure.authoring.StructureSource;
import art.arcane.iris.structure.authoring.StructureTransactionWriter;
import art.arcane.iris.structure.authoring.StructureWriteMode;
import art.arcane.iris.structure.authoring.StructureWriteResult;
import org.junit.Test;
import org.junit.Assume;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

public class DatapackEditableRecoveryTest extends DatapackIngestSupport {
    @Test
    public void recoveryRejectsEditableParticipantsOutsideManifestPackRoots() throws Exception {
        File root = temporaryFolder.newFolder("editable-root-validation");
        File allowed = temporaryFolder.newFolder("editable-allowed");
        File arbitrary = temporaryFolder.newFolder("editable-arbitrary");
        DatapackIngestService.Entry entry = entry("managed", "v1", "1", "sha");
        entry.importedTargets.put(allowed.getAbsolutePath(), "revision");
        entry.importedBundles.put(allowed.getAbsolutePath(), Map.of("iris:owned", "example:owned"));
        writeManifest(root, entry);
        Map<String, Object> editable = new LinkedHashMap<>();
        editable.put("packRoot", arbitrary.getAbsolutePath());
        editable.put("transactionId", UUID.randomUUID().toString());
        editable.put("claimId", UUID.randomUUID().toString());
        File transaction = writeCoordinator(root, "REMOVE", "PUBLISHING", entry, true,
                List.of(), List.of(editable));

        try {
            DatapackScratchRecovery.recoverTransactions(root, List.of());
            fail("Expected an arbitrary editable pack root to be rejected");
        } catch (Exception expected) {
            assertTrue(expected.getMessage().contains("editable pack root"));
        }
        assertTrue(transaction.exists());
    }

    @Test
    public void recoveryRejectsAScratchRootReplacedByASymbolicLink() throws Exception {
        File root = temporaryFolder.newFolder("scratch-link-recovery-root");
        File world = temporaryFolder.newFolder("scratch-link-recovery-world");
        DatapackIngestService.Entry original = entry("managed", "v1", "1", "old-sha");
        DatapackIngestService.Entry desired = entry("managed", "v2", "2", "new-sha");
        writeManifest(root, original);
        File target = new File(world, desired.id);
        writeManagedDatapack(target, original, "old");
        String originalHash = ownershipHash(target);
        File scratch = new File(world.getParentFile(), ".iris-datapack-install");
        assertTrue(scratch.mkdirs());
        File pending = new File(scratch, "managed-pending-link");
        File backup = new File(scratch, "managed-backup-link");
        writeManagedDatapack(pending, desired, "new");
        String desiredHash = ownershipHash(pending);
        Map<String, Object> directory = installDirectory(target, pending, backup, true, originalHash, desiredHash);
        File transaction = writeCoordinator(root, "INSTALL", "PUBLISHING", desired, false,
                List.of(directory), List.of());
        File preservedScratch = new File(world.getParentFile(), "preserved-scratch");
        Files.move(scratch.toPath(), preservedScratch.toPath());
        try {
            Files.createSymbolicLink(scratch.toPath(), preservedScratch.toPath());
        } catch (Exception e) {
            Assume.assumeNoException(e);
        }

        try {
            DatapackScratchRecovery.recoverTransactions(root, List.of(world));
            fail("Expected a replaced scratch root to be rejected");
        } catch (Exception expected) {
            assertTrue(expected.getMessage().contains("scratch root"));
        }
        assertEquals("old", Files.readString(new File(target, "value.txt").toPath(), StandardCharsets.UTF_8));
        assertEquals("new", Files.readString(new File(preservedScratch, "managed-pending-link/value.txt").toPath(),
                StandardCharsets.UTF_8));
        assertTrue(transaction.exists());
    }

    @Test
    public void recoveryRejectsMalformedDirectoryParticipantPathsAsIoFailures() throws Exception {
        String invalidPath = String.valueOf((char) 0);
        for (String field : List.of("target", "targetRoot", "scratchRoot", "backup", "pending")) {
            File root = temporaryFolder.newFolder("invalid-directory-path-" + field);
            File world = temporaryFolder.newFolder(
                    "invalid-directory-container-" + field,
                    "datapacks"
            );
            DatapackIngestService.Entry original = entry("managed", "v1", "1", "old-sha");
            DatapackIngestService.Entry desired = entry("managed", "v2", "2", "new-sha");
            writeManifest(root, original);
            File target = new File(world, desired.id);
            writeManagedDatapack(target, original, "old");
            String originalHash = ownershipHash(target);
            File scratch = new File(world.getParentFile(), ".iris-datapack-install");
            assertTrue(scratch.mkdirs());
            File pending = new File(scratch, "managed-pending-" + field);
            File backup = new File(scratch, "managed-backup-" + field);
            writeManagedDatapack(pending, desired, "new");
            String desiredHash = ownershipHash(pending);
            Map<String, Object> directory = installDirectory(
                    target,
                    pending,
                    backup,
                    true,
                    originalHash,
                    desiredHash
            );
            directory.put(field, invalidPath);
            File transaction = writeCoordinator(root, "INSTALL", "PUBLISHING", desired, false,
                    List.of(directory), List.of());

            try {
                DatapackScratchRecovery.recoverTransactions(root, List.of(world));
                fail("Expected malformed " + field + " path to be rejected");
            } catch (IOException expected) {
                assertTrue(expected.getMessage().contains("path"));
            }
            assertEquals("old", Files.readString(new File(target, "value.txt").toPath(),
                    StandardCharsets.UTF_8));
            assertTrue(transaction.exists());
        }
    }

    @Test
    public void recoveryRejectsMalformedEditablePackRootsAsIoFailures() throws Exception {
        File root = temporaryFolder.newFolder("invalid-editable-path-root");
        File allowed = temporaryFolder.newFolder("invalid-editable-path-allowed");
        DatapackIngestService.Entry entry = entry("managed", "v1", "1", "sha");
        entry.importedTargets.put(allowed.getAbsolutePath(), "revision");
        entry.importedBundles.put(allowed.getAbsolutePath(), Map.of("iris:owned", "example:owned"));
        writeManifest(root, entry);
        Map<String, Object> editable = new LinkedHashMap<>();
        editable.put("packRoot", String.valueOf((char) 0));
        editable.put("transactionId", UUID.randomUUID().toString());
        editable.put("claimId", UUID.randomUUID().toString());
        File transaction = writeCoordinator(root, "REMOVE", "PUBLISHING", entry, true,
                List.of(), List.of(editable));

        try {
            DatapackScratchRecovery.recoverTransactions(root, List.of());
            fail("Expected malformed editable pack root to be rejected");
        } catch (IOException expected) {
            assertTrue(expected.getMessage().contains("editable pack root path"));
        }
        assertTrue(transaction.exists());
    }

    @Test
    public void genericStructureRecoveryDefersToTheDatapackCoordinator() throws Exception {
        File root = temporaryFolder.newFolder("coordinator-first-order-root");
        File editablePack = temporaryFolder.newFolder("coordinator-first-order-editable");
        StructureKey targetKey = StructureKey.parse("iris:owned");
        StructureKey sourceKey = StructureKey.parse("example:owned");
        StructureTransactionWriter writer = new StructureTransactionWriter(editablePack.toPath());
        StructureWriteResult write = writer.writeManagedDatapack(
                importedBundle(targetKey, sourceKey, "owned"),
                StructureWriteMode.ADD_ONLY
        );
        assertEquals(StructureWriteResult.Status.ADDED, write.status());
        StructureTransactionWriter.PreparedRemoval removal = writer.prepareOwnedRemovals(List.of(
                new StructureTransactionWriter.OwnedRemoval(
                        targetKey,
                        StructureSource.Kind.DATAPACK,
                        sourceKey,
                        Optional.empty(),
                        Optional.empty()
                )
        ));
        StructureTransactionWriter.PreparedRemovalToken token = removal.recoveryToken().orElseThrow();
        DatapackIngestService.Entry entry = entry("managed", "v1", "1", "sha");
        entry.importedTargets.put(token.packRoot().toString(), "revision");
        entry.importedBundles.put(token.packRoot().toString(), Map.of("iris:owned", "example:owned"));
        writeManifest(root, entry);
        UUID claimId = UUID.randomUUID();
        Map<String, Object> editable = editableParticipant(token, claimId);
        File transaction = writeCoordinator(root, "REMOVE", "PUBLISHING", entry, true,
                List.of(), List.of(editable));
        UUID coordinatorId = UUID.fromString(transaction.getName());
        removal.claimRecoveryOwner(new StructureTransactionWriter.RecoveryOwner(
                transaction.toPath(), coordinatorId, claimId));
        removal.leaveForRecovery();

        StructureRecoveryResult genericRecovery = new StructureTransactionWriter(editablePack.toPath())
                .recoverIncompleteTransactions();

        assertFalse(genericRecovery.successful());
        assertFalse(Files.exists(new File(editablePack, "objects/owned.iob").toPath()));
        DatapackScratchRecovery.recoverTransactions(root, List.of());
        assertEquals("owned", Files.readString(new File(editablePack, "objects/owned.iob").toPath(),
                StandardCharsets.UTF_8));
        assertFalse(transaction.exists());
    }

    @Test
    public void datapackRecoveryCanResolveAClaimBeforeGenericStructureRecoveryRuns() throws Exception {
        File root = temporaryFolder.newFolder("datapack-first-order-root");
        File editablePack = temporaryFolder.newFolder("datapack-first-order-editable");
        StructureKey targetKey = StructureKey.parse("iris:owned");
        StructureKey sourceKey = StructureKey.parse("example:owned");
        StructureTransactionWriter writer = new StructureTransactionWriter(editablePack.toPath());
        StructureWriteResult write = writer.writeManagedDatapack(
                importedBundle(targetKey, sourceKey, "owned"),
                StructureWriteMode.ADD_ONLY
        );
        assertEquals(StructureWriteResult.Status.ADDED, write.status());
        StructureTransactionWriter.PreparedRemoval removal = writer.prepareOwnedRemovals(List.of(
                new StructureTransactionWriter.OwnedRemoval(
                        targetKey,
                        StructureSource.Kind.DATAPACK,
                        sourceKey,
                        Optional.empty(),
                        Optional.empty()
                )
        ));
        StructureTransactionWriter.PreparedRemovalToken token = removal.recoveryToken().orElseThrow();
        DatapackIngestService.Entry entry = entry("managed", "v1", "1", "sha");
        entry.importedTargets.put(token.packRoot().toString(), "revision");
        entry.importedBundles.put(token.packRoot().toString(), Map.of("iris:owned", "example:owned"));
        writeManifest(root, entry);
        UUID claimId = UUID.randomUUID();
        Map<String, Object> editable = editableParticipant(token, claimId);
        File transaction = writeCoordinator(root, "REMOVE", "PUBLISHING", entry, true,
                List.of(), List.of(editable));
        UUID coordinatorId = UUID.fromString(transaction.getName());
        removal.claimRecoveryOwner(new StructureTransactionWriter.RecoveryOwner(
                transaction.toPath(), coordinatorId, claimId));
        removal.leaveForRecovery();

        DatapackScratchRecovery.recoverTransactions(root, List.of());
        StructureRecoveryResult genericRecovery = new StructureTransactionWriter(editablePack.toPath())
                .recoverIncompleteTransactions();

        assertTrue(genericRecovery.successful());
        assertEquals("owned", Files.readString(new File(editablePack, "objects/owned.iob").toPath(),
                StandardCharsets.UTF_8));
        assertFalse(transaction.exists());
    }

    @Test
    public void publishedRemovalWalAuthorizesClaimedEditableRecoveryAfterManifestCommit() throws Exception {
        EditableRecoveryFixture fixture = editableRecoveryFixture(
                "wal-committed-removal",
                "REMOVE",
                "PUBLISHED",
                false,
                true,
                true
        );

        DatapackScratchRecovery.recoverTransactions(fixture.root(), List.of());

        assertFalse(fixture.coordinator().exists());
        assertFalse(Files.exists(new File(fixture.editablePack(), "objects/owned.iob").toPath()));
        assertTrue(new StructureTransactionWriter(fixture.editablePack().toPath())
                .recoverIncompleteTransactions().successful());
    }

    @Test
    public void preparedRemovalWalCannotAuthorizeEditableRecoveryWithoutTheManifest() throws Exception {
        EditableRecoveryFixture fixture = editableRecoveryFixture(
                "wal-prepared-removal",
                "REMOVE",
                "PREPARED",
                false,
                true,
                true
        );

        assertRecoveryRejected(fixture, "authority");
    }

    @Test
    public void installWalCannotAuthorizeAnEditableRemoval() throws Exception {
        EditableRecoveryFixture fixture = editableRecoveryFixture(
                "wal-install",
                "INSTALL",
                "PUBLISHED",
                false,
                true,
                true
        );

        assertRecoveryRejected(fixture, "editable participants");
    }

    @Test
    public void unclaimedPublishedRemovalWalCannotAuthorizeEditableRecovery() throws Exception {
        EditableRecoveryFixture fixture = editableRecoveryFixture(
                "wal-unclaimed-removal",
                "REMOVE",
                "PUBLISHED",
                false,
                false,
                true
        );

        assertRecoveryRejected(fixture, "recovery claim");
    }

    @Test
    public void mismatchedPublishedRemovalClaimCannotAuthorizeEditableRecovery() throws Exception {
        EditableRecoveryFixture fixture = editableRecoveryFixture(
                "wal-mismatched-removal",
                "REMOVE",
                "PUBLISHED",
                false,
                true,
                false
        );

        assertRecoveryRejected(fixture, "does not match");
    }

    @Test
    public void changedPreparedRemovalBackupCannotGainWalAuthority() throws Exception {
        EditableRecoveryFixture fixture = editableRecoveryFixture(
                "wal-changed-removal",
                "REMOVE",
                "PUBLISHED",
                false,
                true,
                true
        );
        Files.writeString(fixture.backup(), "changed", StandardCharsets.UTF_8);

        assertRecoveryRejected(fixture, "hash mismatch");
    }

    private Map<String, Object> editableParticipant(
            StructureTransactionWriter.PreparedRemovalToken token,
            UUID claimId
    ) {
        Map<String, Object> editable = new LinkedHashMap<>();
        editable.put("packRoot", token.packRoot().toString());
        editable.put("transactionId", token.transactionId().toString());
        editable.put("claimId", claimId.toString());
        return editable;
    }

    private EditableRecoveryFixture editableRecoveryFixture(
            String name,
            String operation,
            String phase,
            boolean manifestPresent,
            boolean writeClaim,
            boolean matchingClaim
    ) throws Exception {
        File root = temporaryFolder.newFolder(name + "-root");
        File editablePack = temporaryFolder.newFolder(name + "-editable");
        StructureKey targetKey = StructureKey.parse("iris:owned");
        StructureKey sourceKey = StructureKey.parse("example:owned");
        StructureTransactionWriter writer = new StructureTransactionWriter(editablePack.toPath());
        StructureWriteResult write = writer.writeManagedDatapack(
                importedBundle(targetKey, sourceKey, "owned"),
                StructureWriteMode.ADD_ONLY
        );
        assertEquals(StructureWriteResult.Status.ADDED, write.status());
        StructureTransactionWriter.PreparedRemoval removal = writer.prepareOwnedRemovals(List.of(
                new StructureTransactionWriter.OwnedRemoval(
                        targetKey,
                        StructureSource.Kind.DATAPACK,
                        sourceKey,
                        Optional.empty(),
                        Optional.empty()
                )
        ));
        StructureTransactionWriter.PreparedRemovalToken token = removal.recoveryToken().orElseThrow();
        DatapackIngestService.Entry entry = entry("managed", "v1", "1", "sha");
        entry.importedTargets.put(token.packRoot().toString(), "revision");
        entry.importedBundles.put(token.packRoot().toString(), Map.of("iris:owned", "example:owned"));
        writeManifest(root, manifestPresent ? entry : null);
        UUID journalClaimId = UUID.randomUUID();
        Map<String, Object> editable = editableParticipant(token, journalClaimId);
        File coordinator = writeCoordinator(root, operation, phase, entry, true,
                List.of(), List.of(editable));
        if (writeClaim) {
            UUID actualClaimId = matchingClaim ? journalClaimId : UUID.randomUUID();
            removal.claimRecoveryOwner(new StructureTransactionWriter.RecoveryOwner(
                    coordinator.toPath(),
                    UUID.fromString(coordinator.getName()),
                    actualClaimId
            ));
        }
        removal.leaveForRecovery();
        Path backup = new File(
                editablePack,
                ".iris/structure-staging/" + token.transactionId() + "/backup/objects/owned.iob"
        ).toPath();
        return new EditableRecoveryFixture(root, editablePack, coordinator, backup);
    }

    private void assertRecoveryRejected(EditableRecoveryFixture fixture, String expectedMessage) throws Exception {
        try {
            DatapackScratchRecovery.recoverTransactions(fixture.root(), List.of());
            fail("Expected editable recovery to be rejected");
        } catch (IOException expected) {
            assertTrue(expected.getMessage().contains(expectedMessage));
        }
        assertTrue(fixture.coordinator().exists());
        assertTrue(Files.exists(fixture.backup()));
        assertFalse(Files.exists(new File(fixture.editablePack(), "objects/owned.iob").toPath()));
    }

    private record EditableRecoveryFixture(
            File root,
            File editablePack,
            File coordinator,
            Path backup
    ) {
    }
}
