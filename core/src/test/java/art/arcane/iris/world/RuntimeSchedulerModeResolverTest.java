package art.arcane.iris.world;

import art.arcane.iris.configuration.IrisRuntimeSchedulerMode;
import art.arcane.iris.configuration.IrisSettings;

import art.arcane.iris.testsupport.BukkitTestServer;
import org.junit.Rule;
import org.junit.Test;


import static org.junit.Assert.assertEquals;
import static org.junit.Assume.assumeTrue;
import static org.mockito.Mockito.mockingDetails;

public class RuntimeSchedulerModeResolverTest {
    @Rule
    public final BukkitTestServer.ServerBranding branding = BukkitTestServer.branding();

    @Test
    public void autoResolvesToPaperLikeOnPurpurBranding() {
        installServer("Purpur", "git-Purpur-2562 (MC: 26.2)");
        IrisSettings.IrisSettingsPregen pregen = new IrisSettings.IrisSettingsPregen();
        pregen.runtimeSchedulerMode = IrisRuntimeSchedulerMode.AUTO;

        IrisRuntimeSchedulerMode resolved = RuntimeSchedulerModeResolver.resolve(pregen);
        assertEquals(IrisRuntimeSchedulerMode.PAPER_LIKE, resolved);
    }

    @Test
    public void autoResolvesToFoliaWhenBrandingContainsFolia() {
        installServer("Folia", "git-Folia-123 (MC: 26.2)");
        IrisSettings.IrisSettingsPregen pregen = new IrisSettings.IrisSettingsPregen();
        pregen.runtimeSchedulerMode = IrisRuntimeSchedulerMode.AUTO;

        IrisRuntimeSchedulerMode resolved = RuntimeSchedulerModeResolver.resolve(pregen);
        assertEquals(IrisRuntimeSchedulerMode.FOLIA, resolved);
    }

    @Test
    public void autoResolvesToPaperLikeOnCanvasBranding() {
        installServer("Canvas", "git-Canvas-101 (MC: 26.2)");
        IrisSettings.IrisSettingsPregen pregen = new IrisSettings.IrisSettingsPregen();
        pregen.runtimeSchedulerMode = IrisRuntimeSchedulerMode.AUTO;

        IrisRuntimeSchedulerMode resolved = RuntimeSchedulerModeResolver.resolve(pregen);
        assertEquals(IrisRuntimeSchedulerMode.PAPER_LIKE, resolved);
    }

    @Test
    public void explicitModeBypassesAutoDetection() {
        installServer("Purpur", "git-Purpur-2562 (MC: 26.2)");
        IrisSettings.IrisSettingsPregen pregen = new IrisSettings.IrisSettingsPregen();

        pregen.runtimeSchedulerMode = IrisRuntimeSchedulerMode.FOLIA;
        IrisRuntimeSchedulerMode foliaResolved = RuntimeSchedulerModeResolver.resolve(pregen);
        assertEquals(IrisRuntimeSchedulerMode.PAPER_LIKE, foliaResolved);

        pregen.runtimeSchedulerMode = IrisRuntimeSchedulerMode.PAPER_LIKE;
        IrisRuntimeSchedulerMode paperResolved = RuntimeSchedulerModeResolver.resolve(pregen);
        assertEquals(IrisRuntimeSchedulerMode.PAPER_LIKE, paperResolved);
    }

    private void installServer(String name, String version) {
        assumeTrue(mockingDetails(BukkitTestServer.install()).isMock());
        branding.set(name, version);
    }
}
