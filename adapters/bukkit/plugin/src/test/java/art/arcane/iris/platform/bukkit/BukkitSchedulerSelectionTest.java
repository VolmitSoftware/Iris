package art.arcane.iris.platform.bukkit;

import art.arcane.iris.spi.IrisPlatform;
import art.arcane.iris.spi.IrisPlatforms;
import art.arcane.iris.testsupport.PlatformLeakGuard;
import art.arcane.iris.world.task.Scheduling;
import org.bukkit.plugin.Plugin;
import org.junit.After;
import org.junit.ClassRule;
import org.junit.Test;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

public class BukkitSchedulerSelectionTest {
    @ClassRule
    public static final PlatformLeakGuard PLATFORM_GUARD = PlatformLeakGuard.clean();

    @After
    public void cleanup() {
        BukkitPlatform.hostPlugin(null);
        IrisPlatforms.unbind();
    }

    @Test
    public void boundBukkitSchedulerFollowsTheHostedPluginsLifecycle() {
        IrisPlatform platform = mock(BukkitPlatform.class);
        when(platform.platformName()).thenReturn("bukkit");
        when(platform.scheduler()).thenReturn(new BukkitScheduler());
        IrisPlatforms.bind(platform);
        Plugin plugin = mock(Plugin.class);
        BukkitPlatform.hostPlugin(plugin);

        assertFalse(Scheduling.canSchedule());

        when(plugin.isEnabled()).thenReturn(true);

        assertTrue(Scheduling.canSchedule());
    }
}
