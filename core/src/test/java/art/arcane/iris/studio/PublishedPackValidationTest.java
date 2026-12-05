package art.arcane.iris.studio;

import art.arcane.iris.pack.PackFingerprints;

import art.arcane.iris.pack.PackValidation;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.pack.BrokenPackException;
import art.arcane.iris.pack.PackValidationRegistry;
import art.arcane.iris.pack.PackValidationResult;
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
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.mockito.AdditionalAnswers.delegatesTo;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.CALLS_REAL_METHODS;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

public class PublishedPackValidationTest {
    private static final String LIVE_CONTEXT = PackValidation.LIVE.contextFingerprint();

    @ClassRule
    public static final PlatformLeakGuard PLATFORM_GUARD = PlatformLeakGuard.clean();

    @Rule
    public TemporaryFolder temporaryFolder = new TemporaryFolder();

    private final PackValidation validation = mock(PackValidation.class, delegatesTo(PackValidation.LIVE));
    private final PublishedPackValidation published = new PublishedPackValidation(validation);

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

        PackValidationResult validated = published.validate(packRoot);

        assertTrue(validated.isLoadable());
        assertSame(validated, PackValidationRegistry.requireLoadable(packRoot));

        Files.writeString(packRoot.resolve("dimensions/main.json"), "{");
        assertThrows(BrokenPackException.class, () -> published.validate(packRoot));
        assertTrue(PackValidationRegistry.isBroken(packRoot));
    }

    @Test
    public void unchangedGenerationCandidateReusesStartupValidation() throws Exception {
        Path source = temporaryFolder.newFolder("validated-generation-source").toPath();
        writeValidPack(source);
        PackValidationResult validation = new PackValidationResult(
                "validated-generation-source", List.of(), List.of("retained warning"), 31L);
        PackValidationRegistry.publish(source, validation,
                PackFingerprints.computePackTreeFingerprint(source.toFile()), LIVE_CONTEXT, LIVE_CONTEXT);
        String fingerprint = GenerationPackFingerprint.compute(source, GenerationPackFingerprint.CURRENT_VERSION);

        assertSame(validation, published.validateCandidate(source, fingerprint));
        verify(this.validation, never()).validate(any());
        assertSame(validation, PackValidationRegistry.getMatching(source, fingerprint, LIVE_CONTEXT));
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
        doReturn(sourceValidation).when(validation).validate(source.toFile());
        doReturn(duplicateValidation).when(validation).validate(target.toFile());
        assertSame(sourceValidation, published.validateCandidate(source, fingerprint));
        PackStaging.copyPackTree(source, target);
        String copiedFingerprint = PackFingerprints.computePackTreeFingerprint(target.toFile());

        assertSame(sourceValidation, published.validateCopy(target, source, copiedFingerprint));
        verify(validation).validate(source.toFile());
        verify(validation, times(1)).validate(any());
    }

    @Test
    public void sourceChangedDuringSemanticValidationCannotPublishReusableResult() throws Exception {
        Path source = temporaryFolder.newFolder("changing-validation-source").toPath();
        writeValidPack(source);
        String fingerprint = GenerationPackFingerprint.compute(source, GenerationPackFingerprint.CURRENT_VERSION);
        PackValidationResult validation = new PackValidationResult(
                "changing-validation-source", List.of(), List.of(), 53L);
        doAnswer(invocation -> {
            Files.writeString(source.resolve("dimensions/main.json"), "{\"name\":\"changed\"}");
            return validation;
        }).when(this.validation).validate(source.toFile());

        assertThrows(IllegalStateException.class,
                () -> published.validateCandidate(source, fingerprint));
        assertNull(PackValidationRegistry.get(source));
        assertNull(PackValidationRegistry.getMatching(source,
                PackFingerprints.computePackTreeFingerprint(source.toFile()), LIVE_CONTEXT));
    }

    @Test
    public void registryContextChangedDuringSemanticValidationCannotPublishReusableResult() throws Exception {
        Path source = temporaryFolder.newFolder("changing-context-source").toPath();
        writeValidPack(source);
        String fingerprint = GenerationPackFingerprint.compute(source, GenerationPackFingerprint.CURRENT_VERSION);
        PackValidationResult validation = new PackValidationResult(
                "changing-context-source", List.of(), List.of(), 59L);
        AtomicReference<String> context = new AtomicReference<>("before");
        doAnswer(invocation -> context.get()).when(this.validation).contextFingerprint();
        doAnswer(invocation -> {
            context.set("after");
            return validation;
        }).when(this.validation).validate(source.toFile());

        assertThrows(IllegalStateException.class,
                () -> published.validateCandidate(source, fingerprint));
        assertNull(PackValidationRegistry.get(source));
    }

    @Test
    public void editedGenerationCandidateCannotReuseStartupValidation() throws Exception {
        Path source = temporaryFolder.newFolder("edited-generation-source").toPath();
        writeValidPack(source);
        PackValidationRegistry.publish(source, new PackValidationResult(
                        "edited-generation-source", List.of(), List.of(), 37L),
                PackFingerprints.computePackTreeFingerprint(source.toFile()), LIVE_CONTEXT, LIVE_CONTEXT);
        Files.writeString(source.resolve("dimensions/main.json"), "{");
        String fingerprint = GenerationPackFingerprint.compute(source, GenerationPackFingerprint.CURRENT_VERSION);

        assertThrows(BrokenPackException.class,
                () -> published.validateCandidate(source, fingerprint));
        assertTrue(PackValidationRegistry.isBroken(source));
    }

    @Test
    public void unchangedBrokenGenerationCandidateRetainsValidationFailure() throws Exception {
        Path source = temporaryFolder.newFolder("rejected-generation-source").toPath();
        writeValidPack(source);
        PackValidationResult validation = new PackValidationResult(
                "rejected-generation-source", List.of("registry content unavailable"), List.of(), 41L);
        PackValidationRegistry.publish(source, validation,
                PackFingerprints.computePackTreeFingerprint(source.toFile()), LIVE_CONTEXT, LIVE_CONTEXT);
        String fingerprint = GenerationPackFingerprint.compute(source, GenerationPackFingerprint.CURRENT_VERSION);

        assertThrows(BrokenPackException.class,
                () -> published.validateCandidate(source, fingerprint));
        verify(this.validation, never()).validate(any());
        assertSame(validation, PackValidationRegistry.getMatching(source, fingerprint, LIVE_CONTEXT));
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
        PackValidationRegistry.publish(source, sourceValidation, sourceFingerprint, LIVE_CONTEXT, LIVE_CONTEXT);

        PackValidationResult reused = published.validateCopy(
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
                PackFingerprints.computePackTreeFingerprint(source.toFile()), LIVE_CONTEXT, LIVE_CONTEXT);

        IrisData installed = IrisData.openDatapackCompiler(target.toFile());
        try (MockedStatic<IrisData> data = mockStatic(IrisData.class, CALLS_REAL_METHODS)) {
            data.when(() -> IrisData.get(target.toFile())).thenReturn(installed);

            assertEquals("main", published.loadInstalledDimension(target, source, "main").getLoadKey());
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
                PackFingerprints.computePackTreeFingerprint(source.toFile()), LIVE_CONTEXT, LIVE_CONTEXT);
        Files.writeString(target.resolve("dimensions/main.json"), "{");

        assertThrows(BrokenPackException.class, () -> published.loadInstalledDimension(target, source, "main"));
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
        PackValidationRegistry.publish(source, sourceValidation, sourceFingerprint, LIVE_CONTEXT, LIVE_CONTEXT);
        Files.writeString(target.resolve("dimensions/main.json"), "{");
        String copiedFingerprint = PackFingerprints.computePackTreeFingerprint(target.toFile());

        assertFalse(sourceFingerprint.equals(copiedFingerprint));
        assertThrows(BrokenPackException.class, () -> published.validateCopy(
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
