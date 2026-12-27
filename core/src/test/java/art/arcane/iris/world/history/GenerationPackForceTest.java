package art.arcane.iris.world.history;

import art.arcane.iris.world.storage.Durability;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.mockito.MockedStatic;

import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.BrokenBarrierException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.CALLS_REAL_METHODS;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;

public class GenerationPackForceTest {
    private static final String EPOCH = "a".repeat(64);

    @Rule
    public TemporaryFolder temporaryFolder = new TemporaryFolder();

    @Test(timeout = 15000)
    public void everyEntryOfTheCopyWaitsForTheDiskAtTheSameMoment() throws Exception {
        Path pack = createPack("tree", 12);
        Set<Path> expected = entries(pack);
        CyclicBarrier together = new CyclicBarrier(expected.size());
        Set<Path> forced = ConcurrentHashMap.newKeySet();

        GenerationPackRepository.forceTree(pack, entry -> {
            try {
                together.await(10, TimeUnit.SECONDS);
            } catch (InterruptedException | BrokenBarrierException | TimeoutException failure) {
                throw new IOException("The entries did not wait together", failure);
            }
            forced.add(entry);
        });

        assertEquals(expected, forced);
    }

    @Test(timeout = 15000)
    public void aFailedForceIsReportedAfterTheOthersFinished() throws Exception {
        Path pack = createPack("failed", 8);
        Path broken = pack.resolve("dimensions/3.json");
        IOException expected = new IOException("disk full");
        AtomicInteger finished = new AtomicInteger();

        IOException failure = assertThrows(IOException.class, () -> GenerationPackRepository.forceTree(pack, entry -> {
            if (entry.equals(broken)) {
                throw expected;
            }
            finished.incrementAndGet();
        }));

        assertSame(expected, failure.getCause());
        assertEquals(entries(pack).size() - 1, finished.get());
    }

    @Test
    public void aLastingPackIsForcedBeforeItAppears() throws Exception {
        Path pack = createPack("lasting", 2);
        Path world = temporaryFolder.newFolder("lasting-world").toPath();
        GenerationPackRepository packs = new GenerationPackRepository(world);
        AtomicInteger copiesForced = new AtomicInteger();
        try (MockedStatic<Durability> durability = mockStatic(Durability.class, CALLS_REAL_METHODS)) {
            durability.when(Durability::enabled).thenAnswer(ignored -> {
                if (StackWalker.getInstance().walk(frames -> frames.anyMatch(frame -> frame.getMethodName().equals("forceTree")))) {
                    copiesForced.incrementAndGet();
                    assertFalse(Files.exists(packs.packRoot(EPOCH)));
                }
                return true;
            });

            packs.publish(EPOCH, fingerprint(pack), GenerationPackFingerprint.CURRENT_VERSION, pack);
        }

        assertEquals(1, copiesForced.get());
        assertEquals(fingerprint(pack), fingerprint(packs.packRoot(EPOCH)));
    }

    @Test
    public void aThrownAwayPackIsNeverForced() throws Exception {
        Path pack = createPack("studio", 2);
        Path world = temporaryFolder.newFolder("studio-world").toPath();
        GenerationPackRepository packs = new GenerationPackRepository(world, true);
        try (MockedStatic<Durability> durability = mockStatic(Durability.class, CALLS_REAL_METHODS)) {
            packs.publish(EPOCH, fingerprint(pack), GenerationPackFingerprint.CURRENT_VERSION, pack);

            durability.verify(Durability::enabled, never());
            durability.verify(() -> Durability.force(any(FileChannel.class)), never());
        }
        assertEquals(fingerprint(pack), fingerprint(packs.packRoot(EPOCH)));
    }

    @Test
    public void aThrownAwayPackStillHasToMatchTheCheckedSource() throws Exception {
        Path pack = createPack("edited", 2);
        String checked = fingerprint(pack);
        Files.writeString(pack.resolve("dimensions/1.json"), "{\"value\":\"edited\"}");
        Path world = temporaryFolder.newFolder("edited-world").toPath();
        GenerationPackRepository packs = new GenerationPackRepository(world, true);

        assertThrows(IOException.class,
                () -> packs.publish(EPOCH, checked, GenerationPackFingerprint.CURRENT_VERSION, pack));

        assertFalse(Files.exists(packs.packRoot(EPOCH)));
        assertTrue(entries(packs.epochRoot(EPOCH)).stream().noneMatch(entry -> entry.getFileName().toString().startsWith(".pack-")));
    }

    private Path createPack(String name, int files) throws IOException {
        Path root = temporaryFolder.newFolder(name).toPath();
        Files.createDirectory(root.resolve("dimensions"));
        for (int index = 0; index < files; index++) {
            Files.writeString(root.resolve("dimensions/" + index + ".json"), "{\"value\":" + index + "}");
        }
        return root;
    }

    private static Set<Path> entries(Path root) throws IOException {
        try (Stream<Path> walk = Files.walk(root)) {
            return new HashSet<>(walk.toList());
        }
    }

    private static String fingerprint(Path root) throws IOException {
        return GenerationPackFingerprint.compute(root, GenerationPackFingerprint.CURRENT_VERSION);
    }
}
