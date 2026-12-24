package art.arcane.iris.probe;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.FileTime;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assume.assumeNotNull;

public final class StudioSourcesTest {
    @Rule
    public final TemporaryFolder folder = new TemporaryFolder();
    private final StudioSources sources = new StudioSources();
    private Path input;

    @Before
    public void writePack() throws IOException {
        Path author = folder.newFolder("author").toPath();
        input = folder.newFolder("input").toPath();
        write("biomes/forest.json", "{\"a\":1}");
        write("biomes/deep/cave.json", "{}");
        write("objects/oak.iob", "oak");
        Files.writeString(author.resolve("overworld.json"), "{}");
        Files.createSymbolicLink(Files.createDirectories(input.resolve("dimensions")).resolve("overworld.json"), author.resolve("overworld.json"));
    }

    private void write(String name, String text) throws IOException {
        Path file = input.resolve(name);
        Files.createDirectories(file.getParent());
        Files.deleteIfExists(file);
        Files.writeString(file, text);
    }

    private Path copy(String name) throws IOException {
        Path target = folder.getRoot().toPath().resolve(name);
        sources.copy(input, target);
        assertEquals(contents(input), contents(target));
        return target;
    }

    private static Map<String, String> contents(Path root) throws IOException {
        try (Stream<Path> files = Files.walk(root)) {
            return files.filter(file -> !file.equals(root)).collect(Collectors.toMap(file -> root.relativize(file).toString(), file -> {
                try {
                    return Files.isDirectory(file) ? "" : Files.readString(file);
                } catch (IOException failure) {
                    throw new UncheckedIOException(failure);
                }
            }, (first, second) -> first, TreeMap::new));
        }
    }

    /** What tells two files apart that have the same name, size and time. Windows has nothing like it. */
    private static Object key(Path file) throws IOException {
        Object key = Files.readAttributes(file, BasicFileAttributes.class).fileKey();
        assumeNotNull(key);
        return key;
    }

    @Test
    public void copiesTheFilesBehindLinks() throws IOException {
        Path copy = copy("first");
        assertFalse(Files.isSymbolicLink(copy.resolve("dimensions/overworld.json")));
    }

    @Test
    public void movesTheCopyAndReplacesOnlyWhatChanged() throws IOException {
        Path first = copy("first");
        Object kept = key(first.resolve("objects/oak.iob"));
        write("biomes/forest.json", "{\"a\":2}");
        write("biomes/new.json", "{}");
        Files.delete(input.resolve("biomes/deep/cave.json"));
        Files.delete(input.resolve("biomes/deep"));

        Path second = copy("second");

        assertFalse(Files.exists(first));
        assertEquals(kept, key(second.resolve("objects/oak.iob")));
    }

    @Test
    public void restoresAnUndoneEdit() throws IOException {
        copy("first");
        write("biomes/forest.json", "{\"a\":2}");
        copy("second");
        write("biomes/forest.json", "{\"a\":1}");
        copy("third");
    }

    @Test
    public void noticesAnEditOfTheSameSizeAndTime() throws IOException {
        key(input);
        FileTime time = Files.getLastModifiedTime(input.resolve("biomes/forest.json"));
        copy("first");
        Files.writeString(folder.getRoot().toPath().resolve("next.json"), "{\"a\":3}");
        Files.setLastModifiedTime(folder.getRoot().toPath().resolve("next.json"), time);
        Files.delete(input.resolve("biomes/forest.json"));
        Files.move(folder.getRoot().toPath().resolve("next.json"), input.resolve("biomes/forest.json"));
        copy("second");
    }

    @Test
    public void removesWhatTheEarlierWorldWrote() throws IOException {
        Path first = copy("first");
        Files.writeString(Files.createDirectories(first.resolve(".iris/cache")).resolve("heights.bin"), "old");
        Files.writeString(first.resolve("biomes/forest.json"), "changed by the world");
        Files.delete(first.resolve("objects/oak.iob"));
        copy("second");
    }

    @Test
    public void neverDeletesBehindALinkInItsCopy() throws IOException {
        Path first = copy("first");
        Path letter = Files.writeString(folder.newFolder("outside").toPath().resolve("letter.txt"), "dear");
        Files.createSymbolicLink(first.resolve("outside"), letter.getParent());
        copy("second");
        assertEquals("dear", Files.readString(letter));
    }

    @Test
    public void startsAgainAfterAFailure() throws IOException {
        copy("first");
        Path taken = folder.newFolder("taken").toPath();
        Files.writeString(taken.resolve("file"), "");
        assertThrows(IOException.class, () -> sources.copy(input, taken));
        copy("second");
    }
}
