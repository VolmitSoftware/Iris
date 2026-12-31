package art.arcane.iris.studio.editor;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.SeekableByteChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.FileTime;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

public class PackReaderTest {
    @Rule public TemporaryFolder temporary = new TemporaryFolder();
    private final EditorBench.Time clock = new EditorBench.Time();
    private final PackReader reader = new PackReader(clock);
    private Path packs;
    private EditorSnapshot pack;

    @Before
    public void prepare() throws IOException {
        packs = temporary.getRoot().toPath();
        pack = EditorBench.pineCoast(packs);
    }

    private PackManifest read() throws IOException {
        return reader.read(pack, EditorWork.Progress.NONE);
    }

    @Test
    public void onlyAuthoringFilesAreInThePack() throws IOException {
        PackManifest before = read();
        for (String name : List.of(".git/config", "biomes/.tmp/a.json", "biomes/.private.json", "biomes/service-account.json", "objects/secret.json", "plugins/other.json", "notes.json")) {
            EditorBench.write(pack, name, "private");
        }
        assertEquals(before, read());
        EditorBench.write(pack, "objects/oak.iob", "tree");
        assertNotEquals(before.revision(), read().revision());
    }

    @Test
    public void onlyPacksWithTheirOwnDimensionAreFound() throws IOException {
        for (String name : List.of("../pine-coast", "unknown", "", "Pine-Coast")) {
            assertEquals(name, Optional.empty(), EditorSnapshot.find(packs, name));
        }
        Files.createDirectories(packs.resolve("empty/dimensions"));
        Files.createSymbolicLink(packs.resolve("linked"), pack.root());
        assertEquals(List.of(pack), EditorSnapshot.all(packs));
        assertEquals(List.of(), EditorSnapshot.all(packs.resolve("missing")));
    }

    @Test
    public void aFileIsFoundByItsExactPathOnly() throws IOException {
        assertTrue(pack.file("biomes/plains.json").isPresent());
        Files.createSymbolicLink(pack.root().resolve("caves"), pack.root().resolve("biomes"));
        for (String name : List.of("biomes/Plains.json", "biomes/none.json", "caves/plains.json", "biomes/a", "plugins/a.json", "biomes/../biomes/plains.json")) {
            assertEquals(name, Optional.empty(), pack.file(name));
        }
    }

    @Test
    public void aLinkInThePackIsRefused() throws IOException {
        Files.createSymbolicLink(pack.root().resolve("dimensions/other.json"), packs.resolve("outside"));
        assertThrows(IOException.class, this::read);
    }

    @Test
    public void aKnownFileIsNotReadAgainUntilItsTimeOrSizeChanges() throws IOException {
        PackManifest before = read();
        Path plains = pack.root().resolve("biomes/plains.json");
        FileTime time = Files.getLastModifiedTime(plains);
        Files.writeString(plains, "{\"name\":\"Prairi\"}");
        Files.setLastModifiedTime(plains, time);
        assertEquals("the same size and time count as the same file", before, read());
        assertNotEquals(before, PackReader.fresh(pack));
        Files.setLastModifiedTime(plains, FileTime.from(time.toInstant().minusSeconds(1)));
        assertEquals(PackReader.fresh(pack), read());
    }

    @Test
    public void aFileThatWasJustWrittenIsReadAgain() throws IOException {
        Path plains = pack.root().resolve("biomes/plains.json");
        FileTime now = FileTime.from(clock.now);
        Files.writeString(plains, "{\"name\":\"Meadow\"}");
        Files.setLastModifiedTime(plains, now);
        PackManifest before = read();
        Files.writeString(plains, "{\"name\":\"Forest\"}");
        Files.setLastModifiedTime(plains, now);
        assertNotEquals(before, read());
    }

    @Test
    public void aSettledScanReusesTheManifestUntilTheFileSetChanges() throws IOException {
        PackManifest before = read();
        List<Integer> progress = new ArrayList<>();
        assertSame(before, reader.read(pack, (done, of) -> progress.add(done)));
        assertEquals(List.of(1, 2, 3, 4), progress);
        Path plains = pack.root().resolve("biomes/plains.json");
        Files.move(plains, plains.resolveSibling("renamed.json"));
        PackManifest after = read();
        assertNotEquals(before, after);
        assertEquals(PackReader.fresh(pack), after);
        assertSame(after, read());
    }

    @Test
    public void thePagesOfOneReadingBelongTogether() throws IOException {
        PackManifest first = read();
        EditorBench.write(pack, "biomes/new.json", "{}");
        assertSame(first, reader.recent(pack, EditorWork.Progress.NONE));
        clock.pass(Duration.ofSeconds(11));
        assertNotEquals(first, reader.recent(pack, EditorWork.Progress.NONE));
    }

    @Test
    public void progressCountsTheFiles() throws IOException {
        List<String> steps = new ArrayList<>();
        reader.read(pack, (done, of) -> steps.add(done + "/" + of));
        assertEquals(List.of("1/4", "2/4", "3/4", "4/4"), steps);
    }

    @Test
    public void anOversizedPackIsRefused() throws IOException {
        try (SeekableByteChannel huge = Files.newByteChannel(pack.root().resolve("objects.iob"), StandardOpenOption.CREATE, StandardOpenOption.WRITE)) {
            huge.position(PackReader.MAX_BYTES);
            huge.write(ByteBuffer.wrap(new byte[1]));
        }
        Files.createDirectories(pack.root().resolve("objects"));
        Files.move(pack.root().resolve("objects.iob"), pack.root().resolve("objects/huge.iob"));
        assertThrows(LinkArchive.TooLarge.class, this::read);
    }
}
