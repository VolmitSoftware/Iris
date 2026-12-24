package art.arcane.iris.probe;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

public final class StudioFolderTest {
    @Rule
    public final TemporaryFolder temporary = new TemporaryFolder();
    private Path root;

    @Before
    public void make() throws IOException {
        root = temporary.newFolder("iris-preview").toPath();
        Files.createDirectory(root.resolve("home"));
    }

    private void refuses(Path folder) {
        assertThrows(IllegalArgumentException.class, () -> new StudioFolder(folder));
    }

    @Test
    public void refusesEveryFolderThatStudioDidNotMakeNew() throws IOException {
        Path empty = temporary.newFolder("empty").toPath();
        Path link = Files.createSymbolicLink(temporary.getRoot().toPath().resolve("link"), root);
        Path file = temporary.newFile("file").toPath();
        refuses(Path.of(""));
        refuses(empty);
        refuses(empty.resolve("missing"));
        refuses(link);
        refuses(file);
        Files.writeString(root.resolve("home/.zshrc"), "");
        refuses(root);
        Files.delete(root.resolve("home/.zshrc"));
        Files.writeString(root.resolve("letter.txt"), "");
        refuses(root);
        Files.delete(root.resolve("letter.txt"));
        new StudioFolder(root);
    }

    @Test
    public void removesItsOwnFilesAndNothingElse() throws IOException {
        StudioFolder folder = new StudioFolder(root);
        Path author = Files.writeString(Files.createDirectory(temporary.getRoot().toPath().resolve("author")).resolve("pack.json"), "{}");
        Path world = Files.createDirectory(folder.own("w1"));
        Files.createSymbolicLink(world.resolve("input"), author.getParent());
        Files.writeString(Files.createDirectories(world.resolve("runtime/iris")).resolve("plan"), "");
        Files.writeString(Files.createDirectory(folder.own("v1")).resolve("preview.bin"), "");
        Files.writeString(folder.home().resolve("font.cache"), "");
        Path letter = Files.writeString(root.resolve("letter.txt"), "dear");

        folder.delete();

        assertEquals("{}", Files.readString(author));
        assertEquals("dear", Files.readString(letter));
        assertEquals(List.of(letter), list(root));
    }

    @Test
    public void leavesNothingBehind() throws IOException {
        StudioFolder folder = new StudioFolder(root);
        Files.createDirectory(folder.own("v1"));
        folder.own("w7");
        folder.delete();
        assertFalse(Files.exists(root));
    }

    @Test
    public void ownsOnlyWorldsAndViews() throws IOException {
        StudioFolder folder = new StudioFolder(root);
        for (String name : List.of("", ".", "..", "home", "w1/..", "/etc", "v1/../../w1", "letter.txt")) {
            assertThrows(name, IllegalArgumentException.class, () -> folder.own(name));
        }
    }

    @Test
    public void aServerStartedInAnotherFolderLeavesItAlone() throws Exception {
        Path documents = temporary.newFolder("documents").toPath();
        Path letter = Files.writeString(documents.resolve("letter.txt"), "dear");
        for (List<String> arguments : List.of(List.<String>of(), List.of(documents.toString()), List.of("."))) {
            Process server = start(documents, arguments);
            server.getOutputStream().close();
            String output = new String(server.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
            assertNotEquals(output, 0, server.waitFor());
            assertTrue(output, output.contains("folder that Iris Studio made"));
            assertEquals(List.of(letter), list(documents));
        }
    }

    @Test
    public void aServerRemovesItsFolderWhenStudioIsGone() throws Exception {
        Process server = start(root.resolve("home"), List.of(root.toString()));
        assertEquals("STUDIO_STARTED", server.inputReader().readLine());
        server.getOutputStream().close();
        server.getInputStream().transferTo(System.out);
        assertEquals(0, server.waitFor());
        if (File.separatorChar == '\\') {
            assertEquals(List.of(), list(root.resolve("home")));
        } else {
            assertFalse(Files.exists(root));
        }
    }

    private static Process start(Path place, List<String> arguments) throws IOException {
        Path java = Path.of(System.getProperty("java.home"), "bin", "java");
        List<String> command = Stream.concat(
                Stream.of(java.toString(), "-Djava.awt.headless=true", "-cp", System.getProperty("java.class.path"), StudioServer.class.getName()),
                arguments.stream()).toList();
        return new ProcessBuilder(command).directory(place.toFile()).redirectErrorStream(true).start();
    }

    private static List<Path> list(Path folder) throws IOException {
        try (Stream<Path> files = Files.list(folder)) {
            return files.toList();
        }
    }
}
