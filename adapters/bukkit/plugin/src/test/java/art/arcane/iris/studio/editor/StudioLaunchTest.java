package art.arcane.iris.studio.editor;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.Assert.*;

public class StudioLaunchTest {
    @Rule public TemporaryFolder temporary = new TemporaryFolder();

    @Test public void onlyKnownActionsAreAccepted() {
        assertEquals(StudioLaunch.MANUAL, StudioLaunch.parse("manual"));
        assertThrows(IllegalArgumentException.class, () -> StudioLaunch.parse("https://example.org"));
        assertThrows(IllegalArgumentException.class, () -> StudioLaunch.parse("web#code"));
        assertThrows(IllegalStateException.class, () -> StudioLaunch.MANUAL.target(Path.of(".")));
    }

    @Test public void desktopLinkHasNoUserOrServerData() throws Exception {
        assertEquals("iris-studio://connect", StudioLaunch.parse("Desktop").target(Path.of("private")).toString());
    }

    @Test public void browserPrefersAnInstalledPageToTheWebsite() throws Exception {
        var root = temporary.newFolder("Studio #1").toPath();
        assertEquals("https://iris-dimension-studio.web.app/#connect", StudioLaunch.WEB.target(root).toString());
        var folder = Files.createDirectory(root.resolve("studio"));
        assertThrows(IOException.class, () -> StudioLaunch.WEB.target(root));
        var file = Files.createFile(folder.resolve("index.html"));
        var target = StudioLaunch.parse("web").target(root);
        assertEquals(file.toUri().toASCIIString() + "#connect", target.toASCIIString());
        assertNull(target.getQuery());
    }

    @Test public void browserRejectsLinkedFilesAndDirectories() throws Exception {
        var root = temporary.getRoot().toPath();
        var elsewhere = temporary.newFolder("elsewhere").toPath();
        var page = Files.createFile(elsewhere.resolve("index.html"));
        var folder = root.resolve("studio");
        Files.createSymbolicLink(folder, elsewhere);
        assertThrows(IOException.class, () -> StudioLaunch.WEB.target(root));
        Files.delete(folder);
        Files.createSymbolicLink(Files.createDirectory(folder).resolve("index.html"), page);
        assertThrows(IOException.class, () -> StudioLaunch.WEB.target(root));
    }
}
