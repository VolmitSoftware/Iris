package art.arcane.iris.studio;

import art.arcane.iris.world.IrisStartupValidation;
import art.arcane.iris.pack.datapack.LoadedDatapackRuntime;
import art.arcane.iris.pack.datapack.TestDatapacks;
import art.arcane.iris.pack.PackDownloader;
import org.junit.After;
import org.junit.Test;

import java.io.File;

import static org.junit.Assert.assertTrue;

public class StudioPackDownloadsTest {
    @After
    public void disableStartupValidation() {
        IrisStartupValidation.disable();
    }

    @Test
    public void completedPackDownloadRetainsTheCreationGateWithoutDenyingLogin() {
        LoadedDatapackRuntime datapackRuntime = TestDatapacks.runtime();
        StudioPackDownloads downloads = new StudioPackDownloads(() -> new File("."), () -> false, datapackRuntime);
        IrisStartupValidation.begin();
        IrisStartupValidation.markDatapacksReady();
        IrisStartupValidation.markPacksReady();

        downloads.retainPackRestartRequirement(new PackDownloader.PackInstallResult("overworld", true, true));

        assertTrue(datapackRuntime.worldCreationDenialReason(false).isPresent());
        assertTrue(datapackRuntime.worldCreationDenialReason(true).isEmpty());
        assertTrue(IrisStartupValidation.denialReason().isEmpty());
    }
}
