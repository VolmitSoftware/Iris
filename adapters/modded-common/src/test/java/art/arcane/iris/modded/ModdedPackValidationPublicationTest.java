package art.arcane.iris.modded;

import art.arcane.iris.modded.command.ModdedPackCommands;
import art.arcane.iris.pack.BrokenPackException;
import art.arcane.iris.pack.PackValidation;
import art.arcane.iris.pack.PackValidationRegistry;
import art.arcane.iris.pack.PackValidationResult;
import art.arcane.iris.testsupport.LogCapture;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.mockito.MockedStatic;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.attribute.FileTime;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.fail;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

public class ModdedPackValidationPublicationTest {
    @Rule
    public TemporaryFolder temporaryFolder = new TemporaryFolder();

    private final AtomicReference<String> context = new AtomicReference<>("context");
    private final PackValidation validation = mock(PackValidation.class);

    @Before
    public void pinValidationContext() {
        when(validation.contextFingerprint()).thenAnswer(ignored -> context.get());
    }

    @After
    public void clearValidation() {
        PackValidationRegistry.clear();
    }

    @Test
    public void repeatedSnapshotValidationParsesUnchangedPackOnce() throws Exception {
        File root = temporaryFolder.newFolder("snapshot");
        PackValidationResult result = loadable(root);
        when(validation.validate(root)).thenReturn(result);
        assertSame(result, ModdedGenerationHistoryStorage.validatePack(root.toPath(), null, validation));
        assertSame(result, ModdedGenerationHistoryStorage.validatePack(root.toPath(), null, validation));
        verify(validation, times(1)).validate(root);
    }

    @Test
    public void snapshotValidationRejectsChangedBytesWithPreservedTimestamp() throws Exception {
        File root = temporaryFolder.newFolder("snapshot");
        File content = new File(root, "content.json");
        Files.writeString(content.toPath(), "valid");
        FileTime timestamp = Files.getLastModifiedTime(content.toPath());
        PackValidationResult broken = new PackValidationResult(root.getName(), List.of("invalid"), List.of(), 1L);
        when(validation.validate(root)).thenReturn(loadable(root), broken);
        ModdedGenerationHistoryStorage.validatePack(root.toPath(), null, validation);
        Files.writeString(content.toPath(), "wrong");
        Files.setLastModifiedTime(content.toPath(), timestamp);
        assertThrows(BrokenPackException.class,
                () -> ModdedGenerationHistoryStorage.validatePack(root.toPath(), null, validation));
        assertThrows(BrokenPackException.class,
                () -> ModdedGenerationHistoryStorage.validatePack(root.toPath(), null, validation));
        verify(validation, times(2)).validate(root);
    }

    @Test
    public void snapshotValidationReparsesChangedRegistryContext() throws Exception {
        File root = temporaryFolder.newFolder("snapshot");
        context.set("first");
        PackValidationResult first = loadable(root);
        PackValidationResult second = loadable(root);
        when(validation.validate(root)).thenReturn(first, second);
        assertSame(first, ModdedGenerationHistoryStorage.validatePack(root.toPath(), null, validation));
        context.set("second");
        assertSame(second, ModdedGenerationHistoryStorage.validatePack(root.toPath(), null, validation));
        verify(validation, times(2)).validate(root);
    }

    @Test
    public void validationPublishesTheCanonicalRootAndPackName() throws Exception {
        File root = temporaryFolder.newFolder("terrain");
        File equivalent = new File(root, ".");
        PackValidationResult result = loadable(root);
        when(validation.validate(equivalent)).thenReturn(result);

        assertSame(result, ModdedStartup.validatePack(equivalent, validation));

        assertSame(result, PackValidationRegistry.requireLoadable(root.toPath()));
        assertSame(result, PackValidationRegistry.requireLoadable(root.getName()));
    }

    @Test
    public void rootInvalidationCannotReusePackNameValidation() throws Exception {
        File root = temporaryFolder.newFolder("terrain");
        PackValidationRegistry.publish(loadable(root));
        PackValidationResult replacement = loadable(root);
        try (MockedStatic<ModdedPackCommands> commands = mockStatic(ModdedPackCommands.class)) {
            commands.when(ModdedPackCommands::packsRoot).thenReturn(root.getParentFile());
            when(validation.validate(root)).thenReturn(replacement);

            assertSame(replacement, ModdedStartup.requirePackForWorldCreation(root.getName(), validation));

            verify(validation).validate(root);
            assertSame(replacement, PackValidationRegistry.requireLoadable(root.toPath()));
        }
    }

    @Test
    public void changedContentWithPreservedTimestampCannotReuseValidation() throws Exception {
        File root = temporaryFolder.newFolder("terrain");
        File content = new File(root, "dimension.json");
        Files.writeString(content.toPath(), "valid");
        PackValidationResult original = loadable(root);
        PackValidationResult broken = new PackValidationResult(root.getName(), List.of("invalid"), List.of(),
                System.currentTimeMillis());
        try (MockedStatic<ModdedPackCommands> commands = mockStatic(ModdedPackCommands.class)) {
            commands.when(ModdedPackCommands::packsRoot).thenReturn(root.getParentFile());
            when(validation.validate(root)).thenReturn(original, broken);
            ModdedStartup.validatePack(root, validation);
            Files.writeString(content.toPath(), "wrong");
            Files.setLastModifiedTime(content.toPath(), FileTime.fromMillis(1L));
            Files.setLastModifiedTime(root.toPath(), FileTime.fromMillis(1L));

            assertThrows(BrokenPackException.class,
                    () -> ModdedStartup.requirePackForWorldCreation(root.getName(), validation));
        }
    }

    @Test
    public void externalEditDuringValidationCannotPublishMixedSnapshot() throws Exception {
        File root = temporaryFolder.newFolder("terrain");
        File content = new File(root, "dimension.json");
        Files.writeString(content.toPath(), "original");
        when(validation.validate(root)).thenAnswer(invocation -> {
            Files.writeString(content.toPath(), "changed");
            return loadable(root);
        });

        assertThrows(BrokenPackException.class, () -> ModdedStartup.validatePack(root, validation));
        assertNull(PackValidationRegistry.get(root.toPath()));
    }

    @Test
    public void mutationDuringValidationPreventsStalePublication() throws Exception {
        File root = temporaryFolder.newFolder("terrain");
        when(validation.validate(root)).thenAnswer(invocation -> {
            try (PackValidationRegistry.RootMutation mutation = PackValidationRegistry.beginRootMutation(root.toPath())) {
                return loadable(root);
            }
        });

        try {
            ModdedStartup.validatePack(root, validation);
            fail("Changed pack must reject stale validation");
        } catch (BrokenPackException expected) {
            assertNull(PackValidationRegistry.get(root.toPath()));
            assertNull(PackValidationRegistry.get(root.getName()));
        }
    }

    @Test
    public void validationFailurePublishesBlockedRoot() throws Exception {
        File root = temporaryFolder.newFolder("terrain");
        try (LogCapture logs = LogCapture.open()) {
            IllegalStateException invalid = new IllegalStateException("Invalid terrain");
            when(validation.validate(root)).thenThrow(invalid);

            PackValidationResult result = ModdedStartup.validatePack(root, validation);

            assertFalse(result.isLoadable());
            assertSame(result, PackValidationRegistry.get(root.toPath()));
            assertSame(result, PackValidationRegistry.get(root.getName()));
            logs.assertOnlyReported("Iris pack validation failed for 'terrain'", invalid);
        }
    }

    @Test
    public void snapshotReusesTheValidationOfAnIdenticalValidatedSource() throws Exception {
        File source = temporaryFolder.newFolder("overworld");
        Files.writeString(new File(source, "dimension.json").toPath(), "terrain");
        File snapshot = temporaryFolder.newFolder("epoch", "pack");
        Files.writeString(new File(snapshot, "dimension.json").toPath(), "terrain");
        PackValidationResult sourceResult = loadable(source);
        when(validation.validate(source)).thenReturn(sourceResult);
        ModdedStartup.validatePack(source, validation);

        assertSame(sourceResult, ModdedGenerationHistoryStorage.validatePack(snapshot.toPath(), source.toPath(), validation));

        verify(validation, never()).validate(snapshot);
        assertSame(sourceResult, PackValidationRegistry.requireLoadable(snapshot.toPath()));
    }

    @Test
    public void snapshotThatDiffersFromItsSourceIsValidatedOnItsOwn() throws Exception {
        File source = temporaryFolder.newFolder("overworld");
        Files.writeString(new File(source, "dimension.json").toPath(), "terrain");
        File snapshot = temporaryFolder.newFolder("epoch", "pack");
        Files.writeString(new File(snapshot, "dimension.json").toPath(), "older terrain");
        PackValidationResult snapshotResult = loadable(snapshot);
        when(validation.validate(source)).thenReturn(loadable(source));
        when(validation.validate(snapshot)).thenReturn(snapshotResult);
        ModdedStartup.validatePack(source, validation);

        assertSame(snapshotResult, ModdedGenerationHistoryStorage.validatePack(snapshot.toPath(), source.toPath(), validation));

        verify(validation, times(1)).validate(snapshot);
    }

    private static PackValidationResult loadable(File root) {
        return new PackValidationResult(root.getName(), List.of(), List.of(), System.currentTimeMillis());
    }
}
