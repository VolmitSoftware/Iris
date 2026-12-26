package art.arcane.iris.studio.workspace;

import art.arcane.iris.pack.PackValidationResult;
import art.arcane.iris.pack.PackValidator;
import org.junit.Assume;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.IOException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

public class StarterPackTest {
    @Rule
    public TemporaryFolder temporaryFolder = new TemporaryFolder();

    @Test
    public void writesAPackThatLoadsUnderItsOwnName() throws IOException {
        File packs = temporaryFolder.newFolder("packs");

        File project = StarterPack.write(packs, "New_Pack");

        assertEquals(new File(packs, "new_pack"), project);
        assertTrue(new File(project, "dimensions/new_pack.json").isFile());
        assertTrue(new File(project, "regions/starter.json").isFile());
        assertTrue(new File(project, "biomes/starter.json").isFile());
        assertTrue(new File(project, "generators/flat.json").isFile());
        PackValidationResult validation = PackValidator.validate(project);
        assertTrue(validation.getBlockingErrors().toString(), validation.isLoadable());
        assertEquals(List.of("new_pack"), names(packs));
    }

    @Test
    public void writesIntoAPacksFolderThatDoesNotExistYet() throws IOException {
        File packs = new File(temporaryFolder.getRoot(), "fresh/packs");

        assertTrue(new File(StarterPack.write(packs, "first"), "dimensions/first.json").isFile());
    }

    @Test
    public void leavesAnExistingFolderAlone() throws IOException {
        File packs = temporaryFolder.newFolder("occupied-packs");
        Path marker = packs.toPath().resolve("occupied/marker.txt");
        Files.createDirectories(marker.getParent());
        Files.writeString(marker, "owned");

        assertThrows(FileAlreadyExistsException.class, () -> StarterPack.write(packs, "occupied"));

        assertEquals("owned", Files.readString(marker));
        assertEquals(List.of("occupied"), names(packs));
    }

    @Test
    public void namesAreTrimmedAndLowercased() throws IOException {
        assertEquals("my_pack-2", StarterPack.name("  MY_PACK-2  "));
    }

    @Test
    public void refusesNamesThatAreNotOneSafeFolder() {
        List<String> refused = List.of("", ".", "..", "../escape", "nested/project", "nested\\project", "pack.name",
                "pack name", "a".repeat(65));

        for (String name : refused) {
            assertThrows(name, IOException.class, () -> StarterPack.name(name));
        }
    }

    @Test
    public void picksTheNextFreeName() throws IOException {
        File packs = temporaryFolder.newFolder("numbered-packs");
        Files.createDirectory(packs.toPath().resolve("studio"));
        Files.createDirectory(packs.toPath().resolve("studio2"));

        assertEquals("studio3", StarterPack.freeName(packs, "studio"));
    }

    @Test
    public void refusesALinkedPacksFolder() throws IOException {
        Path real = temporaryFolder.newFolder("real-packs").toPath();
        Path linked = real.resolveSibling("linked-packs");
        try {
            Files.createSymbolicLink(linked, real.getFileName());
        } catch (IOException | UnsupportedOperationException e) {
            Assume.assumeNoException(e);
        }

        assertThrows(IOException.class, () -> StarterPack.packsFolder(linked.toFile()));
    }

    private static List<String> names(File folder) throws IOException {
        try (Stream<Path> files = Files.list(folder.toPath())) {
            return files.map(file -> file.getFileName().toString()).toList();
        }
    }
}
