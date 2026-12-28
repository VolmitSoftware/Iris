package art.arcane.iris.studio.editor;

import art.arcane.iris.pack.AtomicDirectoryPublisher;
import art.arcane.iris.pack.PackValidationRegistry;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** Each test leaves what a server leaves that dies in the middle of a change. */
public class UnfinishedChangeTest {
    private static final Set<String> FILES = Set.of("biomes/starter.json", "biomes/unused.json", "biomes/ridge/cold.json");

    @Rule public TemporaryFolder temporary = new TemporaryFolder();
    private final EditorBench.Host host = new EditorBench.Host();
    private Path packs;
    private Path root;
    private Path next;
    private Path backup;
    private PlainPack pack;
    private PackManifest before;

    @Before public void prepare() throws IOException {
        packs = temporary.newFolder("packs").toPath().toRealPath();
        pack = new PlainPack(packs);
        root = pack.root;
        before = PackReader.fresh(pack.source);
        next = Files.createDirectory(packs.resolve(".studio-ready-1"));
        EditorApply.copy(root, next);
        PlainPack.write(next, "biomes/starter.json", PlainPack.plains("Highlands"));
        PlainPack.write(next, "biomes/ridge/cold.json", PlainPack.plains("Cold Ridge"));
        Files.delete(next.resolve("biomes/unused.json"));
        backup = PackBackups.next(pack.source);
    }

    @After public void release() {
        pack.close();
    }

    private void assertPutBack() throws IOException {
        UnfinishedChange.recover(packs, host);

        assertEquals(before, PackReader.fresh(pack.source));
        assertEquals("mine", Files.readString(root.resolve("notes.txt")));
        assertFalse(Files.exists(root.resolve("biomes/ridge")));
        assertTrue(PackValidationRegistry.get(root).isLoadable());
        assertEquals(List.of(), beside());
        assertEquals(List.of("Pack demo is back to its backup " + backup.getFileName() + ": a change from Iris Studio did not end."), host.logs);
        assertEquals(List.of(), host.warnings);
        UnfinishedChange.recover(packs, host);
        assertEquals("nothing is left to do", 1, host.logs.size());
    }

    private List<String> beside() throws IOException {
        try (Stream<Path> entries = Files.list(packs)) {
            return entries.map(entry -> entry.getFileName().toString()).filter(name -> name.startsWith(".") && !name.equals(".backups")).sorted().toList();
        }
    }

    @Test public void filesWrittenOneByOneArePutBack() throws IOException {
        LivePackUpdate update = new LivePackUpdate(root, next, backup);
        update.backUp();
        UnfinishedChange.begin(pack.source, backup, FILES);
        update.replace("biomes/ridge/cold.json");
        update.replace("biomes/starter.json");

        assertPutBack();
        assertTrue("the backup stays", Files.isDirectory(backup));
    }

    @Test public void aPackThatWasMovedAwayComesBack() throws IOException {
        UnfinishedChange.begin(pack.source, backup, FILES);
        Files.move(root, packs.resolve(".demo.backup-0f6c1f0e-3c5a-4b1e-9a51-2f6f0f3f7a10"));

        assertPutBack();
    }

    @Test public void aReplacedPackComesBack() throws IOException {
        UnfinishedChange.begin(pack.source, backup, FILES);
        Files.move(root, packs.resolve(".demo.backup-0f6c1f0e-3c5a-4b1e-9a51-2f6f0f3f7a10"));
        Files.move(next, root);

        assertPutBack();
    }

    @Test public void aPackWhoseRollbackWasCutOffIsWholeAgain() throws IOException {
        UnfinishedChange.begin(pack.source, backup, FILES);
        try (AtomicDirectoryPublisher.Publication publication = AtomicDirectoryPublisher.publish(next, root)) {
            assertTrue(publication.retainBackup(backup));
            publication.commit();
        }
        Files.delete(root.resolve("generators/flat.json"));
        Files.delete(root.resolve("generators"));

        assertPutBack();
    }

    @Test public void whatNobodyWroteStays() throws IOException {
        LivePackUpdate update = new LivePackUpdate(root, next, backup);
        update.backUp();
        UnfinishedChange.begin(pack.source, backup, FILES);
        update.replace("biomes/starter.json");
        PlainPack.write(root, "biomes/mine.json", PlainPack.plains("Mine"));

        UnfinishedChange.recover(packs, host);

        assertEquals(PlainPack.plains("Mine"), Files.readString(root.resolve("biomes/mine.json")));
        assertTrue(Files.readString(root.resolve("biomes/starter.json")).contains("Starter"));
    }

    @Test public void aPackThatWasNotTouchedYetStays() throws IOException {
        UnfinishedChange.begin(pack.source, backup, FILES);

        UnfinishedChange.recover(packs, host);

        assertEquals(before, PackReader.fresh(pack.source));
        assertEquals(List.of(), host.logs);
        assertEquals(List.of(), host.warnings);
        assertEquals(List.of(), beside());
    }

    @Test public void anOldFolderOfAPackUpdateIsNotTheBackup() throws IOException {
        PlainPack.write(packs, ".demo.backup-0a0a0a0a-3c5a-4b1e-9a51-2f6f0f3f7a10/biomes/starter.json", PlainPack.plains("Ancient"));
        UnfinishedChange.begin(pack.source, backup, FILES);

        UnfinishedChange.recover(packs, host);

        assertEquals("the pack was whole", before, PackReader.fresh(pack.source));
        assertEquals(List.of(), host.logs);
        assertEquals(List.of(), host.warnings);

        UnfinishedChange.begin(pack.source, backup, FILES);
        Files.move(root, packs.resolve(".demo.backup-0f6c1f0e-3c5a-4b1e-9a51-2f6f0f3f7a10"));

        UnfinishedChange.recover(packs, host);

        assertEquals("the pack of this change comes back", before, PackReader.fresh(pack.source));
        assertEquals(List.of(), host.warnings);
        assertEquals(List.of(".demo.backup-0a0a0a0a-3c5a-4b1e-9a51-2f6f0f3f7a10"), beside());
    }

    @Test public void aStrangeNameStopsNothing() throws IOException {
        PlainPack.write(packs, ".studio-writing-", "{}");
        PlainPack.write(packs, ".studio-writing-.json", "{}");
        PlainPack.write(packs, ".studio-writing-a", "{}");
        UnfinishedChange.begin(pack.source, backup, FILES);
        Files.move(root, packs.resolve(".demo.backup-0f6c1f0e-3c5a-4b1e-9a51-2f6f0f3f7a10"));

        UnfinishedChange.recover(packs, host);

        assertEquals(before, PackReader.fresh(pack.source));
        assertEquals(List.of(), host.warnings);
        assertEquals(List.of(".studio-writing-", ".studio-writing-.json", ".studio-writing-a"), beside());
    }

    @Test public void aFailedTryIsNotRepeated() throws IOException {
        UnfinishedChange.begin(pack.source, backup, FILES);
        AtomicDirectoryPublisher.deleteTree(root);

        UnfinishedChange.recover(packs, host);

        assertEquals(List.of("Pack demo is half written by a change from Iris Studio, and could not be put back: packs/.backups/" + backup.getFileName() + " is missing. packs/.studio-failed-demo.json names the files."), host.warnings);
        assertEquals(List.of(".studio-failed-demo.json"), beside());

        PlainPack.write(backup, "biomes/starter.json", PlainPack.plains("Starter"));
        PlainPack.write(root, "biomes/starter.json", PlainPack.plains("Repaired by hand"));
        UnfinishedChange.recover(packs, host);

        assertEquals(PlainPack.plains("Repaired by hand"), Files.readString(root.resolve("biomes/starter.json")));
        assertEquals(1, host.warnings.size());
    }

    @Test public void leftoverCopiesGo() throws IOException {
        PlainPack.write(packs, ".studio-review-7/demo/biomes/a.json", "{}");
        PlainPack.write(packs, "demo/.studio-review-7/kept.txt", "mine");

        UnfinishedChange.recover(packs, host);
        UnfinishedChange.recover(packs.resolve("missing"), host);

        assertEquals(List.of(), beside());
        assertTrue(Files.exists(root.resolve(".studio-review-7/kept.txt")));
        assertEquals(List.of(), host.logs);
        assertEquals(List.of(), host.warnings);
    }
}
