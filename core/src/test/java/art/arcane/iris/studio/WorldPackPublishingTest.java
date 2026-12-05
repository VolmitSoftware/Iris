package art.arcane.iris.studio;

import art.arcane.iris.pack.datapack.IrisDatapackInstaller;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.pack.PackValidationRegistry;
import art.arcane.iris.generation.runtime.PreservationRegistry;
import art.arcane.iris.generation.terrain.IrisDimension;
import art.arcane.iris.platform.bukkit.plugin.VolmitSender;
import art.arcane.iris.spi.IrisLogging;
import art.arcane.iris.spi.IrisServices;
import art.arcane.iris.world.history.GenerationHistory;
import art.arcane.iris.world.task.Scheduler;
import art.arcane.iris.testsupport.PlatformLeakGuard;
import art.arcane.iris.testsupport.RegisteredService;
import org.junit.After;
import org.junit.Before;
import org.junit.ClassRule;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.mockito.MockedStatic;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

public class WorldPackPublishingTest {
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
    public void brokenSourceIsRejectedBeforeOpeningOrChangingWorldHistory() throws Exception {
        Path source = temporaryFolder.newFolder("invalid-generation-update").toPath();
        writeValidPack(source);
        Files.writeString(source.resolve("biomes/biome.json"), "{");
        Path world = temporaryFolder.newFolder("untouched-generation-world").toPath();
        Files.writeString(world.resolve("level.dat"), "world-state");
        IrisData sourceData = mock(IrisData.class);
        when(sourceData.getDataFolder()).thenReturn(source.toFile());
        IrisDimension dimension = new IrisDimension();
        dimension.setLoadKey("main");
        dimension.setLoader(sourceData);
        VolmitSender sender = mock(VolmitSender.class);

        try (MockedStatic<Scheduler> scheduler = mockStatic(Scheduler.class);
             MockedStatic<IrisLogging> logging = mockStatic(IrisLogging.class);
             MockedStatic<GenerationHistory> history = mockStatic(GenerationHistory.class);
             RegisteredService<IrisDatapackInstaller> installer = RegisteredService.mocked(IrisDatapackInstaller.class)) {
            assertNull(WorldPackPublishing.replaceIntoWorld(sender, dimension, world.toFile(), 42L));

            history.verifyNoInteractions();
            verifyNoInteractions(installer.service());
            assertFalse(Files.exists(world.resolve("iris")));
            assertEquals("world-state", Files.readString(world.resolve("level.dat")));
            assertTrue(PackValidationRegistry.isBroken(source));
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
