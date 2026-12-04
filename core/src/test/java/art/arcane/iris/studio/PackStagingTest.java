package art.arcane.iris.studio;

import org.junit.Assume;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.IOException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

public class PackStagingTest {
    @Rule
    public TemporaryFolder temporaryFolder = new TemporaryFolder();

    @Test
    public void copiesToStageAndPublishesTheCompletePack() throws IOException {
        Path root = temporaryFolder.newFolder("world").toPath();
        Path source = root.resolve("source");
        Path stage = root.resolve("iris/.pack.installing-test");
        Path target = root.resolve("iris/pack");
        Files.createDirectories(source.resolve("dimensions"));
        Files.writeString(source.resolve("dimensions/example.json"), "{}");
        Files.writeString(source.resolve("dimensions/.hidden.json"), "{}");
        Files.createDirectories(source.resolve(".iris/schema"));
        Files.createDirectories(source.resolve(".git/objects"));
        Files.writeString(source.resolve(".iris/schema/generated.json"), "{}");
        Files.writeString(source.resolve(".git/objects/blob"), "metadata");
        Files.writeString(source.resolve("source.code-workspace"), "{}");
        Files.createDirectories(stage);

        PackStaging.copyPackTree(source, stage);
        assertFalse(Files.exists(target));
        PackStaging.publishWithoutReplacing(stage, target);

        assertFalse(Files.exists(stage));
        assertTrue(Files.isRegularFile(target.resolve("dimensions/example.json")));
        assertTrue(Files.isRegularFile(target.resolve("dimensions/.hidden.json")));
        assertFalse(Files.exists(target.resolve(".iris")));
        assertFalse(Files.exists(target.resolve(".git")));
        assertFalse(Files.exists(target.resolve("source.code-workspace")));
    }

    @Test
    public void existingPartialTargetIsNeverReplacedOrMerged() throws IOException {
        Path root = temporaryFolder.newFolder("existing-world").toPath();
        Path stage = root.resolve("iris/.pack.installing-test");
        Path target = root.resolve("iris/pack");
        Files.createDirectories(stage);
        Files.writeString(stage.resolve("new.txt"), "new");
        Files.createDirectories(target);
        Files.writeString(target.resolve("sentinel.txt"), "keep");

        assertThrows(FileAlreadyExistsException.class, () -> PackStaging.publishWithoutReplacing(stage, target));

        assertEquals("keep", Files.readString(target.resolve("sentinel.txt")));
        assertFalse(Files.exists(target.resolve("new.txt")));
        assertTrue(Files.exists(stage.resolve("new.txt")));
    }

    @Test
    public void symbolicLinksInSourceAreRejectedBeforePublish() throws IOException {
        Path root = temporaryFolder.newFolder("linked-source").toPath();
        Path source = root.resolve("source");
        Path stage = root.resolve("stage");
        Path outside = root.resolve("outside.txt");
        Files.createDirectories(source);
        Files.createDirectories(stage);
        Files.writeString(outside, "outside");
        try {
            Files.createSymbolicLink(source.resolve("link.txt"), outside);
        } catch (IOException | UnsupportedOperationException e) {
            Assume.assumeNoException(e);
        }

        assertThrows(IOException.class, () -> PackStaging.copyPackTree(source, stage));
        assertFalse(Files.exists(stage.resolve("link.txt")));
    }

    @Test
    public void rootPackSymlinkResolvesWhileNestedLinksRemainRejected() throws IOException {
        Path root = temporaryFolder.newFolder("linked-pack-root").toPath();
        Path source = root.resolve("source");
        Path linkedSource = root.resolve("linked_source");
        Path stage = root.resolve("stage");
        Files.createDirectories(source.resolve("dimensions"));
        Files.writeString(source.resolve("dimensions/example.json"), "{}");
        Files.createDirectories(stage);
        try {
            Files.createSymbolicLink(linkedSource, source);
        } catch (IOException | UnsupportedOperationException e) {
            Assume.assumeNoException(e);
        }

        Path resolved = PackStaging.resolveSafeSource(linkedSource.toFile());
        PackStaging.copyPackTree(resolved, stage);

        assertEquals(source.toRealPath(), resolved);
        assertTrue(Files.isRegularFile(stage.resolve("dimensions/example.json")));
    }

    @Test
    public void copyRejectsAnInstallationStageInsideTheSource() throws IOException {
        Path source = temporaryFolder.newFolder("overlapping-copy").toPath();
        Path stage = source.resolve("nested-stage");
        Files.writeString(source.resolve("pack.txt"), "source");

        IOException failure = assertThrows(
                IOException.class,
                () -> PackStaging.copyPackTree(source, stage));

        assertTrue(failure.getMessage().contains("overlap"));
        assertFalse(Files.exists(stage));
        assertEquals("source", Files.readString(source.resolve("pack.txt")));
    }

    @Test
    public void copyRejectsASymbolicInstallationStage() throws IOException {
        Path root = temporaryFolder.newFolder("linked-copy-stage").toPath();
        Path source = root.resolve("source");
        Path outside = root.resolve("outside");
        Path stage = root.resolve("stage");
        Files.createDirectories(source);
        Files.createDirectories(outside);
        Files.writeString(source.resolve("pack.txt"), "source");
        try {
            Files.createSymbolicLink(stage, outside);
        } catch (IOException | UnsupportedOperationException exception) {
            Assume.assumeNoException(exception);
        }

        IOException failure = assertThrows(
                IOException.class,
                () -> PackStaging.copyPackTree(source, stage));

        assertTrue(failure.getMessage().contains("symbolic link"));
        assertFalse(Files.exists(outside.resolve("pack.txt")));
    }
}
