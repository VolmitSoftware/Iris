package art.arcane.iris.pack;

import art.arcane.volmlib.util.json.JSONObject;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CancellationException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.locks.LockSupport;
import java.util.stream.IntStream;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

public class PackValidationIoRunTest {
    @Rule
    public TemporaryFolder temporaryFolder = new TemporaryFolder();

    @Test
    public void secondValidationSeesFileEditedAfterFirst() throws Exception {
        File pack = temporaryFolder.newFolder("pack");
        write(pack, "dimensions/main.json", "{\"regions\":[\"region\"]}");
        write(pack, "regions/region.json", "{\"landBiomes\":[\"biome\"]}");
        write(pack, "biomes/biome.json", "{\"name\":\"Biome\"}");
        assertTrue(PackValidator.validate(pack).isLoadable());

        write(pack, "biomes/biome.json", "{\"name\":\"Biome\",\"objects\":[{\"place\":[\"a\"],\"surfaceSupportDepth\":0}]}");
        PackValidationResult edited = PackValidator.validate(pack);

        assertFalse(edited.isLoadable());
        assertTrue(edited.getBlockingErrors().toString().contains("surfaceSupportDepth must be at least 1"));
    }

    @Test
    public void parsedJsonIsSharedOnlyWithinOneRun() throws Exception {
        File pack = temporaryFolder.newFolder("shared");
        File biome = write(pack, "biomes/biome.json", "{\"name\":\"Biome\"}");

        JSONObject[] withinRun = PackValidationIo.withinValidationRun(() -> false,
                () -> new JSONObject[]{PackValidationIo.readJson(biome), PackValidationIo.readJson(biome)});

        assertSame(withinRun[0], withinRun[1]);
        assertNotSame(PackValidationIo.readJson(biome), PackValidationIo.readJson(biome));
    }

    @Test
    public void listingWithinRunIsACopyPerCaller() throws Exception {
        File pack = temporaryFolder.newFolder("listing");
        write(pack, "biomes/a.json", "{}");
        write(pack, "biomes/b.json", "{}");
        File biomes = new File(pack, "biomes");

        int secondListingSize = PackValidationIo.withinValidationRun(() -> false, () -> {
            List<File> first = PackValidationIo.listJsonRecursive(biomes);
            first.clear();
            return PackValidationIo.listJsonRecursive(biomes).size();
        });

        assertEquals(2, secondListingSize);
    }

    @Test
    public void stoppedRunReadsNothingMoreAndHasNoResult() throws Exception {
        File pack = temporaryFolder.newFolder("stopped");
        File biome = write(pack, "biomes/biome.json", "{\"name\":\"Biome\"}");
        AtomicBoolean stopped = new AtomicBoolean();
        List<JSONObject> read = new ArrayList<>();

        assertThrows(CancellationException.class, () -> PackValidationIo.withinValidationRun(stopped::get, () -> {
            read.add(PackValidationIo.readJson(biome));
            stopped.set(true);
            read.add(PackValidationIo.readJson(biome));
            return "finished";
        }));

        assertNotNull(read.get(0));
        assertNull(read.get(1));
    }

    @Test
    public void checksSideBySideKeepTheOrderOfTheirSubjectsAndShareTheRun() throws Exception {
        File pack = temporaryFolder.newFolder("parallel");
        File biome = write(pack, "biomes/biome.json", "{\"name\":\"Biome\"}");
        List<Integer> subjects = IntStream.range(0, 200).boxed().toList();

        List<Integer> order = PackValidationIo.inParallel(subjects, (Integer subject) -> subject);
        Set<JSONObject> shared = Collections.newSetFromMap(new IdentityHashMap<>());
        shared.addAll(PackValidationIo.withinValidationRun(() -> false,
                () -> PackValidationIo.inParallel(subjects, (Integer subject) -> PackValidationIo.readJson(biome))));

        assertEquals(subjects, order);
        assertEquals(1, shared.size());
    }

    @Test
    public void aFailingCheckEndsTheRunOnlyWhenTheOthersAreDone() {
        List<Integer> subjects = IntStream.range(0, 64).boxed().toList();
        AtomicInteger running = new AtomicInteger();

        IllegalStateException failure = assertThrows(IllegalStateException.class, () -> PackValidationIo.inParallel(subjects, (Integer subject) -> {
            running.incrementAndGet();
            try {
                if (subject % 2 == 0) {
                    throw new IllegalStateException("check " + subject);
                }
                LockSupport.parkNanos(20_000_000L);
                return subject;
            } finally {
                running.decrementAndGet();
            }
        }));

        assertEquals(0, running.get());
        assertEquals("check 0", failure.getMessage());
    }

    private File write(File root, String relative, String content) throws Exception {
        Path path = root.toPath().resolve(relative);
        Files.createDirectories(path.getParent());
        Files.writeString(path, content, StandardCharsets.UTF_8);
        return path.toFile();
    }
}
