package art.arcane.iris.world;

import art.arcane.iris.configuration.IrisSettings;
import art.arcane.iris.generation.terrain.IrisDimension;
import art.arcane.iris.integration.MultiverseCoreLink;
import art.arcane.iris.pack.datapack.DatapackIngestService;
import art.arcane.iris.pack.datapack.DatapackInstallResult;
import art.arcane.iris.pack.datapack.DatapackServices;
import art.arcane.iris.pack.datapack.InstalledDatapackVerifier;
import art.arcane.iris.pack.datapack.IrisDatapackInstaller;
import art.arcane.iris.pack.datapack.LoadedDatapackRuntime;
import art.arcane.iris.pack.datapack.ServerRestart;
import art.arcane.iris.platform.bukkit.BukkitWorldGenerator;
import org.junit.Test;
import org.mockito.MockedStatic;

import java.lang.reflect.Method;
import art.arcane.iris.world.runtime.WorldDeletionQueue;
import art.arcane.iris.world.runtime.WorldRuntimeControlAccess;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

public class IrisCreatorDatapackPreparationTest {
    private final LoadedDatapackRuntime runtime = mock(LoadedDatapackRuntime.class);
    private final IrisDatapackInstaller installer = mock(IrisDatapackInstaller.class);

    @Test
    public void explicitInstallModeAlwaysChecksDatapacks() {
        assertTrue(DatapackPreparation.INSTALL_IF_CHANGED.requiresInstall(false));
        assertTrue(DatapackPreparation.INSTALL_IF_CHANGED.requiresInstall(true));
    }

    @Test
    public void normalAndStudioCreationReuseOnlyAReadyLoadedRuntime() {
        assertTrue(DatapackPreparation.REUSE_LOADED_RUNTIME_IF_READY.requiresInstall(false));
        assertFalse(DatapackPreparation.REUSE_LOADED_RUNTIME_IF_READY.requiresInstall(true));
    }

    @Test
    public void forcedStudioCreationNeverInstallsDatapacks() {
        assertFalse(DatapackPreparation.FORCE_REUSE_LOADED_RUNTIME.requiresInstall(false));
        assertFalse(DatapackPreparation.FORCE_REUSE_LOADED_RUNTIME.requiresInstall(true));
        assertTrue(DatapackPreparation.FORCE_REUSE_LOADED_RUNTIME.forcesLoadedRuntime());
    }

    @Test
    public void defaultCreationSkipsInstallationWhenRequiredRegistriesAreLoaded() throws Exception {
        IrisCreator creator = creator();
        IrisDimension dimension = mock(IrisDimension.class);
        when(runtime.isReadyFor(dimension)).thenReturn(true);

        assertEquals(DatapackInstallResult.unchangedResult(), prepare(creator, dimension));

        verify(runtime).isReadyFor(dimension);
        verify(installer, never()).installDataPacksIfChanged(true, null);
    }

    @Test
    public void unavailableRequiredRegistriesRunInstallationAndPreserveRestartRequirement() throws Exception {
        IrisCreator creator = creator();
        IrisDimension dimension = mock(IrisDimension.class);
        DatapackInstallResult result = DatapackInstallResult.restartRequiredResult();
        when(runtime.isReadyFor(dimension)).thenReturn(false);
        when(installer.installDataPacksIfChanged(true, null)).thenReturn(result);

        assertSame(result, prepare(creator, dimension));

        verify(installer).installDataPacksIfChanged(true, null);
    }

    @Test
    public void failedInstallationRemainsFailed() throws Exception {
        IrisCreator creator = creator();
        IrisDimension dimension = mock(IrisDimension.class);
        DatapackInstallResult result = DatapackInstallResult.failedResult();
        when(installer.installDataPacksIfChanged(true, null)).thenReturn(result);

        assertSame(result, prepare(creator, dimension));
    }

    @Test
    public void explicitInstallRequestDoesNotReuseLoadedRegistries() throws Exception {
        IrisCreator creator = creator().datapackPreparation(DatapackPreparation.INSTALL_IF_CHANGED);
        IrisDimension dimension = mock(IrisDimension.class);
        DatapackInstallResult result = DatapackInstallResult.readyResult();
        when(installer.installDataPacksIfChanged(true, null)).thenReturn(result);

        assertSame(result, prepare(creator, dimension));

        verify(runtime, never()).isReadyFor(dimension);
    }

    private IrisCreator creator() {
        WorldCreationServices services = new WorldCreationServices(
                new DatapackServices(runtime, mock(ServerRestart.class), installer, mock(InstalledDatapackVerifier.class),
                        mock(DatapackIngestService.class)),
                mock(MultiverseCoreLink.class), mock(WorldRuntimeControlAccess.class), mock(WorldDeletionQueue.class),
                mock(BukkitWorldGenerator.Factory.class));
        try (MockedStatic<IrisSettings> settings = mockStatic(IrisSettings.class)) {
            settings.when(IrisSettings::get).thenReturn(new IrisSettings());
            return new IrisCreator(services);
        }
    }

    private static DatapackInstallResult prepare(IrisCreator creator, IrisDimension dimension) throws Exception {
        Method method = IrisCreator.class.getDeclaredMethod("prepareDatapacks", IrisDimension.class);
        method.setAccessible(true);
        return (DatapackInstallResult) method.invoke(creator, dimension);
    }
}
