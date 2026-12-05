package art.arcane.iris.world;

import art.arcane.iris.configuration.IrisSettings;
import art.arcane.iris.generation.terrain.IrisDimension;
import art.arcane.iris.pack.datapack.DatapackInstallResult;
import art.arcane.iris.pack.datapack.IrisDatapackInstaller;
import art.arcane.iris.pack.datapack.LoadedDatapackRuntime;
import art.arcane.iris.testsupport.RegisteredService;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.mockito.MockedStatic;

import java.lang.reflect.Method;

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
    private RegisteredService<LoadedDatapackRuntime> runtime;
    private RegisteredService<IrisDatapackInstaller> installer;

    @Before
    public void registerDatapackServices() {
        runtime = RegisteredService.mocked(LoadedDatapackRuntime.class);
        installer = RegisteredService.mocked(IrisDatapackInstaller.class);
    }

    @After
    public void removeDatapackServices() {
        installer.close();
        runtime.close();
    }

    @Test
    public void explicitInstallModeAlwaysChecksDatapacks() {
        assertTrue(IrisCreator.DatapackPreparation.INSTALL_IF_CHANGED.requiresInstall(false));
        assertTrue(IrisCreator.DatapackPreparation.INSTALL_IF_CHANGED.requiresInstall(true));
    }

    @Test
    public void normalAndStudioCreationReuseOnlyAReadyLoadedRuntime() {
        assertTrue(IrisCreator.DatapackPreparation.REUSE_LOADED_RUNTIME_IF_READY.requiresInstall(false));
        assertFalse(IrisCreator.DatapackPreparation.REUSE_LOADED_RUNTIME_IF_READY.requiresInstall(true));
    }

    @Test
    public void forcedStudioCreationNeverInstallsDatapacks() {
        assertFalse(IrisCreator.DatapackPreparation.FORCE_REUSE_LOADED_RUNTIME.requiresInstall(false));
        assertFalse(IrisCreator.DatapackPreparation.FORCE_REUSE_LOADED_RUNTIME.requiresInstall(true));
        assertTrue(IrisCreator.DatapackPreparation.FORCE_REUSE_LOADED_RUNTIME.forcesLoadedRuntime());
    }

    @Test
    public void defaultCreationSkipsInstallationWhenRequiredRegistriesAreLoaded() throws Exception {
        IrisCreator creator = creator();
        IrisDimension dimension = mock(IrisDimension.class);
        when(runtime.service().isReadyFor(dimension)).thenReturn(true);

        assertEquals(DatapackInstallResult.unchangedResult(), prepare(creator, dimension));

        verify(runtime.service()).isReadyFor(dimension);
        verify(installer.service(), never()).installDataPacksIfChanged(true, null);
    }

    @Test
    public void unavailableRequiredRegistriesRunInstallationAndPreserveRestartRequirement() throws Exception {
        IrisCreator creator = creator();
        IrisDimension dimension = mock(IrisDimension.class);
        DatapackInstallResult result = DatapackInstallResult.restartRequiredResult();
        when(runtime.service().isReadyFor(dimension)).thenReturn(false);
        when(installer.service().installDataPacksIfChanged(true, null)).thenReturn(result);

        assertSame(result, prepare(creator, dimension));

        verify(installer.service()).installDataPacksIfChanged(true, null);
    }

    @Test
    public void failedInstallationRemainsFailed() throws Exception {
        IrisCreator creator = creator();
        IrisDimension dimension = mock(IrisDimension.class);
        DatapackInstallResult result = DatapackInstallResult.failedResult();
        when(installer.service().installDataPacksIfChanged(true, null)).thenReturn(result);

        assertSame(result, prepare(creator, dimension));
    }

    @Test
    public void explicitInstallRequestDoesNotReuseLoadedRegistries() throws Exception {
        IrisCreator creator = creator().datapackPreparation(IrisCreator.DatapackPreparation.INSTALL_IF_CHANGED);
        IrisDimension dimension = mock(IrisDimension.class);
        DatapackInstallResult result = DatapackInstallResult.readyResult();
        when(installer.service().installDataPacksIfChanged(true, null)).thenReturn(result);

        assertSame(result, prepare(creator, dimension));

        verify(runtime.service(), never()).isReadyFor(dimension);
    }

    private static IrisCreator creator() {
        try (MockedStatic<IrisSettings> settings = mockStatic(IrisSettings.class)) {
            settings.when(IrisSettings::get).thenReturn(new IrisSettings());
            return new IrisCreator();
        }
    }

    private static DatapackInstallResult prepare(IrisCreator creator, IrisDimension dimension) throws Exception {
        Method method = IrisCreator.class.getDeclaredMethod("prepareDatapacks", IrisDimension.class);
        method.setAccessible(true);
        return (DatapackInstallResult) method.invoke(creator, dimension);
    }
}
