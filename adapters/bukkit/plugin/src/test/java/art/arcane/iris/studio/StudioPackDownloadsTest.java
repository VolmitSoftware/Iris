package art.arcane.iris.studio;

import art.arcane.iris.world.IrisStartupValidation;
import art.arcane.iris.pack.datapack.ServerConfigurator;
import art.arcane.iris.pack.PackDownloader;
import org.junit.After;
import org.junit.Test;

import java.lang.reflect.Field;

import static org.junit.Assert.assertTrue;

public class StudioPackDownloadsTest {
    @After
    public void disableStartupValidation() {
        IrisStartupValidation.disable();
    }

    @Test
    public void completedPackDownloadRetainsTheCreationGateWithoutDenyingLogin() throws Exception {
        Field restartRequired = ServerConfigurator.class.getDeclaredField("loadedDatapackRestartRequired");
        restartRequired.setAccessible(true);
        boolean previous = restartRequired.getBoolean(null);
        IrisStartupValidation.begin();
        IrisStartupValidation.markDatapacksReady();
        IrisStartupValidation.markPacksReady();

        try {
            StudioPackDownloads.retainPackRestartRequirement(
                    new PackDownloader.PackInstallResult("overworld", true, true));

            assertTrue(ServerConfigurator.worldCreationDenialReason(false).isPresent());
            assertTrue(ServerConfigurator.worldCreationDenialReason(true).isEmpty());
            assertTrue(IrisStartupValidation.denialReason().isEmpty());
        } finally {
            restartRequired.setBoolean(null, previous);
        }
    }
}
