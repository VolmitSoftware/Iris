package art.arcane.iris.studio;

import art.arcane.iris.pack.PackFingerprints;

import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.pack.AtomicDirectoryPublisher;
import art.arcane.iris.pack.BrokenPackException;
import art.arcane.iris.pack.PackValidationRegistry;
import art.arcane.iris.pack.PackValidationResult;
import art.arcane.iris.generation.runtime.PreservationRegistry;
import art.arcane.iris.spi.IrisServices;
import art.arcane.iris.testsupport.PlatformLeakGuard;
import org.junit.Assume;
import org.junit.After;
import org.junit.Before;
import org.junit.ClassRule;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.mock;

public class WorldPackInstallationTest {
    private static final String CONTEXT = "context";

    @ClassRule
    public static final PlatformLeakGuard PLATFORM_GUARD = PlatformLeakGuard.clean();

    @Rule
    public TemporaryFolder temporaryFolder = new TemporaryFolder();

    @Before
    public void registerPreservationService() {
        IrisServices.register(PreservationRegistry.class, mock(PreservationRegistry.class));
    }

    @After
    public void clearValidationRegistry() {
        PackValidationRegistry.clear();
        IrisServices.remove(PreservationRegistry.class);
    }

    @Test
    public void replaceExistingRejectsSymbolicTargetBeforePublication() throws Exception {
        Path root = temporaryFolder.newFolder("symbolic-replacement-target").toPath();
        Path outside = root.resolve("outside-pack");
        Path target = root.resolve("world/iris/pack");
        Files.createDirectories(outside);
        Files.createDirectories(target.getParent());
        Files.writeString(outside.resolve("sentinel.txt"), "unchanged");
        try {
            Files.createSymbolicLink(target, outside);
        } catch (IOException | UnsupportedOperationException | SecurityException exception) {
            Assume.assumeNoException(exception);
        }
        PackValidationResult existingValidation = new PackValidationResult(
                "pack", List.of(), List.of("existing target"), 29L);
        PackValidationRegistry.publish(target, existingValidation);

        IOException failure = assertThrows(
                IOException.class,
                () -> WorldPackInstallation.requireSafePublicationTarget(target, true));

        assertTrue(failure.getMessage().contains("symbolic link"));
        assertTrue(Files.isSymbolicLink(target));
        assertEquals(outside.toRealPath(), target.toRealPath());
        assertEquals("unchanged", Files.readString(outside.resolve("sentinel.txt")));
        assertSame(existingValidation, PackValidationRegistry.requireLoadable(target));
    }

    @Test
    public void rejectedPublicationEvictsCreatedLoaderBeforeDiskRollback() throws IOException {
        Path root = temporaryFolder.newFolder("cache-rollback").toPath();
        Path target = root.resolve("pack");
        Path stage = root.resolve("stage");
        Files.createDirectories(target);
        Files.writeString(target.resolve("sentinel.txt"), "previous");
        Files.createDirectories(stage);
        Files.writeString(stage.resolve("rejected.txt"), "rejected");
        AtomicDirectoryPublisher.Publication publication = AtomicDirectoryPublisher.publish(stage, target);
        IrisData createdData = IrisData.get(target.toFile());

        assertSame(createdData, IrisData.getLoaded(target.toFile()).orElse(null));
        WorldPackInstallation.rollbackFailedPublication(createdData, publication, new IOException("validation failed"));

        assertTrue(IrisData.getLoaded(target.toFile()).isEmpty());
        assertEquals("previous", Files.readString(target.resolve("sentinel.txt")));
        assertFalse(Files.exists(target.resolve("rejected.txt")));
    }

    @Test
    public void replacementKeepsTargetUnauthorizedThroughPublishedFingerprintWindow() throws Exception {
        Path root = temporaryFolder.newFolder("validation-publication-window").toPath();
        Path sourcePack = root.resolve("source");
        Path target = root.resolve("world/iris/pack");
        Path stage = root.resolve("world/iris/.pack.installing-test");
        writeValidPack(sourcePack);
        writeValidPack(target);
        PackStaging.copyPackTree(sourcePack, stage);
        String sourceFingerprint = PackFingerprints.computePackTreeFingerprint(sourcePack.toFile());
        PackValidationResult sourceValidation = new PackValidationResult(
                "source", List.of(), List.of(), 23L);
        PackValidationResult staleTargetValidation = new PackValidationResult(
                "pack", List.of(), List.of("stale target"), 11L);
        PackValidationRegistry.publish(sourcePack, sourceValidation, sourceFingerprint, CONTEXT, CONTEXT);
        PackValidationRegistry.publish(target, staleTargetValidation);
        assertSame(staleTargetValidation, PackValidationRegistry.requireLoadable(target));

        AtomicDirectoryPublisher.Publication publication = null;
        try (PackValidationRegistry.RootMutation validationMutation =
                     PackValidationRegistry.beginRootMutation(target)) {
            assertNull(PackValidationRegistry.get(target));
            assertThrows(BrokenPackException.class, () -> PackValidationRegistry.requireLoadable(target));
            publication = AtomicDirectoryPublisher.publish(stage, target);
            assertNull(PackValidationRegistry.get(target));
            String copiedFingerprint = PackFingerprints.computePackTreeFingerprint(target.toFile());
            assertNull(PackValidationRegistry.get(target));
            assertThrows(BrokenPackException.class, () -> PackValidationRegistry.requireLoadable(target));

            PackValidationResult staged = validationMutation.stageMatchingCopy(
                    sourcePack,
                    copiedFingerprint,
                    CONTEXT);

            assertSame(sourceValidation, staged);
            assertNull(PackValidationRegistry.get(target));
            publication.commit();
            assertNull(PackValidationRegistry.get(target));
            validationMutation.commit();
            assertSame(sourceValidation, PackValidationRegistry.requireLoadable(target));
            publication.cleanupBackup();
        } finally {
            if (publication != null) {
                publication.close();
            }
        }
    }

    private static void writeValidPack(Path packRoot) throws Exception {
        Files.createDirectories(packRoot.resolve("dimensions"));
        Files.createDirectories(packRoot.resolve("regions"));
        Files.createDirectories(packRoot.resolve("biomes"));
        Files.writeString(packRoot.resolve("dimensions/main.json"), "{\"regions\":[\"region\"]}");
        Files.writeString(packRoot.resolve("regions/region.json"), "{\"landBiomes\":[\"biome\"]}");
        Files.writeString(packRoot.resolve("biomes/biome.json"), "{\"name\":\"Biome\"}");
    }
}
