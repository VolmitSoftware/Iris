package art.arcane.iris.generation.runtime;

import art.arcane.iris.world.history.GenerationPackFingerprint;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertThrows;

public class StudioPackWatcherTest {
    @Rule public final TemporaryFolder temporary = new TemporaryFolder();

    @Test
    public void preparedWatcherHasOneOwnerAndRetainsEditsBeforeTheFirstPoll() throws Exception {
        Path pack = temporary.newFolder("opening").toPath();
        Path file = Files.writeString(pack.resolve("biome.json"), "plains");
        AtomicInteger reloads = new AtomicInteger();
        StudioPackWatcher watcher;
        try (var preparation = new StudioPackWatcher.Preparation(pack.toFile())) {
            watcher = preparation.take(reloads::incrementAndGet);
            assertThrows(IllegalStateException.class, () -> preparation.take(reloads::incrementAndGet));
            Files.writeString(file, "desert");
        }
        try {
            await(watcher, reloads, 1);
        } finally {
            watcher.clear();
        }
        var abandoned = new StudioPackWatcher.Preparation(pack.toFile());
        abandoned.close();
        assertThrows(IllegalStateException.class, () -> abandoned.take(reloads::incrementAndGet));
    }

    @Test
    public void timestampPreservingWriteAndEditorRenameAreDetectedAndBatched() throws Exception {
        Path pack = temporary.newFolder("watch").toPath();
        Path file = Files.writeString(pack.resolve("biome.json"), "plains");
        var timestamp = Files.getLastModifiedTime(file);
        String original = fingerprint(pack);
        AtomicInteger reloads = new AtomicInteger();
        var watcher = new StudioPackWatcher(pack.toFile(), reloads::incrementAndGet);
        try {
            watcher.check();
            Files.writeString(file, "desert");
            Files.setLastModifiedTime(file, timestamp);
            await(watcher, reloads, 1);
            assertNotEquals(original, fingerprint(pack));
            Files.writeString(pack.resolve("biome.tmp"), "forest");
            Files.move(pack.resolve("biome.tmp"), file, StandardCopyOption.REPLACE_EXISTING);
            Files.writeString(pack.resolve("nearby.json"), "{}");
            await(watcher, reloads, 2);
        } finally {
            watcher.clear();
        }
        Files.writeString(file, "plains");
        watcher.check();
        assertEquals(2, reloads.get());
    }

    @Test
    public void settingsOfTextEditorsDoNotReload() throws Exception {
        Path pack = temporary.newFolder("edited").toPath();
        Files.writeString(pack.resolve("biome.json"), "plains");
        AtomicInteger reloads = new AtomicInteger();
        var watcher = new StudioPackWatcher(pack.toFile(), reloads::incrementAndGet);
        try {
            watcher.check();
            for (String folder : new String[]{".iris", ".zed", ".vscode"}) {
                Files.writeString(Files.createDirectory(pack.resolve(folder)).resolve("settings.json"), "{}");
            }
            for (int i = 0; i < 20; i++) {
                watcher.check();
                Thread.sleep(50L);
            }
            assertEquals(0, reloads.get());
            Files.writeString(pack.resolve("biome.json"), "forest");
            await(watcher, reloads, 1);
        } finally {
            watcher.clear();
        }
    }

    private static String fingerprint(Path pack) throws Exception {
        return GenerationPackFingerprint.compute(pack, GenerationPackFingerprint.CURRENT_VERSION);
    }

    private static void await(StudioPackWatcher watcher, AtomicInteger reloads, int count) throws Exception {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        while (System.nanoTime() < deadline && reloads.get() < count) {
            watcher.check();
            Thread.sleep(50L);
        }
        assertEquals(count, reloads.get());
    }
}
