package art.arcane.iris.probe;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;

import static org.junit.Assert.assertEquals;

public final class StudioBlocksTest {
    @Rule
    public final TemporaryFolder folder = new TemporaryFolder();
    private Path pack;

    @Before
    public void writePack() throws IOException {
        pack = folder.newFolder("pack").toPath();
        Files.writeString(Files.createDirectory(pack.resolve("biomes")).resolve("hills.json"),
                "{\"layers\": [{\"palette\": [{\"block\": \"create:limestone\"}, {\"block\": \"minecraft:stone\"}]}]}");
        // The length of the name stands before it, and 97 reads as an "a".
        String name = "botania:" + "x".repeat(89);
        Files.writeString(Files.createDirectory(pack.resolve("objects")).resolve("altar.iob"),
                "\0a" + name + "\0\u0010minecraft:gravel", StandardCharsets.ISO_8859_1);
        Files.writeString(pack.resolve("notes.txt"), "\"mod:unused\"");
    }

    private static Set<String> expected() {
        return Set.of("create:limestone", "botania:" + "x".repeat(89), "abotania:" + "x".repeat(89), "reate:limestone");
    }

    @Test
    public void namesTheBlocksOfModsInAPack() throws IOException {
        assertEquals(expected(), StudioBlocks.modded(pack));
    }

    @Test
    public void namesTheBlocksOfModsBehindALink() throws IOException {
        assertEquals(expected(), StudioBlocks.modded(Files.createSymbolicLink(folder.getRoot().toPath().resolve("input"), pack)));
    }

    @Test
    public void readsTheFilesOfAnAuthorBehindTheirLinks() throws IOException {
        Path input = folder.newFolder("tree").toPath();
        Files.createSymbolicLink(Files.createDirectory(input.resolve("biomes")).resolve("hills.json"), pack.resolve("biomes/hills.json"));
        assertEquals(Set.of("create:limestone", "reate:limestone"),
                StudioBlocks.modded(Files.createSymbolicLink(folder.getRoot().toPath().resolve("input"), input)));
    }
}
