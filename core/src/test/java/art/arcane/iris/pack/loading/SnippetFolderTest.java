package art.arcane.iris.pack.loading;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assume.assumeNoException;

public class SnippetFolderTest {
    @Rule public final TemporaryFolder temporary = new TemporaryFolder();
    private final SnippetFolder folder = new SnippetFolder("style");

    @Test
    public void resolvesBothSpellingsAndRejectsTraversal() throws IOException {
        Path pack = temporary.newFolder("pack").toPath();
        Path nested = Files.createDirectories(pack.resolve("snippet/style/caves"));
        Path file = Files.writeString(nested.resolve("basalt.json"), "{}");
        Files.writeString(pack.resolve("snippet/other.json"), "{}");
        assertEquals(file.toFile(), folder.find(pack.toFile(), "snippet/style/caves/basalt").file());
        assertEquals(file.toFile(), folder.find(pack.toFile(), "snippet/caves/basalt").file());
        assertFalse(folder.find(pack.toFile(), "snippet/../other").found());
        assertFalse(folder.find(pack.toFile(), "snippet/caves/missing").found());
    }

    @Test
    public void followsOnlyLinksWhoseTargetsStayInsideTheTypeFolder() throws IOException {
        Path pack = temporary.newFolder("pack").toPath();
        Path root = Files.createDirectories(pack.resolve("snippet/style"));
        Path nested = Files.createDirectory(root.resolve("nested"));
        Path file = Files.writeString(nested.resolve("inside.json"), "{}");
        Path other = Files.writeString(pack.resolve("outside.json"), "{}");
        try {
            Files.createSymbolicLink(root.resolve("alias.json"), file);
            Files.createSymbolicLink(root.resolve("bad.json"), other);
            Files.createSymbolicLink(root.resolve("exit"), pack);
        } catch (IOException | UnsupportedOperationException unavailable) {
            assumeNoException(unavailable);
        }
        assertTrue(folder.find(pack.toFile(), "snippet/alias").found());
        assertFalse(folder.find(pack.toFile(), "snippet/bad").found());
        assertFalse(folder.find(pack.toFile(), "snippet/exit/outside").found());
    }
}
