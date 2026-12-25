package art.arcane.iris.modded.command;

import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.modded.IrisModdedChunkGenerator;
import art.arcane.iris.modded.ModdedDimensionManager;
import art.arcane.iris.modded.ModdedEngineBootstrap;
import art.arcane.iris.modded.ModdedServiceManager;
import art.arcane.iris.modded.service.ModdedStudioHotloadService;
import art.arcane.iris.spi.IrisPlatform;
import art.arcane.iris.spi.IrisPlatforms;
import art.arcane.iris.studio.editor.OpenStudios;
import art.arcane.volmlib.nativelib.terrain.NativeWorld;
import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import org.junit.After;
import org.junit.Before;
import org.junit.BeforeClass;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.mockito.MockedStatic;

import java.io.File;
import java.io.IOException;
import java.util.List;
import java.util.concurrent.CompletableFuture;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.when;

public class ModdedStudiosTest {
    private static final String STUDIO = "irisworldgen:studio_builder";

    @Rule
    public TemporaryFolder temporary = new TemporaryFolder();
    private final IrisModdedChunkGenerator generator = mock(IrisModdedChunkGenerator.class);
    private final ModdedStudioHotloadService hotloads = mock(ModdedStudioHotloadService.class);
    private MockedStatic<ModdedDimensionManager> dimensions;
    private MockedStatic<ModdedEngineBootstrap> bootstrap;
    private File packs;

    @BeforeClass
    public static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @Before
    public void prepare() throws IOException {
        packs = temporary.newFolder("packs");
        IrisPlatform server = mock(IrisPlatform.class);
        when(server.packsFolderNoCreate()).thenReturn(packs);
        IrisPlatforms.unbind();
        IrisPlatforms.bind(server);
        dimensions = mockStatic(ModdedDimensionManager.class);
        dimensions.when(ModdedDimensionManager::handles).thenReturn(List.of(handle(STUDIO), handle("irisworldgen:island")));
        ModdedServiceManager services = mock(ModdedServiceManager.class);
        when(services.service(ModdedStudioHotloadService.class)).thenReturn(hotloads);
        bootstrap = mockStatic(ModdedEngineBootstrap.class);
        bootstrap.when(ModdedEngineBootstrap::services).thenReturn(services);
    }

    @After
    public void release() {
        bootstrap.close();
        dimensions.close();
        IrisPlatforms.unbind();
    }

    private ModdedDimensionManager.Handle handle(String dimensionId) {
        return new ModdedDimensionManager.Handle(dimensionId, "demo", "demo", 1L, mock(NativeWorld.class), generator);
    }

    @Test
    public void onlyStudioDimensionsReadAPackInTheAuthoringFolder() {
        List<OpenStudios.Studio> studios = new ModdedStudios().list();

        assertEquals(1, studios.size());
        assertEquals(packs.toPath().resolve("demo"), studios.getFirst().pack());
    }

    @Test
    public void aStudioWithoutAnEngineIsNotReady() {
        CompletableFuture<Void> refused = new ModdedStudios().list().getFirst().hotload().get();

        assertTrue(refused.isCompletedExceptionally());
        assertEquals("Studio is not ready for hotload.", refused.exceptionNow().getMessage());
    }

    @Test
    public void theHotloadOfItsEngineIsTheResult() {
        Engine engine = mock(Engine.class);
        CompletableFuture<Void> running = new CompletableFuture<>();
        when(generator.engineIfBound()).thenReturn(engine);
        when(hotloads.queueHotload(STUDIO, engine)).thenReturn(running);

        assertSame(running, new ModdedStudios().list().getFirst().hotload().get());
    }
}
