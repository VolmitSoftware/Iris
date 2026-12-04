package art.arcane.iris.pack.datapack;

import org.junit.Test;
import org.junit.function.ThrowingRunnable;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

public class DatapackCoordinatorDirectoryValidationTest extends DatapackIngestSupport {
    @Test
    public void acceptsAnInstallParticipantInsideItsRoots() throws Exception {
        World world = world("valid-install");

        world.validate(world.install(), CoordinatorOperation.INSTALL);
    }

    @Test
    public void acceptsARemovalWhoseBackupAlreadyMovedIntoScratch() throws Exception {
        World world = world("moved-removal");
        CoordinatorDirectory directory = world.removal();
        assertTrue(world.removeScratch().mkdirs());
        Files.createDirectory(Path.of(directory.backup));
        directory.scratchRoot = world.removeScratch().toPath().toRealPath().toString();
        directory.scratchRootIdentity = DatapackSupport.directoryIdentity(world.removeScratch());

        world.validate(directory, CoordinatorOperation.REMOVE);
    }

    @Test
    public void rejectsAnIncompleteParticipant() throws Exception {
        World world = world("incomplete");
        CoordinatorDirectory directory = world.install();
        directory.desiredIdentity = null;

        assertRejected("Incomplete directory participant in datapack transaction",
                () -> world.validate(directory, CoordinatorOperation.INSTALL));
    }

    @Test
    public void rejectsTargetsOutsideTheRootsOrRepeated() throws Exception {
        World world = world("outside");
        CoordinatorDirectory outside = world.install();
        outside.target = new File(world.folder, "other").getAbsolutePath();
        Set<Path> seenTargets = new HashSet<>();
        world.validate(world.install(), CoordinatorOperation.INSTALL, seenTargets, new HashSet<>());

        assertRejected("Datapack transaction target is outside its configured roots: " + Path.of(outside.target),
                () -> world.validate(outside, CoordinatorOperation.INSTALL));
        assertRejected("Datapack transaction target is outside its configured roots: " + world.target().toPath(),
                () -> world.validate(world.install(), CoordinatorOperation.INSTALL, seenTargets, new HashSet<>()));
    }

    @Test
    public void rejectsATargetAliasedThroughAnotherRoot() throws Exception {
        World first = world("alias-first");
        World second = world("alias-second");
        CoordinatorDirectory aliased = second.install();
        aliased.targetRoot = first.directory().targetRoot;
        Set<Path> allowed = Set.of(first.target().toPath(), second.target().toPath());
        Set<Path> seenIdentities = new HashSet<>();
        DatapackCoordinatorResolution.validateCoordinatorDirectory(
                first.install(), CoordinatorOperation.INSTALL, allowed, new HashSet<>(), seenIdentities);

        assertRejected("Aliased datapack transaction target " + second.target().toPath(),
                () -> DatapackCoordinatorResolution.validateCoordinatorDirectory(
                        aliased, CoordinatorOperation.INSTALL, allowed, new HashSet<>(), seenIdentities));
    }

    @Test
    public void rejectsAMissingTargetRoot() throws Exception {
        World world = world("missing-root");
        CoordinatorDirectory directory = world.install();
        Files.delete(world.folder.toPath());

        assertRejected("Missing datapack target root " + world.folder.toPath(),
                () -> world.validate(directory, CoordinatorOperation.INSTALL));
    }

    @Test
    public void rejectsABackupOutsideTheOperationScratch() throws Exception {
        World world = world("backup");
        CoordinatorDirectory directory = world.install();
        directory.backup = new File(world.removeScratch(), "managed-backup").getAbsolutePath();

        assertRejected("Invalid datapack transaction backup path " + Path.of(directory.backup),
                () -> world.validate(directory, CoordinatorOperation.INSTALL));
    }

    @Test
    public void requiresAPendingDirectoryInsideTheInstallScratch() throws Exception {
        World world = world("pending");
        CoordinatorDirectory missing = world.install();
        missing.pending = " ";
        CoordinatorDirectory outside = world.install();
        outside.pending = new File(world.folder, "managed-pending").getAbsolutePath();

        assertRejected("Install transaction is missing its pending directory",
                () -> world.validate(missing, CoordinatorOperation.INSTALL));
        assertRejected("Invalid datapack transaction pending path " + Path.of(outside.pending),
                () -> world.validate(outside, CoordinatorOperation.INSTALL));
    }

    @Test
    public void rejectsAPendingDirectoryInARemoval() throws Exception {
        World world = world("removal-pending");
        CoordinatorDirectory directory = world.removal();
        directory.pending = new File(world.removeScratch(), "managed-pending").getAbsolutePath();

        assertRejected("Removal transaction unexpectedly contains a pending directory",
                () -> world.validate(directory, CoordinatorOperation.REMOVE));
    }

    @Test
    public void rejectsAChangedScratchRootOnceScratchExists() throws Exception {
        World world = world("changed-scratch");
        CoordinatorDirectory directory = world.install();
        assertTrue(world.installScratch().mkdirs());
        Files.createDirectory(Path.of(directory.pending));
        directory.scratchRoot = world.folder.toPath().toRealPath().toString();

        assertRejected("Changed or unsafe datapack transaction scratch root " + world.installScratch().toPath(),
                () -> world.validate(directory, CoordinatorOperation.INSTALL));
    }

    private World world(String name) throws IOException {
        File parent = temporaryFolder.newFolder(name).toPath().toRealPath().toFile();
        File folder = new File(parent, "datapacks");
        assertTrue(folder.mkdir());
        return new World(parent, folder);
    }

    private static void assertRejected(String message, ThrowingRunnable validation) {
        IOException rejected = assertThrows(IOException.class, validation);
        assertEquals(message, rejected.getMessage());
    }

    private record World(File parent, File folder) {
        File target() {
            return new File(folder, "managed");
        }

        File installScratch() {
            return new File(parent, ".iris-datapack-install");
        }

        File removeScratch() {
            return new File(parent, ".iris-datapack-remove");
        }

        CoordinatorDirectory directory() throws IOException {
            CoordinatorDirectory directory = new CoordinatorDirectory();
            directory.target = target().getAbsolutePath();
            directory.originalHash = "";
            directory.desiredHash = "desired";
            directory.originalMarkerHash = "absent";
            directory.desiredMarkerHash = "marker";
            directory.originalIdentity = "";
            directory.desiredIdentity = "identity";
            directory.targetRoot = folder.toPath().toRealPath().toString();
            directory.targetRootIdentity = DatapackSupport.directoryIdentity(folder);
            directory.scratchRoot = "";
            directory.scratchRootIdentity = "";
            return directory;
        }

        CoordinatorDirectory install() throws IOException {
            CoordinatorDirectory directory = directory();
            directory.pending = new File(installScratch(), "managed-pending").getAbsolutePath();
            directory.backup = new File(installScratch(), "managed-backup").getAbsolutePath();
            return directory;
        }

        CoordinatorDirectory removal() throws IOException {
            CoordinatorDirectory directory = directory();
            directory.pending = "";
            directory.backup = new File(removeScratch(), "managed-backup").getAbsolutePath();
            return directory;
        }

        void validate(CoordinatorDirectory directory, CoordinatorOperation operation) throws IOException {
            validate(directory, operation, new HashSet<>(), new HashSet<>());
        }

        void validate(CoordinatorDirectory directory, CoordinatorOperation operation, Set<Path> seenTargets,
                      Set<Path> seenIdentities) throws IOException {
            DatapackCoordinatorResolution.validateCoordinatorDirectory(
                    directory, operation, Set.of(target().toPath()), seenTargets, seenIdentities);
        }
    }
}
