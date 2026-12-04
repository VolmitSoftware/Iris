package art.arcane.iris.studio;

import art.arcane.iris.generation.runtime.PreservationRegistry;
import art.arcane.iris.pack.PackValidationRegistry;
import art.arcane.iris.pack.PackValidationResult;
import art.arcane.iris.pack.PackValidator;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.spi.IrisServices;
import art.arcane.iris.testsupport.PlatformLeakGuard;
import org.junit.After;
import org.junit.Before;
import org.junit.ClassRule;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.mock;

public class StudioProjectScaffoldTest {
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
    public void createsLocalStarterWithoutARepositoryDownload() throws IOException {
        File workspace = temporaryFolder.newFolder("starter-workspace");

        StudioProjectScaffold.createStarterProject(workspace, "new_pack");

        Path project = workspace.toPath().resolve("new_pack");
        assertTrue(Files.isRegularFile(project.resolve("dimensions/new_pack.json")));
        assertTrue(Files.isRegularFile(project.resolve("regions/starter.json")));
        assertTrue(Files.isRegularFile(project.resolve("biomes/starter.json")));
        assertTrue(Files.isRegularFile(project.resolve("generators/flat.json")));
        assertTrue(Files.isRegularFile(project.resolve("new_pack.code-workspace")));
        PackValidationResult validation = PackValidator.validate(project.toFile());
        assertTrue(validation.getBlockingErrors().toString(), validation.isLoadable());
    }

    @Test
    public void starterCreationNeverDeletesAnExistingTarget() throws IOException {
        File workspace = temporaryFolder.newFolder("occupied-starter-workspace");
        Path occupied = workspace.toPath().resolve("occupied");
        Files.createDirectories(occupied);
        Path marker = occupied.resolve("marker.txt");
        Files.writeString(marker, "owned");

        assertThrows(IOException.class, () -> StudioProjectScaffold.createStarterProject(workspace, "occupied"));

        assertTrue(Files.isRegularFile(marker));
    }

    @Test
    public void createdProjectRollbackEvictsOnlyItsCachedLoaderBeforeDeletion() throws IOException {
        Path root = temporaryFolder.newFolder("project-cache-rollback").toPath();
        Path project = root.resolve("created_project");
        Path sibling = root.resolve("existing_project");
        Files.createDirectories(project.resolve("dimensions"));
        Files.writeString(project.resolve("dimensions/created_project.json"), "{}");
        Files.createDirectories(sibling.resolve("dimensions"));
        Files.writeString(sibling.resolve("dimensions/existing_project.json"), "{}");
        IrisData createdData = IrisData.get(project.toFile());
        IrisData siblingData = IrisData.get(sibling.toFile());

        try {
            assertSame(createdData, IrisData.getLoaded(project.toFile()).orElse(null));
            assertNull(StudioProjectScaffold.rollbackCreatedProjectFiles(project.toFile()));

            assertTrue(IrisData.getLoaded(project.toFile()).isEmpty());
            assertFalse(Files.exists(project));
            assertSame(siblingData, IrisData.getLoaded(sibling.toFile()).orElse(null));
            assertTrue(Files.isDirectory(sibling));
        } finally {
            IrisData.getLoaded(project.toFile()).ifPresent(IrisData::close);
            IrisData.getLoaded(sibling.toFile()).ifPresent(IrisData::close);
        }
    }
}
