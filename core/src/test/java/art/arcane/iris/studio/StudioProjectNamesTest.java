package art.arcane.iris.studio;

import org.junit.Assume;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;

public class StudioProjectNamesTest {
    @Rule
    public TemporaryFolder temporaryFolder = new TemporaryFolder();

    @Test
    public void normalizesSafeProjectNames() throws IOException {
        assertEquals("my_pack-2", StudioProjectNames.normalize("  MY_PACK-2  "));
    }

    @Test
    public void rejectsUnsafeProjectNames() {
        List<String> invalidNames = List.of(
                "",
                ".",
                "..",
                "../escape",
                "nested/project",
                "nested\\project",
                "pack.name",
                "pack name"
        );

        for (String invalidName : invalidNames) {
            assertThrows(IOException.class, () -> StudioProjectNames.normalize(invalidName));
        }
    }

    @Test
    public void choosesAnUnusedDefaultProjectWithoutReplacingExistingProjects() throws IOException {
        File workspace = temporaryFolder.newFolder("packs");
        Files.createDirectory(workspace.toPath().resolve("studio"));
        Files.createDirectory(workspace.toPath().resolve("studio2"));

        assertEquals("studio3", StudioProjectNames.nextAvailable(workspace, "studio"));
    }

    @Test
    public void rejectsSymbolicLinkWorkspace() throws IOException {
        Path realWorkspace = temporaryFolder.newFolder("real-packs").toPath();
        Path linkedWorkspace = realWorkspace.getParent().resolve("linked-packs");
        try {
            Files.createSymbolicLink(linkedWorkspace, realWorkspace.getFileName());
        } catch (IOException | UnsupportedOperationException e) {
            Assume.assumeNoException(e);
        }

        assertThrows(IOException.class, () -> StudioProjectNames.requireSafeWorkspace(linkedWorkspace.toFile()));
    }
}
