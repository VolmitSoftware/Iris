package art.arcane.iris.pack.datapack;

import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;

public class DatapackCoordinatorJournalValidationTest extends DatapackIngestSupport {
    @Test
    public void acceptsAJournalWithoutParticipants() throws Exception {
        Fixture fixture = fixture(CoordinatorOperation.INSTALL, CoordinatorPhase.PREPARED);

        fixture.validate(List.of());
    }

    @Test
    public void rejectsAnIncompleteJournal() throws Exception {
        Fixture fixture = fixture(CoordinatorOperation.INSTALL, CoordinatorPhase.PREPARED);
        fixture.journal.url = null;

        assertRejected("Incomplete datapack transaction journal at " + fixture.transactionRoot, fixture);
    }

    @Test
    public void rejectsAnotherSchema() throws Exception {
        Fixture fixture = fixture(CoordinatorOperation.INSTALL, CoordinatorPhase.PREPARED);
        fixture.journal.schemaVersion = DatapackTransactions.TRANSACTION_SCHEMA + 1;

        assertRejected("Incomplete datapack transaction journal at " + fixture.transactionRoot, fixture);
    }

    @Test
    public void rejectsATransactionIdThatIsNotAUuid() throws Exception {
        Fixture fixture = fixture(CoordinatorOperation.INSTALL, CoordinatorPhase.PREPARED);
        fixture.journal.transactionId = "not-a-uuid";

        assertRejected("Invalid datapack transaction id not-a-uuid", fixture);
    }

    @Test
    public void rejectsATransactionIdOutsideItsDirectory() throws Exception {
        Fixture fixture = fixture(CoordinatorOperation.INSTALL, CoordinatorPhase.PREPARED);
        fixture.journal.transactionId = UUID.randomUUID().toString();

        assertRejected("Datapack transaction id does not match its directory", fixture);
    }

    @Test
    public void rejectsAReservedOrUnsanitizedEntryId() throws Exception {
        Fixture reserved = fixture(CoordinatorOperation.INSTALL, CoordinatorPhase.PREPARED);
        reserved.journal.id = "iris";
        Fixture unsanitized = fixture(CoordinatorOperation.INSTALL, CoordinatorPhase.PREPARED);
        unsanitized.journal.id = "Managed Pack";

        assertRejected("Invalid datapack transaction entry id iris", reserved);
        assertRejected("Invalid datapack transaction entry id Managed Pack", unsanitized);
    }

    @Test
    public void rejectsMoreDirectoriesThanTargets() throws Exception {
        Fixture fixture = fixture(CoordinatorOperation.INSTALL, CoordinatorPhase.PREPARED);
        fixture.journal.directories.add(new CoordinatorDirectory());
        fixture.journal.directories.add(new CoordinatorDirectory());

        assertRejected("Datapack transaction journal contains too many participants", fixture);
    }

    @Test
    public void rejectsEditableParticipantsInAnInstall() throws Exception {
        Fixture fixture = fixture(CoordinatorOperation.INSTALL, CoordinatorPhase.PREPARED);
        fixture.journal.editables.add(editable(temporaryFolder.newFolder("install-pack")));

        assertRejected("Datapack install transaction unexpectedly contains editable participants", fixture);
    }

    @Test
    public void rejectsIncompleteOrDuplicateEditables() throws Exception {
        File pack = temporaryFolder.newFolder("duplicate-pack");
        Fixture incomplete = fixture(CoordinatorOperation.REMOVE, CoordinatorPhase.PUBLISHED);
        CoordinatorEditable unclaimed = editable(pack);
        unclaimed.claimId = null;
        incomplete.journal.editables.add(unclaimed);
        Fixture duplicate = fixture(CoordinatorOperation.REMOVE, CoordinatorPhase.COMMITTED);
        duplicate.journal.editables.add(editable(pack));
        duplicate.journal.editables.add(editable(pack));

        assertRejected("Invalid duplicate editable participant in datapack transaction", incomplete);
        assertRejected("Invalid duplicate editable participant in datapack transaction", duplicate);
    }

    @Test
    public void rejectsAnEditablePackRootWithoutAuthority() throws Exception {
        File pack = temporaryFolder.newFolder("unowned-pack");
        Fixture fixture = fixture(CoordinatorOperation.REMOVE, CoordinatorPhase.PUBLISHED);
        fixture.journal.editables.add(editable(pack));
        DatapackIngestService.Entry committed = entry("managed", "v1", "1", "sha");
        fixture.manifest.entries.add(committed);

        assertRejected("Invalid editable pack root in datapack transaction: " + pack.toPath().toRealPath(), fixture);
    }

    @Test
    public void rejectsAnEditableRecoveryIdentityThatIsNotAUuid() throws Exception {
        Fixture fixture = fixture(CoordinatorOperation.REMOVE, CoordinatorPhase.PUBLISHED);
        CoordinatorEditable editable = editable(temporaryFolder.newFolder("identity-pack"));
        editable.transactionId = "not-a-uuid";
        fixture.journal.editables.add(editable);

        assertRejected("Invalid editable transaction recovery identity", fixture);
    }

    @Test
    public void rejectsEditableRecoveryDataThatDisappearedBeforeCommit() throws Exception {
        Fixture fixture = fixture(CoordinatorOperation.REMOVE, CoordinatorPhase.PUBLISHED);
        fixture.journal.editables.add(editable(temporaryFolder.newFolder("missing-recovery-pack")));

        assertRejected("Editable structure recovery data disappeared before commit", fixture);
    }

    @Test
    public void acceptsMissingEditableRecoveryDataOnceCommitted() throws Exception {
        File pack = temporaryFolder.newFolder("committed-pack");
        Fixture fixture = fixture(CoordinatorOperation.REMOVE, CoordinatorPhase.COMMITTED);
        fixture.journal.editables.add(editable(pack));

        fixture.validate(List.of());
    }

    private Fixture fixture(CoordinatorOperation operation, CoordinatorPhase phase) throws IOException {
        File root = temporaryFolder.newFolder();
        UUID transactionId = UUID.randomUUID();
        Path transactionRoot = new File(new File(root, DatapackTransactions.TRANSACTION_DIRECTORY), transactionId.toString())
                .toPath().toAbsolutePath().normalize();
        Files.createDirectories(transactionRoot);
        CoordinatorJournal journal = DatapackTransactions.newCoordinatorJournal(operation, entry("managed", "v1", "1", "sha"), false);
        journal.transactionId = transactionId.toString();
        journal.phase = phase;
        return new Fixture(root, transactionRoot, journal, new Manifest());
    }

    private static CoordinatorEditable editable(File pack) throws IOException {
        CoordinatorEditable editable = new CoordinatorEditable();
        editable.packRoot = pack.toPath().toRealPath().toString();
        editable.transactionId = UUID.randomUUID().toString();
        editable.claimId = UUID.randomUUID().toString();
        return editable;
    }

    private static void assertRejected(String message, Fixture fixture) {
        IOException rejected = assertThrows(IOException.class, () -> fixture.validate(List.of()));
        assertEquals(message, rejected.getMessage());
    }

    private record Fixture(File root, Path transactionRoot, CoordinatorJournal journal, Manifest manifest) {
        void validate(List<File> worldFolders) throws IOException {
            DatapackTransactions.validateCoordinatorJournal(root, worldFolders, manifest, transactionRoot, journal);
        }
    }
}
