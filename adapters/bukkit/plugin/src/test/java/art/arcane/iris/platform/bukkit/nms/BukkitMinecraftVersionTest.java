package art.arcane.iris.platform.bukkit.nms;

import org.bukkit.Server;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;

public class BukkitMinecraftVersionTest {
    private interface PaperLikeServer extends Server {
        String getMinecraftVersion();
    }

    @Test
    public void detectsMinecraftVersionFromPurpurDecoratedVersion() {
        Server server = mock(Server.class);
        doReturn("git-Purpur-2570 (MC: 26.2)").when(server).getVersion();
        doReturn("26.2.build.2570-experimental").when(server).getBukkitVersion();

        MinecraftVersion version = BukkitMinecraftVersion.detect(server);
        assertEquals("26.2", version.value());
        assertEquals(26, version.major());
        assertEquals(2, version.minor());
        assertEquals(0, version.patch());
    }

    @Test
    public void prefersRuntimeMinecraftVersionMethodWhenPresent() {
        PaperLikeServer server = mock(PaperLikeServer.class);
        doReturn("26.2").when(server).getMinecraftVersion();
        doReturn("26.2-2570-e64b1b2 (MC: 26.2)").when(server).getVersion();
        doReturn("26.2.build.2570-experimental").when(server).getBukkitVersion();

        MinecraftVersion version = BukkitMinecraftVersion.detect(server);
        assertEquals("26.2", version.value());
        assertEquals(26, version.major());
        assertEquals(2, version.minor());
        assertEquals(0, version.patch());
    }

    @Test
    public void detectsThreePartVersionFromDecoratedVersion() {
        Server server = mock(Server.class);
        doReturn("git-Paper-74 (MC: 26.1.2)").when(server).getVersion();
        doReturn("26.1.2-R0.1-SNAPSHOT").when(server).getBukkitVersion();

        MinecraftVersion version = BukkitMinecraftVersion.detect(server);
        assertEquals("26.1.2", version.value());
        assertEquals(26, version.major());
        assertEquals(1, version.minor());
        assertEquals(2, version.patch());
    }
}
