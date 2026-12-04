package art.arcane.iris.studio;

import art.arcane.iris.pack.PackFingerprints;

import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.pack.BrokenPackException;
import art.arcane.iris.pack.PackValidationCache;
import art.arcane.iris.pack.PackValidationRegistry;
import art.arcane.iris.pack.PackValidationResult;
import art.arcane.iris.pack.PackValidator;
import art.arcane.iris.generation.runtime.PreservationRegistry;
import art.arcane.iris.spi.IrisServices;
import art.arcane.iris.world.history.GenerationPackFingerprint;
import art.arcane.iris.testsupport.PlatformLeakGuard;
import org.junit.After;
import org.junit.Before;
import org.junit.ClassRule;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.mockito.MockedStatic;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.CALLS_REAL_METHODS;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.when;

public class PublishedPackValidationTest {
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
    public void finalPublishedSnapshotReplacesStalePathValidation() throws Exception {
        Path packRoot = temporaryFolder.newFolder("published-snapshot", "iris", "pack").toPath();
        writeValidPack(packRoot);
        PackValidationResult staleFailure = new PackValidationResult(
                "pack", List.of("stale failure"), List.of(), 1L);
        PackValidationRegistry.publish(packRoot, staleFailure);

        PackValidationResult validated = PublishedPackValidation.validate(packRoot);

        assertTrue(validated.isLoadable());
        assertSame(validated, PackValidationRegistry.requireLoadable(packRoot));

        Files.writeString(packRoot.resolve("dimensions/main.json"), "{");
        assertThrows(BrokenPackException.class, () -> PublishedPackValidation.validate(packRoot));
        assertTrue(PackValidationRegistry.isBroken(packRoot));
    }

    @Test
    public void unchangedGenerationCandidateReusesStartupValidation() throws Exception {
        Path source = temporaryFolder.newFolder("validated-generation-source").toPath();
        writeValidPack(source);
        PackValidationResult validation = new PackValidationResult(
                "validated-generation-source", List.of(), List.of("retained warning"), 31L);
        PackValidationRegistry.publish(source, validation,
                PackFingerprints.computePackTreeFingerprint(source.toFile()), PackValidationCache.contextFingerprint());
        String fingerprint = GenerationPackFingerprint.compute(source, GenerationPackFingerprint.CURRENT_VERSION);

        try (MockedStatic<PackValidator> validator = mockStatic(PackValidator.class)) {
            assertSame(validation, PublishedPackValidation.validateCandidate(source, fingerprint));
            validator.verifyNoInteractions();
        }
        assertSame(validation, PackValidationRegistry.getMatching(source, fingerprint));
    }

    @Test
    public void newlyValidatedGenerationCandidateReusesSemanticValidationForExactCopy() throws Exception {
        Path source = temporaryFolder.newFolder("fresh-validation-source").toPath();
        Path target = temporaryFolder.getRoot().toPath().resolve("fresh-validation-target");
        writeValidPack(source);
        String fingerprint = GenerationPackFingerprint.compute(source, GenerationPackFingerprint.CURRENT_VERSION);
        PackValidationResult sourceValidation = new PackValidationResult(
                "fresh-validation-source", List.of(), List.of("source warning"), 43L);
        PackValidationResult duplicateValidation = new PackValidationResult(
                "fresh-validation-target", List.of(), List.of("duplicate warning"), 47L);
        try (MockedStatic<PackValidator> validator = mockStatic(PackValidator.class)) {
            validator.when(() -> PackValidator.validate(source.toFile())).thenReturn(sourceValidation);
            validator.when(() -> PackValidator.validate(target.toFile())).thenReturn(duplicateValidation);
            assertSame(sourceValidation, PublishedPackValidation.validateCandidate(source, fingerprint));
            PackStaging.copyPackTree(source, target);
            String copiedFingerprint = PackFingerprints.computePackTreeFingerprint(target.toFile());

            assertSame(sourceValidation, PublishedPackValidation.validateCopy(target, source, copiedFingerprint));
            validator.verify(() -> PackValidator.validate(source.toFile()));
            validator.verifyNoMoreInteractions();
        }
    }

    @Test
    public void sourceChangedDuringSemanticValidationCannotPublishReusableResult() throws Exception {
        Path source = temporaryFolder.newFolder("changing-validation-source").toPath();
        writeValidPack(source);
        String fingerprint = GenerationPackFingerprint.compute(source, GenerationPackFingerprint.CURRENT_VERSION);
        PackValidationResult validation = new PackValidationResult(
                "changing-validation-source", List.of(), List.of(), 53L);
        try (MockedStatic<PackValidator> validator = mockStatic(PackValidator.class)) {
            validator.when(() -> PackValidator.validate(source.toFile())).thenAnswer(invocation -> {
                Files.writeString(source.resolve("dimensions/main.json"), "{\"name\":\"changed\"}");
                return validation;
            });

            assertThrows(IllegalStateException.class,
                    () -> PublishedPackValidation.validateCandidate(source, fingerprint));
            assertNull(PackValidationRegistry.get(source));
            assertNull(PackValidationRegistry.getMatching(source,
                    PackFingerprints.computePackTreeFingerprint(source.toFile())));
        }
    }

    @Test
    public void registryContextChangedDuringSemanticValidationCannotPublishReusableResult() throws Exception {
        Path source = temporaryFolder.newFolder("changing-context-source").toPath();
        writeValidPack(source);
        String fingerprint = GenerationPackFingerprint.compute(source, GenerationPackFingerprint.CURRENT_VERSION);
        PackValidationResult validation = new PackValidationResult(
                "changing-context-source", List.of(), List.of(), 59L);
        try (MockedStatic<PackValidator> validator = mockStatic(PackValidator.class);
             MockedStatic<PackValidationCache> context = mockStatic(PackValidationCache.class)) {
            validator.when(() -> PackValidator.validate(source.toFile())).thenReturn(validation);
            context.when(PackValidationCache::contextFingerprint).thenReturn("before", "after");

            assertThrows(IllegalStateException.class,
                    () -> PublishedPackValidation.validateCandidate(source, fingerprint));
            assertNull(PackValidationRegistry.get(source));
        }
    }

    @Test
    public void editedGenerationCandidateCannotReuseStartupValidation() throws Exception {
        Path source = temporaryFolder.newFolder("edited-generation-source").toPath();
        writeValidPack(source);
        PackValidationRegistry.publish(source, new PackValidationResult(
                        "edited-generation-source", List.of(), List.of(), 37L),
                PackFingerprints.computePackTreeFingerprint(source.toFile()), PackValidationCache.contextFingerprint());
        Files.writeString(source.resolve("dimensions/main.json"), "{");
        String fingerprint = GenerationPackFingerprint.compute(source, GenerationPackFingerprint.CURRENT_VERSION);

        assertThrows(BrokenPackException.class,
                () -> PublishedPackValidation.validateCandidate(source, fingerprint));
        assertTrue(PackValidationRegistry.isBroken(source));
    }

    @Test
    public void unchangedBrokenGenerationCandidateRetainsValidationFailure() throws Exception {
        Path source = temporaryFolder.newFolder("rejected-generation-source").toPath();
        writeValidPack(source);
        PackValidationResult validation = new PackValidationResult(
                "rejected-generation-source", List.of("registry content unavailable"), List.of(), 41L);
        PackValidationRegistry.publish(source, validation,
                PackFingerprints.computePackTreeFingerprint(source.toFile()), PackValidationCache.contextFingerprint());
        String fingerprint = GenerationPackFingerprint.compute(source, GenerationPackFingerprint.CURRENT_VERSION);

        try (MockedStatic<PackValidator> validator = mockStatic(PackValidator.class)) {
            assertThrows(BrokenPackException.class,
                    () -> PublishedPackValidation.validateCandidate(source, fingerprint));
            validator.verifyNoInteractions();
        }
        assertSame(validation, PackValidationRegistry.getMatching(source, fingerprint));
    }

    @Test
    public void exactCopiedFingerprintReusesSourceSemanticValidation() throws Exception {
        Path root = temporaryFolder.newFolder("matching-validation-copy").toPath();
        Path source = root.resolve("source");
        Path target = root.resolve("target");
        writeValidPack(source);
        PackStaging.copyPackTree(source, target);
        String sourceFingerprint = PackFingerprints.computePackTreeFingerprint(source.toFile());
        String copiedFingerprint = PackFingerprints.computePackTreeFingerprint(target.toFile());
        PackValidationResult sourceValidation = new PackValidationResult(
                "source", List.of(), List.of("preserved source warning"), 17L);
        PackValidationRegistry.publish(source, sourceValidation, sourceFingerprint, PackValidationCache.contextFingerprint());

        PackValidationResult reused = PublishedPackValidation.validateCopy(
                target,
                source,
                copiedFingerprint);

        assertEquals(sourceFingerprint, copiedFingerprint);
        assertSame(sourceValidation, reused);
        assertSame(sourceValidation, PackValidationRegistry.requireLoadable(target));
    }

    @Test
    public void immutableSnapshotDimensionLoadingReusesExactSourceValidation() throws Exception {
        Path source = temporaryFolder.newFolder("snapshot-source").toPath();
        Path target = temporaryFolder.getRoot().toPath().resolve("snapshot-target");
        writeValidPack(source);
        PackStaging.copyPackTree(source, target);
        PackValidationResult sourceValidation = new PackValidationResult(
                "snapshot-source", List.of(), List.of("source warning"), 23L);
        PackValidationRegistry.publish(source, sourceValidation,
                PackFingerprints.computePackTreeFingerprint(source.toFile()), PackValidationCache.contextFingerprint());

        IrisData installed = IrisData.openDatapackCompiler(target.toFile());
        try (MockedStatic<IrisData> data = mockStatic(IrisData.class, CALLS_REAL_METHODS)) {
            data.when(() -> IrisData.get(target.toFile())).thenReturn(installed);

            assertEquals("main", PublishedPackValidation.loadInstalledDimension(target, source, "main").getLoadKey());
            assertSame(sourceValidation, PackValidationRegistry.requireLoadable(target));
        } finally {
            installed.close();
        }
    }

    @Test
    public void immutableSnapshotDimensionLoadingRejectsChangedContent() throws Exception {
        Path source = temporaryFolder.newFolder("changed-snapshot-source").toPath();
        Path target = temporaryFolder.getRoot().toPath().resolve("changed-snapshot-target");
        writeValidPack(source);
        PackStaging.copyPackTree(source, target);
        PackValidationRegistry.publish(source, new PackValidationResult("snapshot-source", List.of(), List.of(), 29L),
                PackFingerprints.computePackTreeFingerprint(source.toFile()), PackValidationCache.contextFingerprint());
        Files.writeString(target.resolve("dimensions/main.json"), "{");

        assertThrows(BrokenPackException.class, () -> PublishedPackValidation.loadInstalledDimension(target, source, "main"));
        assertTrue(PackValidationRegistry.isBroken(target));
    }

    @Test
    public void copiedFingerprintMismatchFallsBackToTargetValidation() throws Exception {
        Path root = temporaryFolder.newFolder("mismatched-validation-copy").toPath();
        Path source = root.resolve("source");
        Path target = root.resolve("target");
        writeValidPack(source);
        PackStaging.copyPackTree(source, target);
        String sourceFingerprint = PackFingerprints.computePackTreeFingerprint(source.toFile());
        PackValidationResult sourceValidation = new PackValidationResult(
                "source", List.of(), List.of(), 19L);
        PackValidationRegistry.publish(source, sourceValidation, sourceFingerprint, PackValidationCache.contextFingerprint());
        Files.writeString(target.resolve("dimensions/main.json"), "{");
        String copiedFingerprint = PackFingerprints.computePackTreeFingerprint(target.toFile());

        assertFalse(sourceFingerprint.equals(copiedFingerprint));
        assertThrows(BrokenPackException.class, () -> PublishedPackValidation.validateCopy(
                target,
                source,
                copiedFingerprint));
        assertTrue(PackValidationRegistry.isBroken(target));
        assertSame(sourceValidation, PackValidationRegistry.requireLoadable(source));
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
