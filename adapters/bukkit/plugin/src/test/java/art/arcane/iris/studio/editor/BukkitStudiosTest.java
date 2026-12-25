package art.arcane.iris.studio.editor;

import art.arcane.iris.Iris;
import art.arcane.iris.platform.generation.PlatformChunkGenerator;
import art.arcane.iris.studio.StudioSVC;
import art.arcane.iris.studio.workspace.IrisProject;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.mockito.MockedStatic;

import java.io.File;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CompletableFuture;

import static org.junit.Assert.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.when;

public class BukkitStudiosTest {
    private final StudioSVC service = mock(StudioSVC.class);
    private final IrisProject project = new IrisProject(new File("packs/demo"));
    private final BukkitStudios studios = new BukkitStudios();
    private MockedStatic<Iris> iris;

    @Before
    public void prepare() {
        iris = mockStatic(Iris.class);
        iris.when(() -> Iris.service(StudioSVC.class)).thenReturn(service);
    }

    @After
    public void release() {
        iris.close();
    }

    private String reload() {
        return StudioReload.run(studios.list(), Duration.ofSeconds(5)).toString();
    }

    @Test
    public void onlyAnOpenProjectIsListed() {
        assertEquals(List.of(), studios.list());

        when(service.getActiveProject()).thenReturn(project);

        assertEquals(1, studios.list().size());
        assertEquals(Path.of("packs/demo"), studios.list().getFirst().pack());
    }

    @Test
    public void theResultOfTheHotloadIsPassedOn() {
        when(service.getActiveProject()).thenReturn(project);
        assertEquals("[\"Studio is not ready for hotload.\"]", reload());

        PlatformChunkGenerator generator = mock(PlatformChunkGenerator.class);
        project.setActiveProvider(generator);
        when(generator.hotloadAsync()).thenReturn(CompletableFuture.completedFuture(null));
        assertEquals("[]", reload());

        when(generator.hotloadAsync()).thenReturn(CompletableFuture.failedFuture(new IllegalStateException("No biome.")));
        assertEquals("[\"No biome.\"]", reload());
    }
}
