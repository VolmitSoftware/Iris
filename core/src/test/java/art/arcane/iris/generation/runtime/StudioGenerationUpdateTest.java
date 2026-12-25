package art.arcane.iris.generation.runtime;

import art.arcane.iris.generation.terrain.IrisDimension;
import art.arcane.iris.generation.terrain.IrisDimensionContractException;
import art.arcane.iris.pack.PackValidationResult;
import art.arcane.iris.pack.PackValidator;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.world.history.GenerationEpoch;
import art.arcane.iris.world.history.GenerationHistory;
import art.arcane.iris.world.history.GenerationHistoryPaths;
import art.arcane.iris.world.history.GenerationPackFingerprint;
import art.arcane.iris.world.history.GenerationRegistryContractFactory;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.mockito.MockedStatic;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.RETURNS_DEEP_STUBS;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

public final class StudioGenerationUpdateTest {
    @Rule
    public final TemporaryFolder temporary = new TemporaryFolder();

    @Test
    public void unchangedSourceNeedsNoSnapshotOrManifestUpdate() throws Exception {
        Path source = temporary.newFolder("unchanged-pack").toPath();
        Files.createDirectories(source.resolve("dimensions"));
        Files.writeString(source.resolve("dimensions/test.json"), "{}");
        String fingerprint = GenerationPackFingerprint.compute(source, GenerationPackFingerprint.CURRENT_VERSION);
        IrisEngine engine = mock(IrisEngine.class);
        GenerationHistory history = mock(GenerationHistory.class);
        GenerationEpoch active = mock(GenerationEpoch.class);
        when(engine.getStudioGenerationSource()).thenReturn(source);
        when(history.activeEpoch()).thenReturn(active);
        when(active.packFingerprintVersion()).thenReturn(GenerationPackFingerprint.CURRENT_VERSION);
        when(active.packFingerprint()).thenReturn(fingerprint);

        assertNull(StudioGenerationUpdate.prepare(engine, history));

        verify(history).activeEpoch();
        verify(history).pendingActivation();
        verifyNoMoreInteractions(history);
    }

    @Test
    public void unchangedAuthoringRootAliasNeedsNoSnapshot() throws Exception {
        Path source = temporary.newFolder("unchanged-alias-target").toPath();
        Files.createDirectories(source.resolve("dimensions"));
        Files.writeString(source.resolve("dimensions/test.json"), "{}");
        Path alias = temporary.getRoot().toPath().resolve("unchanged-alias");
        Files.createSymbolicLink(alias, source);
        String fingerprint = GenerationPackFingerprint.compute(source, GenerationPackFingerprint.CURRENT_VERSION);
        IrisEngine engine = mock(IrisEngine.class);
        GenerationHistory history = mock(GenerationHistory.class);
        GenerationEpoch active = mock(GenerationEpoch.class);
        when(engine.getStudioGenerationSource()).thenReturn(alias);
        when(history.activeEpoch()).thenReturn(active);
        when(active.packFingerprintVersion()).thenReturn(GenerationPackFingerprint.CURRENT_VERSION);
        when(active.packFingerprint()).thenReturn(fingerprint);

        assertNull(StudioGenerationUpdate.prepare(engine, history));

        assertThrows(IOException.class, () -> GenerationPackFingerprint.compute(alias, GenerationPackFingerprint.CURRENT_VERSION));
        verify(history).activeEpoch();
        verify(history).pendingActivation();
        verifyNoMoreInteractions(history);
    }

    @Test
    public void changedAuthoringRootAliasReachesValidationAndCleansRejectedSnapshot() throws Exception {
        Path source = temporary.newFolder("changed-alias-target").toPath();
        Files.createDirectories(source.resolve("dimensions"));
        Files.writeString(source.resolve("dimensions/test.json"), "{}");
        Path alias = temporary.getRoot().toPath().resolve("changed-alias");
        Files.createSymbolicLink(alias, source);
        GenerationHistoryPaths paths = GenerationHistoryPaths.forDimension(temporary.newFolder("alias-world").toPath());
        Files.createDirectories(paths.generationRoot());
        Files.writeString(paths.manifest(), "unchanged manifest");
        IrisEngine engine = mock(IrisEngine.class);
        when(engine.getStudioGenerationSource()).thenReturn(alias);
        GenerationHistory history = mock(GenerationHistory.class);
        GenerationEpoch active = mock(GenerationEpoch.class);
        when(history.activeEpoch()).thenReturn(active);
        when(history.paths()).thenReturn(paths);
        when(active.packFingerprintVersion()).thenReturn(GenerationPackFingerprint.CURRENT_VERSION);
        when(active.packFingerprint()).thenReturn("0".repeat(64));

        IOException failure = assertThrows(IOException.class, () -> StudioGenerationUpdate.prepare(engine, history));

        assertTrue(failure.getMessage(), failure.getMessage().contains(
                "Studio pack update is invalid: Dimension 'test' declares no regions."));
        assertEquals("unchanged manifest", Files.readString(paths.manifest()));
        try (Stream<Path> entries = Files.list(paths.generationRoot())) {
            assertEquals(1L, entries.count());
        }
        verify(history, times(2)).activeEpoch();
        verify(history).paths();
        verifyNoMoreInteractions(history);
    }

    @Test
    public void authoringRootAliasStillRejectsInternalFileAndDirectoryLinks() throws Exception {
        for (boolean directory : List.of(false, true)) {
            Path source = temporary.newFolder("internal-link-pack-" + directory).toPath();
            Path outside = directory ? temporary.newFolder("external-directory").toPath()
                    : temporary.newFile("external-file.json").toPath();
            Files.createSymbolicLink(source.resolve("linked-resource"), outside);
            Path alias = temporary.getRoot().toPath().resolve("unsafe-alias-" + directory);
            Files.createSymbolicLink(alias, source);
            IrisEngine engine = mock(IrisEngine.class);
            when(engine.getStudioGenerationSource()).thenReturn(alias);
            GenerationHistory history = mock(GenerationHistory.class);

            IOException failure = assertThrows(IOException.class, () -> StudioGenerationUpdate.prepare(engine, history));

            assertTrue(failure.getMessage(), failure.getMessage().contains("rejected symbolic link"));
            verifyNoInteractions(history);
        }
    }

    @Test
    public void invalidPackLeavesManifestUntouchedAndRemovesItsTemporarySnapshot() throws Exception {
        Path source = temporary.newFolder("invalid-pack").toPath();
        Files.writeString(source.resolve("pack.json"), "{}");
        Path world = temporary.newFolder("invalid-world").toPath();
        GenerationHistoryPaths paths = GenerationHistoryPaths.forDimension(world);
        Files.createDirectories(paths.generationRoot());
        Files.writeString(paths.manifest(), "unchanged manifest");
        IrisEngine engine = mock(IrisEngine.class);
        GenerationHistory history = mock(GenerationHistory.class);
        GenerationEpoch active = mock(GenerationEpoch.class);
        when(engine.getStudioGenerationSource()).thenReturn(source);
        when(history.activeEpoch()).thenReturn(active);
        when(history.paths()).thenReturn(paths);
        when(active.packFingerprintVersion()).thenReturn(GenerationPackFingerprint.CURRENT_VERSION);
        when(active.packFingerprint()).thenReturn("0".repeat(64));

        IOException failure = assertThrows(IOException.class, () -> StudioGenerationUpdate.prepare(engine, history));

        assertTrue(failure.getMessage().contains("Missing dimensions/ folder"));
        assertEquals("unchanged manifest", Files.readString(paths.manifest()));
        try (Stream<Path> entries = Files.list(paths.generationRoot())) {
            assertEquals(1L, entries.count());
        }
        verify(history, times(2)).activeEpoch();
        verify(history).paths();
        verifyNoMoreInteractions(history);
    }

    @Test
    public void invalidAnchorCannotStageOrPromoteStudioUpdate() throws Exception {
        Path source = temporary.newFolder("invalid-anchor-pack").toPath();
        Files.createDirectories(source.resolve("dimensions"));
        Files.writeString(source.resolve("dimensions/test.json"), """
                {"structures":[{"placementId":"village","anchor":"CAVE_FLOOR",
                  "nativeStructures":[{"structure":"minecraft:village_plains"}]}]}
                """);
        GenerationHistoryPaths paths = GenerationHistoryPaths.forDimension(
                temporary.newFolder("invalid-anchor-world").toPath());
        Files.createDirectories(paths.generationRoot());
        Files.writeString(paths.manifest(), "unchanged manifest");
        IrisEngine engine = mock(IrisEngine.class);
        GenerationHistory history = mock(GenerationHistory.class);
        GenerationEpoch active = mock(GenerationEpoch.class);
        when(engine.getStudioGenerationSource()).thenReturn(source);
        when(history.activeEpoch()).thenReturn(active);
        when(history.paths()).thenReturn(paths);
        when(active.packFingerprintVersion()).thenReturn(GenerationPackFingerprint.CURRENT_VERSION);
        when(active.packFingerprint()).thenReturn("0".repeat(64));

        IOException failure = assertThrows(IOException.class, () -> StudioGenerationUpdate.prepare(engine, history));

        assertTrue(failure.getMessage(), failure.getMessage().contains(
                "Dimension 'test' structures[0].anchor must be one of"));
        assertEquals("unchanged manifest", Files.readString(paths.manifest()));
        try (Stream<Path> entries = Files.list(paths.generationRoot())) {
            assertEquals(1L, entries.count());
        }
        verify(history, times(2)).activeEpoch();
        verify(history).paths();
        verifyNoMoreInteractions(history);
    }

    @Test
    public void aDimensionThatCannotHotloadIsNamedBeforeTheRegistryIsCompared() {
        IrisDimension replacement = new IrisDimension();
        IrisData data = mock(IrisData.class, RETURNS_DEEP_STUBS);
        when(data.getDataFolder()).thenReturn(temporary.getRoot());
        when(data.getDimensionLoader().load("test")).thenReturn(replacement);
        IrisEngine engine = mock(IrisEngine.class, RETURNS_DEEP_STUBS);
        when(engine.getDimension().getLoadKey()).thenReturn("test");
        PackValidationResult loadable = mock(PackValidationResult.class);
        when(loadable.isLoadable()).thenReturn(true);
        IrisDimensionContractException reopen = new IrisDimensionContractException("Close the studio world and open it again.");
        doThrow(reopen).when(engine.getPlatformHooks()).validateDimensionHotload(engine, replacement);

        try (MockedStatic<PackValidator> validator = mockStatic(PackValidator.class);
             MockedStatic<GenerationRegistryContractFactory> registry = mockStatic(GenerationRegistryContractFactory.class)) {
            validator.when(() -> PackValidator.validateStudio(temporary.getRoot(), data)).thenReturn(loadable);

            assertSame(reopen, assertThrows(IrisDimensionContractException.class,
                    () -> StudioGenerationUpdate.check(engine, data, null, temporary.getRoot().toPath())));
            registry.verifyNoInteractions();
        }
    }
}
