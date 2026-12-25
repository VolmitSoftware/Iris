package art.arcane.iris.probe;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.IOException;
import java.math.BigInteger;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public final class StudioCacheTest {
    private static final byte[] REGION = {1, 2, 3, 4, 5, 6, 7, 8};
    @Rule
    public final TemporaryFolder folder = new TemporaryFolder();
    private final StudioPools pools = new StudioPools();
    private StudioCache cache;
    private Path entry;

    @Before
    public void open() throws IOException {
        cache = new StudioCache(folder.getRoot().toPath().resolve("worlds"));
        entry = cache.open(key("this"));
    }

    private Path keep() throws IOException {
        StudioCache.writeTile(entry, -8, 16, 8, REGION, pools);
        return entry.resolve("-8.16.8");
    }

    private byte[] read() {
        return StudioCache.readTile(entry, -8, 16, 8, pools);
    }

    @Test
    public void returnsWhatItKept() throws IOException {
        keep();
        assertArrayEquals(REGION, read());
        assertNull(StudioCache.readTile(entry, -8, 24, 8, pools));
        assertNull(StudioCache.readTile(entry, -8, 16, 4, pools));
    }

    @Test
    public void knowsWhichEntriesItHas() {
        assertTrue(cache.has(key("this")));
        assertFalse(cache.has(key("that")));
    }

    @Test
    public void leavesNoHalfWrittenFiles() throws IOException {
        keep();
        try (Stream<Path> files = Files.list(entry)) {
            assertEquals(List.of("-8.16.8"), files.map(file -> file.getFileName().toString()).toList());
        }
    }

    @Test
    public void ignoresEveryDamagedFileAndWritesItAgain() throws IOException {
        Path file = keep();
        byte[] whole = Files.readAllBytes(file);
        for (int i = 0; i < whole.length; i++) {
            Files.write(file, Arrays.copyOf(whole, i));
            assertNull("cut at " + i, read());
        }
        // The header of the format holds a time and a system that say nothing about the content.
        for (int i = 10; i < whole.length; i++) {
            byte[] damaged = whole.clone();
            damaged[i] ^= 0x10;
            Files.write(file, damaged);
            byte[] found = read();
            assertTrue("changed at " + i, found == null || Arrays.equals(REGION, found));
        }
        keep();
        assertArrayEquals(REGION, read());
    }

    @Test
    public void removesOldEntriesAndThenTheOldestUntilTheRestFits() throws IOException {
        Instant now = Instant.now();
        Path stale = entry("stale", now.minus(Duration.ofDays(15)), 10);
        Path first = entry("first", now.minus(Duration.ofDays(3)), 400);
        Path second = entry("second", now.minus(Duration.ofDays(2)), 400);
        Path third = entry("third", now.minus(Duration.ofDays(1)), 400);

        cache.prune(Set.of(entry), now, 900);

        assertFalse(Files.exists(stale));
        assertFalse(Files.exists(first));
        assertTrue(Files.exists(second));
        assertTrue(Files.exists(third));
        assertTrue(Files.exists(entry));
    }

    @Test
    public void keepsWhatIsInUse() throws IOException {
        Instant old = Instant.now().minus(Duration.ofDays(40));
        Path open = entry("open", old, 10);
        Path held = entry("held", old, 10);
        try (FileChannel other = StudioCache.claim(held)) {
            assertNotNull(other);
            Files.setLastModifiedTime(held, FileTime.from(old));
            cache.prune(Set.of(open), Instant.now(), 0);
            assertTrue(Files.exists(open));
            assertTrue(Files.exists(held));
        }
        Files.setLastModifiedTime(held, FileTime.from(old));
        cache.prune(Set.of(open), Instant.now(), 0);
        assertFalse(Files.exists(held));
    }

    @Test
    public void leavesEveryForeignFileAlone() throws IOException {
        FileTime old = FileTime.from(Instant.now().minus(Duration.ofDays(400)));
        Path root = entry.getParent();
        Path outside = Files.writeString(folder.newFolder("outside").toPath().resolve("letter.txt"), "dear");
        Path photo = Files.writeString(Files.createDirectory(root.resolve("photos")).resolve("0.0.8"), "sea");
        Path link = Files.createSymbolicLink(root.resolve(key("link")), outside.getParent());
        Path shared = entry("shared", old.toInstant(), 10);
        Path letter = Files.writeString(shared.resolve("letter.txt"), "dear");
        Files.writeString(Files.createDirectory(shared.resolve("water")).resolve("plan"), "");
        for (Path place : List.of(photo.getParent(), outside.getParent(), shared, entry)) {
            Files.setLastModifiedTime(place, old);
        }

        cache.prune(Set.of(), Instant.now(), 0);

        assertEquals("sea", Files.readString(photo));
        assertEquals("dear", Files.readString(outside));
        assertTrue(Files.isSymbolicLink(link));
        assertEquals("dear", Files.readString(letter));
        try (Stream<Path> files = Files.list(shared)) {
            assertEquals(List.of(letter), files.toList());
        }
        assertFalse(Files.exists(entry));
    }

    private static String key(String name) {
        return "%064x".formatted(new BigInteger(1, name.getBytes(StandardCharsets.UTF_8)));
    }

    private Path entry(String name, Instant used, int bytes) throws IOException {
        Path created = cache.open(key(name));
        Files.write(created.resolve("0.0.8"), new byte[bytes]);
        Files.setLastModifiedTime(created, FileTime.from(used));
        return created;
    }
}
