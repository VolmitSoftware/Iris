package art.arcane.iris.studio.editor;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

public class LivePackUpdateTest {
    @Rule public TemporaryFolder temporary = new TemporaryFolder();
    private Path root;
    private Path staged;
    private Path backup;
    private LivePackUpdate update;

    @Before public void prepare() throws IOException {
        Path packs = temporary.getRoot().toPath().toRealPath();
        root = Files.createDirectory(packs.resolve("demo"));
        staged = Files.createDirectory(packs.resolve("staged"));
        backup = packs.resolve("backup");
        write(root, "biomes/cold.json", "old");
        write(root, "biomes/gone.json", "old");
        update = new LivePackUpdate(root, staged, backup);
        update.backUp();
    }

    private static void write(Path folder, String name, String text) throws IOException {
        Path file = folder.resolve(name);
        Files.createDirectories(file.getParent());
        Files.writeString(file, text);
    }

    @Test public void restoringPutsReplacedDeletedAndAddedFilesBack() throws IOException {
        write(staged, "biomes/cold.json", "new");
        write(staged, "objects/tree/oak.iob", "new");
        update.replace("biomes/cold.json");
        update.replace("objects/tree/oak.iob");
        update.delete("biomes/gone.json");
        assertEquals("new", Files.readString(root.resolve("biomes/cold.json")));
        assertTrue(Files.exists(root.resolve("objects/tree/oak.iob")));
        assertFalse(Files.exists(root.resolve("biomes/gone.json")));

        assertTrue(update.restore());

        assertEquals("old", Files.readString(root.resolve("biomes/cold.json")));
        assertEquals("old", Files.readString(root.resolve("biomes/gone.json")));
        assertFalse(Files.exists(root.resolve("objects")));
        update.discard();
        assertFalse(Files.exists(backup));
    }

    @Test public void aFolderThatGotOtherFilesStays() throws IOException {
        write(staged, "objects/oak.iob", "new");
        update.replace("objects/oak.iob");
        write(root, "objects/mine.iob", "mine");

        assertTrue(update.restore());

        assertFalse(Files.exists(root.resolve("objects/oak.iob")));
        assertEquals("mine", Files.readString(root.resolve("objects/mine.iob")));
    }

    @Test public void anIncompleteRestoreKeepsTheBackup() throws IOException {
        write(staged, "biomes/cold.json", "new");
        update.replace("biomes/cold.json");
        Files.delete(root.resolve("biomes/cold.json"));
        write(root, "biomes/cold.json/other.json", "a folder is in the way");

        assertFalse(update.restore());

        assertEquals("old", Files.readString(backup.resolve("biomes/cold.json")));
    }

    @Test public void noTargetLeavesThePack() throws IOException {
        Path outside = temporary.newFolder("outside").toPath();
        write(staged, "linked/field.json", "new");
        write(staged, "field.json", "new");
        Files.createSymbolicLink(root.resolve("linked"), outside);

        assertThrows(IOException.class, () -> update.replace("linked/field.json"));
        assertThrows(IOException.class, () -> update.replace("../field.json"));
        assertThrows(IOException.class, () -> update.delete("../staged/field.json"));
        assertThrows(IOException.class, () -> update.delete(""));

        assertEquals(0, outside.toFile().list().length);
        assertTrue(Files.exists(staged.resolve("field.json")));
        assertTrue(Files.isDirectory(root));
    }
}
