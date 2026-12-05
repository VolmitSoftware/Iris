package art.arcane.iris.world;

import art.arcane.iris.integration.MultiverseCoreLink;
import art.arcane.iris.pack.datapack.DatapackIngestService;
import art.arcane.iris.pack.datapack.DatapackServices;
import art.arcane.iris.pack.datapack.InstalledDatapackVerifier;
import art.arcane.iris.pack.datapack.IrisDatapackInstaller;
import art.arcane.iris.pack.datapack.LoadedDatapackRuntime;
import art.arcane.iris.pack.datapack.ServerRestart;
import art.arcane.iris.configuration.IrisSettings;
import art.arcane.iris.platform.bukkit.BukkitWorldGenerator;
import art.arcane.iris.platform.generation.PlatformChunkGenerator;
import art.arcane.iris.world.runtime.WorldDeletionQueue;
import art.arcane.iris.world.runtime.WorldRuntimeControlAccess;
import art.arcane.volmlib.util.bukkit.WorldIdentity;
import org.bukkit.NamespacedKey;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.mockito.MockedStatic;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

public class IrisCreatorRollbackTest {
    @Rule
    public TemporaryFolder temporary = new TemporaryFolder();

    @Test
    public void failedStagedGeneratorClosePreservesWorldFilesForStartupDeletion() throws Exception {
        Path storage = temporary.newFolder("failed-world").toPath();
        Path region = storage.resolve("region.mca");
        byte[] bytes = new byte[]{4, 9, 2};
        Files.write(region, bytes);
        IOException closeFailure = new IOException("generator close failed");
        IllegalStateException creationFailure = new IllegalStateException("creation failed");
        WorldDeletionQueue queue = mock(WorldDeletionQueue.class);

        rollback(storage, CompletableFuture.failedFuture(closeFailure), creationFailure, queue);

        assertArrayEquals(bytes, Files.readAllBytes(region));
        assertSame(closeFailure, creationFailure.getSuppressed()[0]);
        verify(queue).queueExactForStartupDeletion(List.of("rollback_test"));
    }

    @Test
    public void successfulStagedGeneratorCloseStillDeletesPartialWorldImmediately() throws Exception {
        Path storage = temporary.newFolder("closed-world").toPath();
        Files.write(storage.resolve("region.mca"), new byte[]{4, 9, 2});
        WorldDeletionQueue queue = mock(WorldDeletionQueue.class);

        rollback(storage, CompletableFuture.completedFuture(null), new IllegalStateException("creation failed"), queue);

        assertFalse(Files.exists(storage));
        verifyNoInteractions(queue);
    }

    private static WorldCreationServices services(WorldDeletionQueue queue) {
        DatapackServices datapacks = new DatapackServices(mock(LoadedDatapackRuntime.class), mock(ServerRestart.class),
                mock(IrisDatapackInstaller.class), mock(InstalledDatapackVerifier.class), mock(DatapackIngestService.class));
        return new WorldCreationServices(datapacks, mock(MultiverseCoreLink.class), mock(WorldRuntimeControlAccess.class), queue,
                mock(BukkitWorldGenerator.Factory.class));
    }

    private static void rollback(Path storage, CompletableFuture<Void> close, Throwable failure,
                                 WorldDeletionQueue queue) throws Exception {
        NamespacedKey key = new NamespacedKey("iris", "rollback_test");
        PlatformChunkGenerator generator = mock(PlatformChunkGenerator.class);
        IrisWorlds worlds = mock(IrisWorlds.class);
        doReturn(close).when(generator).closeAsync();
        try (MockedStatic<IrisSettings> settings = mockStatic(IrisSettings.class);
             MockedStatic<WorldIdentity> identity = mockStatic(WorldIdentity.class);
             MockedStatic<IrisWorlds> registry = mockStatic(IrisWorlds.class)) {
            settings.when(IrisSettings::get).thenReturn(new IrisSettings());
            identity.when(() -> WorldIdentity.resolve(key)).thenReturn(Optional.empty());
            registry.when(IrisWorlds::get).thenReturn(worlds);
            new IrisCreator.WorldCreationRollback(key, key.getKey(), failure, services(queue)).undo(null, generator, storage.toFile(), false);
        }
        verify(generator).closeAsync();
        verify(worlds).remove(key.toString());
    }
}
