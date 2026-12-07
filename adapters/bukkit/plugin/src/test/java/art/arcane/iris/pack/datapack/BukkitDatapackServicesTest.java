package art.arcane.iris.pack.datapack;

import org.bukkit.Server;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;

public class BukkitDatapackServicesTest {
    private interface PaperLikeServer extends Server {
        String getMinecraftVersion();
    }

    @Test
    public void serverVersionUsesTheRuntimeMinecraftReleaseInsteadOfTheLeafBuildToken() {
        PaperLikeServer server = mock(PaperLikeServer.class);
        doReturn("26.2").when(server).getMinecraftVersion();
        doReturn("26.2.build.33").when(server).getBukkitVersion();

        assertEquals("26.2", BukkitDatapackServices.serverMinecraftVersion(server));
    }

    @Test
    public void serverVersionPreservesLegacyThreePartMinecraftReleases() {
        Server server = mock(Server.class);
        doReturn("1.21.4-R0.1-SNAPSHOT").when(server).getBukkitVersion();

        assertEquals("1.21.4", BukkitDatapackServices.serverMinecraftVersion(server));
    }
}
